package com.loopcut.stickers;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class TwitterGifSource {
    private static final String LOOKUP_URL = "https://api.fxtwitter.com/2/status/";
    private static final String END_OF_LINK = "(?=$|[/?#\\s.,!;)\\]}>])";
    private static final Pattern POST_LINK = Pattern.compile(
            "(?<![a-z0-9_./:@-])(?:https?://)?(?:www\\.|mobile\\.|m\\.)?(?:x\\.com|twitter\\.com)/"
                    + "(?:i/web/|[a-z0-9_]{1,15}/)?status(?:es)?/([0-9]{2,20})"
                    + "(?:/(?:photo|video)/([0-9]{1,3}))?" + END_OF_LINK,
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_DIMENSIONS = Pattern.compile("/([0-9]{1,5})x([0-9]{1,5})/");
    private static final Pattern IMAGE_FORMAT = Pattern.compile("(?:^|&)format=([a-z]+)(?:&|$)");
    private static final Pattern LEGACY_IMAGE_SIZE = Pattern.compile(":[a-z]+$");
    private static final int LOOKUP_LIMIT = 2 * 1024 * 1024;
    private static final int PHOTO_LIMIT = 25 * 1024 * 1024;
    private static final int STICKER_SOURCE_LIMIT = 25 * 1024 * 1024;
    private static final int MOVIE_LIMIT = 250 * 1024 * 1024;

    private TwitterGifSource() {}

    static final class Post {
        final String id;
        final List<Media> media;

        private Post(String id, List<Media> media) {
            this.id = id;
            this.media = Collections.unmodifiableList(media);
        }
    }

    static final class Media {
        final String kind;
        final String extension;
        final String mimeType;
        final int index;
        private final URL url;

        private Media(String kind, String extension, String mimeType, int index, URL url) {
            this.kind = kind;
            this.extension = extension;
            this.mimeType = mimeType;
            this.index = index;
            this.url = url;
        }
    }

    static Post lookup(String input) throws IOException {
        Matcher link = parseLink(input);
        String postId = link.group(1);
        JSONObject post = fetchPost(postId);
        List<Media> media = readMedia(post);
        if (media.isEmpty()) {
            media = readMedia(post.optJSONObject("quote"));
        }
        if (media.isEmpty()) {
            throw new SourceException("This post does not contain downloadable photos, videos, or GIFs.");
        }
        if (link.group(2) != null) {
            int index = Integer.parseInt(link.group(2));
            media = Collections.singletonList(selectAttachment(media, index));
        }
        return new Post(postId, media);
    }

    private static Media selectAttachment(List<Media> media, int index) throws IOException {
        for (Media item : media) {
            if (item.index == index) return item;
        }
        throw new SourceException("This post does not contain the selected attachment.");
    }

    static void download(String input, File destination) throws IOException {
        JSONObject post = fetchPost(parseLink(input).group(1));
        Media gif = firstGif(readMedia(post));
        if (gif == null) {
            gif = firstGif(readMedia(post.optJSONObject("quote")));
        }
        if (gif == null) {
            throw new SourceException("This post does not contain a downloadable GIF.");
        }
        transfer(gif, destination, STICKER_SOURCE_LIMIT, "This GIF is larger than 25 MB.");
    }

    static void download(Media media, File destination) throws IOException {
        boolean photo = "photo".equals(media.kind);
        transfer(media, destination, photo ? PHOTO_LIMIT : MOVIE_LIMIT,
                photo ? "This image is larger than 25 MB." : "This media file is larger than 250 MB.");
    }

    private static Media firstGif(List<Media> media) {
        for (Media item : media) {
            if ("gif".equals(item.kind)) return item;
        }
        return null;
    }

    private static Matcher parseLink(String input) throws IOException {
        Matcher match = POST_LINK.matcher(input == null ? "" : input);
        if (!match.find()) {
            throw new SourceException("Paste a link to a public X or Twitter post.");
        }
        return match;
    }

    private static JSONObject fetchPost(String postId) throws IOException {
        HttpsURLConnection connection = open(new URL(LOOKUP_URL + postId), "application/json");
        try {
            checkLookupStatus(connection.getResponseCode());
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream response = connection.getInputStream()) {
                copyBounded(response, body, LOOKUP_LIMIT, 30, "The post returned too much data.");
            }
            JSONObject result = new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8));
            checkLookupStatus(result.optInt("code", 200));
            JSONObject post = result.optJSONObject("status");
            if (post == null || "tombstone".equals(post.optString("type"))) {
                throw new SourceException("This post is unavailable. Check that the post is public.");
            }
            return post;
        } catch (JSONException failure) {
            throw new SourceException("The post lookup returned an unreadable response. Please try again.", failure);
        } catch (SocketTimeoutException timeout) {
            throw new SourceException("The post lookup timed out. Please try again.", timeout);
        } catch (SourceException failure) {
            throw failure;
        } catch (IOException failure) {
            throw new SourceException("Could not look up the post. Check your connection and try again.", failure);
        } finally {
            connection.disconnect();
        }
    }

    private static void checkLookupStatus(int status) throws SourceException {
        if (status == 200) return;
        if (status == 400 || status == 401 || status == 403 || status == 404 || status == 410) {
            throw new SourceException("This post is unavailable. Check that the post is public.");
        }
        if (status == 429) {
            throw new SourceException("The post lookup service is busy. Try again in a minute.");
        }
        throw new SourceException("The post lookup service is unavailable. Please try again.");
    }

    private static List<Media> readMedia(JSONObject post) {
        List<Media> supported = new ArrayList<>();
        JSONObject media = post == null ? null : post.optJSONObject("media");
        if (media == null) return supported;

        JSONArray ordered = media.optJSONArray("all");
        if (ordered != null && ordered.length() > 0) {
            addAttachments(supported, ordered, 0);
        } else {
            JSONArray photos = media.optJSONArray("photos");
            addAttachments(supported, photos, 0);
            addAttachments(supported, media.optJSONArray("videos"), photos == null ? 0 : photos.length());
        }
        return supported;
    }

    private static void addAttachments(List<Media> media, JSONArray attachments, int offset) {
        if (attachments == null) return;
        for (int position = 0; position < attachments.length(); position++) {
            JSONObject attachment = attachments.optJSONObject(position);
            if (attachment == null) continue;
            String kind = attachment.optString("type");
            int index = offset + position + 1;
            if ("photo".equals(kind)) {
                URL url = trustedUrl(attachment.optString("url"), "pbs.twimg.com");
                if (url == null || !url.getPath().startsWith("/media/")) continue;
                String image = imageExtension(url, attachment.optString("format"));
                if (image == null) continue;
                String mime = image.equals("jpg") ? "image/jpeg" : "image/" + image;
                media.add(new Media(kind, image, mime, index, url));
            } else if ("video".equals(kind) || "gif".equals(kind)) {
                URL video = bestMp4(attachment, kind);
                if (video != null) {
                    media.add(new Media(kind, "mp4", "video/mp4", index, video));
                }
            }
        }
    }

    private static String imageExtension(URL url, String format) {
        String query = url.getQuery();
        if (query != null) {
            Matcher specified = IMAGE_FORMAT.matcher(query.toLowerCase(Locale.ROOT));
            if (specified.find()) return supportedImageExtension(specified.group(1));
        }
        String path = LEGACY_IMAGE_SIZE.matcher(url.getPath().toLowerCase(Locale.ROOT)).replaceFirst("");
        int dot = path.lastIndexOf('.');
        if (dot > path.lastIndexOf('/')) {
            return supportedImageExtension(path.substring(dot + 1));
        }
        return supportedImageExtension(format.toLowerCase(Locale.ROOT).replaceFirst("^image/", ""));
    }

    private static String supportedImageExtension(String extension) {
        switch (extension) {
            case "jpg":
            case "jpeg":
                return "jpg";
            case "png":
            case "webp":
                return extension;
            default:
                return null;
        }
    }

    private static URL bestMp4(JSONObject attachment, String kind) {
        URL direct = trustedMp4(attachment.optString("url"));
        if ("gif".equals(kind) && direct != null) return direct;
        JSONArray formats = attachment.optJSONArray("formats");
        if (formats == null) return direct;

        double duration = attachment.optDouble("duration", 0);
        URL preferred = null;
        long highestQuality = -1;
        for (int index = 0; index < formats.length(); index++) {
            JSONObject variant = formats.optJSONObject(index);
            if (variant == null || !"mp4".equals(variant.optString("container"))) continue;
            URL url = trustedMp4(variant.optString("url"));
            if (url == null) continue;

            long bitrate = Math.max(0, variant.optLong("bitrate", 0));
            long reportedSize = variant.optLong("size", 0);
            double estimatedSize = duration * bitrate / 8.0;
            if (reportedSize > MOVIE_LIMIT || (reportedSize == 0 && estimatedSize > MOVIE_LIMIT)) continue;

            long quality = videoQuality(variant, url, bitrate);
            if (quality > highestQuality) {
                highestQuality = quality;
                preferred = url;
            }
        }
        return preferred == null ? direct : preferred;
    }

    private static long videoQuality(JSONObject variant, URL url, long bitrate) {
        int width = variant.optInt("width");
        int height = variant.optInt("height");
        if (width <= 0 || height <= 0) {
            Matcher dimensions = VIDEO_DIMENSIONS.matcher(url.getPath());
            if (dimensions.find()) {
                width = Integer.parseInt(dimensions.group(1));
                height = Integer.parseInt(dimensions.group(2));
            }
        }
        long pixels = (long) Math.max(0, Math.min(width, 16_384)) * Math.max(0, Math.min(height, 16_384));
        boolean h264 = "h264".equalsIgnoreCase(variant.optString("codec")) || url.getPath().contains("/avc1/");
        return (h264 ? (1L << 60) : 0) + (pixels << 28) + Math.min(bitrate, (1L << 28) - 1);
    }

    private static URL trustedMp4(String address) {
        URL url = trustedUrl(address, "video.twimg.com");
        return url != null && url.getPath().toLowerCase(Locale.ROOT).endsWith(".mp4") ? url : null;
    }

    private static URL trustedUrl(String address, String expectedHost) {
        try {
            URI url = new URI(address);
            if (!"https".equalsIgnoreCase(url.getScheme()) || !expectedHost.equalsIgnoreCase(url.getHost())
                    || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)
                    || url.getFragment() != null) {
                return null;
            }
            return url.toURL();
        } catch (URISyntaxException | IOException failure) {
            return null;
        }
    }

    private static HttpsURLConnection open(URL url, String accept) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "Loopcut-Android/1.1");
        connection.setRequestProperty("Accept", accept);
        return connection;
    }

    private static void transfer(Media media, File destination, int limit, String limitMessage) throws IOException {
        HttpsURLConnection connection = open(media.url, media.mimeType);
        connection.setRequestProperty("Accept-Encoding", "identity");
        File temporary = null;
        try {
            if (connection.getResponseCode() != 200) {
                throw new SourceException("X could not deliver this file. Please try again.");
            }
            long expectedLength = connection.getContentLengthLong();
            if (expectedLength > limit) throw new SourceException(limitMessage);

            temporary = File.createTempFile("x-media-", ".part", destination.getAbsoluteFile().getParentFile());
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(connection.getInputStream()));
                 OutputStream output = new FileOutputStream(temporary)) {
                byte[] header = new byte[12];
                input.readFully(header);
                if (!validHeader(header, media.extension)) {
                    throw new SourceException("X did not return the expected media format.");
                }
                output.write(header);
                copyBounded(input, output, limit - header.length, 300, limitMessage);
            }
            if (expectedLength >= 0 && expectedLength != temporary.length()) {
                throw new SourceException("The download was incomplete. Please try again.");
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (SocketTimeoutException timeout) {
            throw new SourceException("The download timed out. Please try again.", timeout);
        } catch (SourceException failure) {
            throw failure;
        } catch (IOException failure) {
            throw new SourceException("Could not save the media. Check your connection and available storage.", failure);
        } finally {
            connection.disconnect();
            if (temporary != null) temporary.delete();
        }
    }

    private static boolean validHeader(byte[] header, String extension) {
        switch (extension) {
            case "mp4":
                return startsWith(header, 4, "ftyp");
            case "jpg":
                return (header[0] & 255) == 255 && (header[1] & 255) == 216 && (header[2] & 255) == 255;
            case "png":
                return (header[0] & 255) == 137 && startsWith(header, 1, "PNG\r\n\u001a\n");
            case "webp":
                return startsWith(header, 0, "RIFF") && startsWith(header, 8, "WEBP");
            default:
                return false;
        }
    }

    private static boolean startsWith(byte[] header, int offset, String signature) {
        for (int i = 0; i < signature.length(); i++) {
            if (header[offset + i] != signature.charAt(i)) return false;
        }
        return true;
    }

    private static void copyBounded(InputStream input, OutputStream output, int limit, int seconds,
                                    String limitMessage) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        byte[] buffer = new byte[64 * 1024];
        int remaining = limit;
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (System.nanoTime() - deadline >= 0) throw new SocketTimeoutException();
            if (count > remaining) throw new SourceException(limitMessage);
            output.write(buffer, 0, count);
            remaining -= count;
        }
    }

    private static final class SourceException extends IOException {
        private static final long serialVersionUID = 1L;

        SourceException(String message) {
            super(message);
        }

        SourceException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
