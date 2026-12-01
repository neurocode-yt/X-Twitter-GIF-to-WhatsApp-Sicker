package com.loopcut.stickers;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class MediaDownloads {
    private static final String FOLDER = "Loopcut";
    private static final String TAG = "LoopcutDownloads";

    private MediaDownloads() {}

    static Result save(Context context, TwitterGifSource.Post post,
                       List<TwitterGifSource.Media> selected, Consumer<String> progress) {
        List<Saved> saved = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<TwitterGifSource.Media> failed = new ArrayList<>();
        List<TwitterGifSource.Media> files = new ArrayList<>(selected);
        if (files.isEmpty()) {
            errors.add("Select at least one file to download.");
            return new Result(saved, errors, failed);
        }
        if (Build.VERSION.SDK_INT < 29
                && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                         != PackageManager.PERMISSION_GRANTED) {
            errors.add("Allow storage access to save files to Downloads.");
            return new Result(saved, errors, files);
        }

        for (int index = 0; index < files.size(); index++) {
            TwitterGifSource.Media media = files.get(index);
            progress.accept(files.size() == 1 ? "Downloading " + label(media) + "…"
                    : "Downloading " + (index + 1) + " of " + files.size() + "…");
            File staged = null;
            try {
                staged = File.createTempFile("media-", ".download", context.getCacheDir());
                TwitterGifSource.download(media, staged);
                if (!staged.isFile() || staged.length() == 0) {
                    throw new IOException("The downloaded file was empty.");
                }
                String name = "x-" + post.id + "-" + media.index + "-" + media.kind + "." + media.extension;
                saved.add(saveFile(context, staged, name, media.mimeType));
            } catch (IOException failure) {
                String message = failure.getMessage();
                errors.add(message == null || message.trim().isEmpty()
                        ? "Couldn’t download " + itemLabel(media) + "." : message);
                failed.add(media);
            } catch (RuntimeException failure) {
                Log.w(TAG, "Download could not finish", failure);
                errors.add("Couldn’t download " + itemLabel(media) + ". Try again.");
                failed.add(media);
            } finally {
                if (staged != null) staged.delete();
            }
        }
        return new Result(saved, errors, failed);
    }

    private static Saved saveFile(Context context, File staged, String name, String mimeType)
            throws IOException {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return saveToMediaStore(context.getContentResolver(), staged, name, mimeType);
            }
            return saveToLegacyDownloads(context, staged, name, mimeType);
        } catch (IOException | RuntimeException failure) {
            Log.w(TAG, "Could not save a download", failure);
            throw new IOException("Couldn’t save a file to Downloads. Check storage space and try again.", failure);
        }
    }

    @TargetApi(29)
    private static Saved saveToMediaStore(ContentResolver resolver, File source, String name,
                                         String mimeType) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri target = resolver.insert(collection, values);
        if (target == null) throw new IOException("Could not create download");

        boolean published = false;
        try {
            try (OutputStream output = resolver.openOutputStream(target, "w")) {
                if (output == null) throw new IOException("Could not write download");
                Files.copy(source.toPath(), output);
            }
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(target, complete, null, null) < 1) {
                throw new IOException("Could not publish download");
            }
            published = true;
        } finally {
            if (!published) {
                try {
                    resolver.delete(target, null, null);
                } catch (RuntimeException cleanupFailure) {
                    Log.w(TAG, "Could not remove an unfinished download", cleanupFailure);
                }
            }
        }
        return new Saved(target, displayName(resolver, target, name), mimeType);
    }

    private static String displayName(ContentResolver resolver, Uri target, String fallback) {
        String[] columns = {MediaStore.MediaColumns.DISPLAY_NAME};
        try (Cursor cursor = resolver.query(target, columns, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) {
            // The file is already published. Use its requested name if the provider cannot return it.
        }
        return fallback;
    }

    @SuppressWarnings("deprecation")
    private static Saved saveToLegacyDownloads(Context context, File source, String name,
                                               String mimeType) throws IOException {
        Path directory = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), FOLDER).toPath();
        Files.createDirectories(directory);
        Path staged = Files.createTempFile(directory, ".loopcut-", ".part");
        Path target = null;
        boolean registered = false;
        try {
            Files.copy(source.toPath(), staged, StandardCopyOption.REPLACE_EXISTING);
            target = finishLegacyCopy(staged, directory, name);
            String actualName = target.getFileName().toString();
            DownloadManager downloads = context.getSystemService(DownloadManager.class);
            if (downloads == null) throw new IOException("Download manager unavailable");
            long id = downloads.addCompletedDownload(actualName, "Saved by Loopcut", true, mimeType,
                    target.toString(), Files.size(target), true);
            if (id < 0) throw new IOException("Could not register download");
            Uri uri = downloads.getUriForDownloadedFile(id);
            if (uri == null) {
                downloads.remove(id);
                throw new IOException("Could not open download");
            }
            registered = true;
            return new Saved(uri, actualName, mimeType);
        } finally {
            Files.deleteIfExists(staged);
            if (!registered && target != null) Files.deleteIfExists(target);
        }
    }

    private static synchronized Path finishLegacyCopy(Path staged, Path directory, String filename)
            throws IOException {
        int dot = filename.lastIndexOf('.');
        String stem = filename.substring(0, dot);
        String extension = filename.substring(dot);
        for (int suffix = 0; suffix < 1000; suffix++) {
            String uniqueName = suffix == 0 ? filename : stem + " (" + suffix + ")" + extension;
            try {
                return Files.move(staged, directory.resolve(uniqueName));
            } catch (FileAlreadyExistsException ignored) {
                // Keep existing media and try the next available name.
            }
        }
        throw new IOException("Too many downloads of this file");
    }

    private static String itemLabel(TwitterGifSource.Media media) {
        return label(media) + " " + media.index;
    }

    private static String label(TwitterGifSource.Media media) {
        return "gif".equals(media.kind) ? "GIF" : media.kind;
    }

    static final class Result {
        final List<Saved> saved;
        final List<String> errors;
        final List<TwitterGifSource.Media> failed;

        Result(List<Saved> saved, List<String> errors, List<TwitterGifSource.Media> failed) {
            this.saved = Collections.unmodifiableList(new ArrayList<>(saved));
            this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
            this.failed = Collections.unmodifiableList(new ArrayList<>(failed));
        }
    }

    static final class Saved {
        final Uri uri;
        final String filename;
        final String mimeType;

        Saved(Uri uri, String filename, String mimeType) {
            this.uri = uri;
            this.filename = filename;
            this.mimeType = mimeType;
        }
    }
}
