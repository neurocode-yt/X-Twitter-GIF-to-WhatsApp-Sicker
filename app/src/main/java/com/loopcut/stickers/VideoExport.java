package com.loopcut.stickers;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class VideoExport {
    private static final int MAX_MS = 6_000;
    private static final int FRAME_MS = 125;
    private static final int GIF_EDGE = 360;
    private static final int MAX_SAMPLE_BYTES = 24 * 1024 * 1024;

    enum Format {
        GIF("animation.gif", "image/gif"), MP4("loop.mp4", "video/mp4");

        final String filename;
        final String mime;

        Format(String filename, String mime) {
            this.filename = filename;
            this.mime = mime;
        }
    }

    private VideoExport() {}

    static void convert(File input, File output, Format format) throws IOException {
        Mp4Compatibility.normalizeCompositionTimeFlags(input);
        try {
            if (format == Format.GIF) writeGif(input, output);
            else writeClip(input, output);
        } catch (RuntimeException exception) {
            throw new IOException("Android couldn’t convert this video.", exception);
        }
    }

    private static void writeGif(File input, File output) throws IOException {
        MediaMetadataRetriever video = new MediaMetadataRetriever();
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
            video.setDataSource(input.getAbsolutePath());
            String duration = video.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (duration == null) throw new IOException("This video has no readable duration.");
            int durationMs = (int) Math.min(MAX_MS, Long.parseLong(duration));
            if (durationMs < 20) throw new IOException("This video is too short to animate.");
            int frames = Math.max(2, (durationMs + FRAME_MS - 1) / FRAME_MS);
            int durationCs = Math.round(durationMs / 10f);
            for (int index = 0; index < frames; index++) {
                long startUs = (long) index * durationMs * 1_000 / frames;
                Bitmap frame = video.getScaledFrameAtTime(startUs,
                        MediaMetadataRetriever.OPTION_CLOSEST, GIF_EDGE, GIF_EDGE);
                if (frame == null) throw new IOException("Android couldn’t read a frame from this video.");
                try {
                    int width = frame.getWidth();
                    int height = frame.getHeight();
                    if (index == 0) writeHeader(out, width, height);
                    int delay = (index + 1) * durationCs / frames - index * durationCs / frames;
                    writeFrame(out, frame, delay);
                } finally {
                    frame.recycle();
                }
            }
            out.write(0x3b);
        } finally {
            video.release();
        }
    }

    private static void writeHeader(OutputStream out, int width, int height) throws IOException {
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        little16(out, width);
        little16(out, height);
        out.write(new byte[]{(byte) 0xf7, 0, 0});
        for (int color = 0; color < 256; color++) {
            out.write((color >> 5) * 255 / 7);
            out.write((color >> 2 & 7) * 255 / 7);
            out.write((color & 3) * 255 / 3);
        }
        out.write(new byte[]{0x21, (byte) 0xff, 0x0b});
        out.write("NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII));
        out.write(new byte[]{3, 1, 0, 0, 0});
    }

    private static void writeFrame(OutputStream out, Bitmap frame, int delay) throws IOException {
        int width = frame.getWidth();
        int height = frame.getHeight();
        out.write(new byte[]{0x21, (byte) 0xf9, 4, 4});
        little16(out, delay);
        out.write(new byte[]{0, 0, 0x2c, 0, 0, 0, 0});
        little16(out, width);
        little16(out, height);
        out.write(0);
        out.write(8);
        int[] pixels = new int[width * height];
        frame.getPixels(pixels, 0, width, 0, 0, width, height);
        writeLzw(out, pixels);
    }

    private static int colorIndex(int pixel) {
        int red = (pixel >>> 16 & 255) * 7 + 127;
        int green = (pixel >>> 8 & 255) * 7 + 127;
        int blue = (pixel & 255) * 3 + 127;
        return (red / 255 << 5) | (green / 255 << 2) | (blue / 255);
    }

    private static void writeLzw(OutputStream out, int[] pixels) throws IOException {
        GifBlocks writer = new GifBlocks(out);
        int[] keys = new int[8192];
        int[] values = new int[keys.length];
        Arrays.fill(keys, -1);
        int bits = 9;
        int next = 258;
        writer.code(256, bits); // Clear the decoder dictionary.
        int prefix = colorIndex(pixels[0]);
        for (int index = 1; index < pixels.length; index++) {
            int color = colorIndex(pixels[index]);
            int key = (prefix << 8) | color;
            int slot = (key * 0x9e3779b9 >>> 19);
            while (keys[slot] >= 0 && keys[slot] != key) slot = (slot + 1) & (keys.length - 1);
            if (keys[slot] == key) {
                prefix = values[slot];
                continue;
            }
            writer.code(prefix, bits);
            if (next == 4096) {
                writer.code(256, bits);
                Arrays.fill(keys, -1);
                next = 258;
                bits = 9;
            } else {
                if (next == (1 << bits)) bits++;
                keys[slot] = key;
                values[slot] = next++;
            }
            prefix = color;
        }
        writer.code(prefix, bits);
        if (next == (1 << bits) && bits < 12) bits++;
        writer.code(257, bits);
        writer.finish();
    }

    private static void little16(OutputStream out, int value) throws IOException {
        out.write(value & 255);
        out.write(value >>> 8 & 255);
    }

    private static void writeClip(File input, File output) throws IOException {
        MediaExtractor source = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            source.setDataSource(input.getAbsolutePath());
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int[] tracks = new int[source.getTrackCount()];
            Arrays.fill(tracks, -1);
            int videoTrack = -1;
            int audioTrack = -1;
            for (int i = 0; i < tracks.length; i++) {
                MediaFormat format = source.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i;
                    if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                        muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION));
                    }
                } else if (mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = i;
                } else {
                    continue;
                }
                tracks[i] = muxer.addTrack(format);
                source.selectTrack(i);
            }
            if (videoTrack < 0) throw new IOException("This attachment has no video track.");
            muxer.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            ByteBuffer bytes = ByteBuffer.allocateDirect(256 * 1024);
            boolean wroteVideo = false;
            int track;
            while ((track = source.getSampleTrackIndex()) >= 0) {
                long time = source.getSampleTime();
                if (time >= MAX_MS * 1_000L) {
                    source.unselectTrack(track);
                    continue;
                }
                long sampleSize = source.getSampleSize();
                if (sampleSize < 0 || sampleSize > MAX_SAMPLE_BYTES) {
                    throw new IOException("A video frame is too large to export.");
                }
                if (sampleSize > bytes.capacity()) bytes = ByteBuffer.allocateDirect((int) sampleSize);
                bytes.clear();
                int size = source.readSampleData(bytes, 0);
                if (size < 0) break;
                int flags = (source.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0
                        ? 0 : MediaCodec.BUFFER_FLAG_KEY_FRAME;
                info.set(0, size, time, flags);
                muxer.writeSampleData(tracks[track], bytes, info);
                wroteVideo |= track == videoTrack;
                source.advance();
            }
            if (!wroteVideo) throw new IOException("This attachment has no readable video frames.");
            muxer.stop();
        } finally {
            source.release();
            if (muxer != null) muxer.release();
        }
    }

    private static final class GifBlocks {
        private final OutputStream out;
        private final byte[] block = new byte[255];
        private int length;
        private int pending;
        private int count;

        GifBlocks(OutputStream out) {
            this.out = out;
        }

        void code(int code, int bits) throws IOException {
            pending |= code << count;
            count += bits;
            while (count >= 8) {
                feed(pending);
                pending >>>= 8;
                count -= 8;
            }
        }

        void finish() throws IOException {
            if (count > 0) feed(pending);
            if (length > 0) flush();
            out.write(0);
        }

        private void feed(int value) throws IOException {
            block[length++] = (byte) value;
            if (length == block.length) flush();
        }

        private void flush() throws IOException {
            out.write(length);
            out.write(block, 0, length);
            length = 0;
        }
    }
}
