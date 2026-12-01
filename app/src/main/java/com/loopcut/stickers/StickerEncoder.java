package com.loopcut.stickers;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class StickerEncoder {
    private static final int STICKER_SIZE = 512;
    private static final int MAX_CONTENT_SIZE = 480;
    private static final int MAX_DURATION_MS = 10_000;
    private static final int MAX_BYTES = 500_000;
    private static final int TRAY_SIZE = 96;
    private static final int SAMPLE_INTERVAL_MS = 100;
    private static final int BASE_QUALITY = 76;
    private static final int[][] COMPRESSION_PROFILES = {
            {480, 76, 1}, {480, 51, 1}, {432, 51, 2}, {374, 44, 2},
            {316, 37, 3}, {256, 32, 4}, {196, 28, 5}, {148, 22, 6}
    };

    private StickerEncoder() {}

    static void convert(File source, File sticker, File tray) throws IOException {
        Mp4Compatibility.normalizeCompositionTimeFlags(source);
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        Frame[] frames;
        byte[] trayImage;
        int duration;
        try {
            retriever.setDataSource(source.getAbsolutePath());
            String durationValue = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durationValue == null) {
                throw new IOException("The downloaded GIF has no readable animation.");
            }
            long sourceDuration = Long.parseLong(durationValue);
            if (sourceDuration < 16) {
                throw new IOException("The downloaded GIF is too short to animate.");
            }
            duration = (int) Math.min(MAX_DURATION_MS, sourceDuration);

            int frameCount = Math.max(2, (duration + SAMPLE_INTERVAL_MS - 1) / SAMPLE_INTERVAL_MS);
            frames = new Frame[frameCount];
            trayImage = null;
            for (int index = 0; index < frames.length; index++) {
                long timeUs = (long) index * duration * 1_000 / frames.length;
                Bitmap bitmap = retriever.getScaledFrameAtTime(timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST, MAX_CONTENT_SIZE, MAX_CONTENT_SIZE);
                if (bitmap == null) {
                    if (index == 0) {
                        throw new IOException("Android couldn't decode this GIF's video format.");
                    }
                    frames[index] = frames[index - 1];
                    continue;
                }
                try {
                    if (index == 0) {
                        trayImage = encodeTray(bitmap);
                    }
                    frames[index] = encodeBitmap(bitmap, BASE_QUALITY);
                } finally {
                    bitmap.recycle();
                }
            }
        } catch (RuntimeException error) {
            throw new IOException("Android couldn't read the downloaded GIF video.", error);
        } finally {
            retriever.release();
        }

        for (int[] profile : COMPRESSION_PROFILES) {
            byte[] animation = assemble(frames, duration, profile[0], profile[1], profile[2]);
            if (animation != null) {
                write(sticker, animation);
                write(tray, trayImage);
                return;
            }
        }
        throw new IOException("This GIF couldn't fit within WhatsApp's sticker size limit.");
    }

    static void createCompanion(File sticker, int variant) throws IOException {
        if (variant != 0 && variant != 1) {
            throw new IllegalArgumentException("Unknown companion sticker");
        }

        int duration = 900;
        Frame[] frames = new Frame[12];
        Bitmap bitmap = Bitmap.createBitmap(368, 368, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        try {
            for (int index = 0; index < frames.length; index++) {
                bitmap.eraseColor(Color.TRANSPARENT);
                double angle = 2 * Math.PI * index / frames.length;
                if (variant == 0) {
                    drawSparkle(canvas, paint, 177, 196, 108 + (float) (8 * Math.sin(angle)), 0xFFFFC750);
                    drawSparkle(canvas, paint, 271, 91, 43 + (float) (9 * Math.cos(angle)), 0xFF7FF5CE);
                    drawSparkle(canvas, paint, 85, 77, 24 - (float) (5 * Math.cos(angle)), 0xFFFFF7B4);
                } else {
                    float pulse = 1f + (float) (0.08 * Math.sin(angle));
                    canvas.save();
                    canvas.scale(pulse, pulse, 184, 184);
                    drawHeart(canvas, paint);
                    canvas.restore();
                }
                frames[index] = encodeBitmap(bitmap, BASE_QUALITY);
            }
        } finally {
            bitmap.recycle();
        }

        byte[] animation = assemble(frames, duration, MAX_CONTENT_SIZE, BASE_QUALITY, 1);
        if (animation == null) {
            throw new IOException("A companion animation exceeded the sticker size limit.");
        }
        write(sticker, animation);
    }

    private static void drawSparkle(Canvas canvas, Paint paint, float x, float y, float radius, int color) {
        Path star = new Path();
        star.moveTo(x, y - radius);
        star.quadTo(x + radius * .18f, y - radius * .18f, x + radius, y);
        star.quadTo(x + radius * .18f, y + radius * .18f, x, y + radius);
        star.quadTo(x - radius * .18f, y + radius * .18f, x - radius, y);
        star.quadTo(x - radius * .18f, y - radius * .18f, x, y - radius);
        star.close();
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(9);
        paint.setColor(Color.WHITE);
        canvas.drawPath(star, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(star, paint);
    }

    private static void drawHeart(Canvas canvas, Paint paint) {
        Path heart = new Path();
        heart.moveTo(184, 298);
        heart.cubicTo(165, 276, 58, 218, 58, 144);
        heart.cubicTo(58, 78, 137, 51, 184, 116);
        heart.cubicTo(231, 51, 310, 78, 310, 144);
        heart.cubicTo(310, 218, 203, 276, 184, 298);
        heart.close();
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(12);
        paint.setColor(Color.WHITE);
        canvas.drawPath(heart, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFF658A);
        canvas.drawPath(heart, paint);
        paint.setColor(0xFFFFB7C9);
        canvas.drawOval(new RectF(89, 103, 143, 136), paint);
    }

    private static byte[] encodeTray(Bitmap frame) throws IOException {
        Bitmap tray = Bitmap.createBitmap(TRAY_SIZE, TRAY_SIZE, Bitmap.Config.ARGB_8888);
        try {
            float scale = (TRAY_SIZE - 4f) / Math.max(frame.getWidth(), frame.getHeight());
            int width = Math.max(1, Math.round(frame.getWidth() * scale));
            int height = Math.max(1, Math.round(frame.getHeight() * scale));
            int left = (TRAY_SIZE - width) / 2;
            int top = (TRAY_SIZE - height) / 2;
            new Canvas(tray).drawBitmap(frame, null, new Rect(left, top, left + width, top + height),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!tray.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Couldn't create the WhatsApp pack icon.");
            }
            return output.toByteArray();
        } finally {
            tray.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private static Frame encodeBitmap(Bitmap bitmap, int quality) throws IOException {
        Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= 30
                ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!bitmap.compress(format, quality, output)) {
            throw new IOException("Couldn't encode a WebP animation frame.");
        }
        return new Frame(output.toByteArray(), bitmap.getWidth(), bitmap.getHeight());
    }

    private static Frame reencode(Frame frame, int maximumSide, int quality) throws IOException {
        Bitmap decoded = BitmapFactory.decodeByteArray(frame.webp, 0, frame.webp.length);
        if (decoded == null) {
            throw new IOException("Couldn't resize a WebP animation frame.");
        }
        Bitmap resized = decoded;
        try {
            float scale = (float) maximumSide / Math.max(frame.width, frame.height);
            if (scale < 1f) {
                int width = Math.max(1, Math.round(frame.width * scale));
                int height = Math.max(1, Math.round(frame.height * scale));
                resized = Bitmap.createScaledBitmap(decoded, width, height, true);
            }
            return encodeBitmap(resized, quality);
        } finally {
            if (resized != decoded) {
                resized.recycle();
            }
            decoded.recycle();
        }
    }

    // Android compresses individual frames. The WebP container provides timing and a transparent canvas.
    private static byte[] assemble(Frame[] frames, int duration, int maximumSide, int quality, int stride)
            throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        fourCc(body, "WEBP");
        fourCc(body, "VP8X");
        littleEndian(body, 10, 4);
        littleEndian(body, 0x12, 4); // Alpha and animation flags, followed by three reserved bytes.
        littleEndian(body, STICKER_SIZE - 1, 3);
        littleEndian(body, STICKER_SIZE - 1, 3);
        fourCc(body, "ANIM");
        littleEndian(body, 6, 4);
        littleEndian(body, 0, 6); // Transparent background and infinite loop count.

        int count = Math.max(2, (frames.length + stride - 1) / stride);
        for (int index = 0; index < count; index++) {
            Frame frame = frames[index * frames.length / count];
            if (quality != BASE_QUALITY || Math.max(frame.width, frame.height) > maximumSide) {
                frame = reencode(frame, maximumSide, quality);
            }
            int frameDuration = (index + 1) * duration / count - index * duration / count;
            writeAnimationFrame(body, frame, frameDuration);
            if (body.size() + 8 > MAX_BYTES) {
                return null;
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream(body.size() + 8);
        fourCc(output, "RIFF");
        littleEndian(output, body.size(), 4);
        body.writeTo(output);
        return output.toByteArray();
    }

    private static void writeAnimationFrame(ByteArrayOutputStream output, Frame frame, int duration)
            throws IOException {
        ByteArrayOutputStream image = new ByteArrayOutputStream();
        byte[] encoded = frame.webp;
        boolean foundImage = false;
        if (encoded.length < 12 || !hasFourCc(encoded, 0, "RIFF") || !hasFourCc(encoded, 8, "WEBP")) {
            throw new IOException("Android returned an unreadable WebP frame.");
        }
        for (int start = 12; start + 8 <= encoded.length; ) {
            int size = readInt(encoded, start + 4);
            int remaining = encoded.length - start - 8;
            if (size < 0 || size > remaining || (size == remaining && (size & 1) != 0)) {
                throw new IOException("Android returned a truncated WebP frame.");
            }
            int chunkLength = 8 + size + (size & 1);
            if (hasFourCc(encoded, start, "ALPH")) {
                image.write(encoded, start, chunkLength);
            }
            if (hasFourCc(encoded, start, "VP8 ") || hasFourCc(encoded, start, "VP8L")) {
                image.write(encoded, start, chunkLength);
                foundImage = true;
                break;
            }
            start += chunkLength;
        }
        if (!foundImage) {
            throw new IOException("Android returned a WebP frame without image data.");
        }

        fourCc(output, "ANMF");
        littleEndian(output, 16 + image.size(), 4);
        littleEndian(output, (STICKER_SIZE - frame.width) / 4, 3); // Offsets use two-pixel units.
        littleEndian(output, (STICKER_SIZE - frame.height) / 4, 3);
        littleEndian(output, frame.width - 1, 3);
        littleEndian(output, frame.height - 1, 3);
        littleEndian(output, duration, 3);
        output.write(3); // Replace destination pixels and clear to transparent after each frame.
        image.writeTo(output);
    }

    private static int readInt(byte[] bytes, int index) {
        int value = 0;
        for (int offset = 0; offset < 4; offset++) {
            value |= (bytes[index + offset] & 255) << (8 * offset);
        }
        return value;
    }

    private static void littleEndian(ByteArrayOutputStream output, int value, int byteCount) {
        for (int index = 0; index < byteCount; index++) {
            output.write(value & 255);
            value >>>= 8;
        }
    }

    private static void fourCc(ByteArrayOutputStream output, String tag) {
        byte[] bytes = tag.getBytes(StandardCharsets.US_ASCII);
        output.write(bytes, 0, bytes.length);
    }

    private static boolean hasFourCc(byte[] bytes, int index, String tag) {
        for (int offset = 0; offset < 4; offset++) {
            if (bytes[index + offset] != tag.charAt(offset)) {
                return false;
            }
        }
        return true;
    }

    private static void write(File destination, byte[] contents) throws IOException {
        try (FileOutputStream output = new FileOutputStream(destination)) {
            output.write(contents);
        }
    }

    private static final class Frame {
        final byte[] webp;
        final int width;
        final int height;

        Frame(byte[] webp, int width, int height) {
            this.webp = webp;
            this.width = width;
            this.height = height;
        }
    }
}
