package com.loopcut.stickers;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

final class StickerPackStore {
    static final String PACK_ID = "loopcut_gifs";
    static final String PACK_NAME = "Loopcut GIFs";
    static final String PUBLISHER = "Loopcut";
    static final int MAX_STICKERS = 30;
    static final String SPARKLE_FILE = "sparkle.webp";
    static final String HEART_FILE = "heart.webp";

    private static final int STICKER_SIZE_LIMIT = 500 * 1024;
    private static final int TRAY_SIZE_LIMIT = 50 * 1024;
    private static final Object FILE_LOCK = new Object();
    private static final Pattern GIF_ID = Pattern.compile("[a-f0-9]{32}");

    private final Context context;
    private final File folder;
    private final File manifest;

    StickerPackStore(Context context) {
        this.context = context.getApplicationContext();
        folder = new File(this.context.getFilesDir(), "sticker-pack");
        manifest = new File(folder, "pack.json");
    }

    static String authority(Context context) {
        return context.getPackageName() + ".stickercontentprovider";
    }

    int stickerCount() {
        return snapshot().gifIds.size();
    }

    boolean isReady() {
        return preview() != null;
    }

    File preview() {
        Snapshot pack = snapshot();
        return pack.gifIds.isEmpty() ? null : asset(pack, gifName(pack.gifIds.get(0)));
    }

    void save(File sticker, File tray, File companionA, File companionB) throws IOException {
        synchronized (FILE_LOCK) {
            Snapshot previous = readSnapshot();
            if (previous.gifIds.size() >= MAX_STICKERS) {
                throw new IOException("Your WhatsApp pack is full. It already has 30 GIF stickers.");
            }
            if (!folder.isDirectory() && !folder.mkdirs()) {
                throw new IOException("Could not create the sticker pack folder.");
            }

            String id = UUID.randomUUID().toString().replace("-", "");
            List<String> gifIds = new ArrayList<>(previous.gifIds);
            gifIds.add(0, id);
            long version = Math.max(System.currentTimeMillis(), previous.version + 1);
            File gifAsset = new File(folder, gifName(id));
            File trayAsset = new File(folder, trayName(id));
            File sparkleAsset = new File(folder, SPARKLE_FILE);
            File heartAsset = new File(folder, HEART_FILE);
            boolean firstSticker = previous.gifIds.isEmpty();
            try {
                writeAsset(sticker, gifAsset, STICKER_SIZE_LIMIT);
                writeAsset(tray, trayAsset, TRAY_SIZE_LIMIT);
                if (firstSticker) {
                    writeAsset(companionA, sparkleAsset, STICKER_SIZE_LIMIT);
                    writeAsset(companionB, heartAsset, STICKER_SIZE_LIMIT);
                }
                writeSnapshot(new Snapshot(gifIds, version));
            } catch (IOException error) {
                gifAsset.delete();
                trayAsset.delete();
                if (firstSticker) {
                    sparkleAsset.delete();
                    heartAsset.delete();
                }
                throw error;
            }
        }

        Uri base = Uri.parse("content://" + authority(context));
        Uri metadata = base.buildUpon().appendPath("metadata").build();
        Uri[] changed = {
                metadata,
                metadata.buildUpon().appendPath(PACK_ID).build(),
                base.buildUpon().appendPath("stickers").appendPath(PACK_ID).build()
        };
        for (Uri uri : changed) {
            try {
                context.getContentResolver().notifyChange(uri, null, 0);
            } catch (RuntimeException error) {
                Log.w("Loopcut", "Could not notify sticker pack observers at " + uri, error);
            }
        }
    }

    Snapshot snapshot() {
        synchronized (FILE_LOCK) {
            try {
                return readSnapshot();
            } catch (IOException error) {
                Log.e("Loopcut", "Could not read sticker pack", error);
                return Snapshot.EMPTY;
            }
        }
    }

    File asset(Snapshot pack, String fileName) {
        if (!pack.hasAsset(fileName)) {
            return null;
        }
        File file = new File(folder, fileName);
        return file.isFile() ? file : null;
    }

    private Snapshot readSnapshot() throws IOException {
        byte[] content;
        try {
            content = Files.readAllBytes(manifest.toPath());
        } catch (NoSuchFileException ignored) {
            return Snapshot.EMPTY;
        }

        try {
            JSONObject data = new JSONObject(new String(content, StandardCharsets.UTF_8));
            JSONArray entries = data.getJSONArray("gifs");
            long version = data.getLong("version");
            if (entries.length() < 1 || entries.length() > MAX_STICKERS || version <= 0) {
                throw new JSONException("Invalid sticker pack metadata");
            }
            List<String> ids = new ArrayList<>(entries.length());
            for (int index = 0; index < entries.length(); index++) {
                String id = entries.getString(index);
                if (!GIF_ID.matcher(id).matches() || ids.contains(id)) {
                    throw new JSONException("Invalid sticker identifier");
                }
                ids.add(id);
            }
            return new Snapshot(ids, version);
        } catch (JSONException error) {
            throw new IOException("Could not read your saved sticker pack.", error);
        }
    }

    private void writeSnapshot(Snapshot pack) throws IOException {
        JSONObject data = new JSONObject();
        try {
            data.put("version", pack.version);
            data.put("gifs", new JSONArray(pack.gifIds));
        } catch (JSONException error) {
            throw new IOException("Could not save the sticker pack information.", error);
        }

        File temporary = File.createTempFile("pack-", ".tmp", folder);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(data.toString().getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            Files.move(temporary.toPath(), manifest.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            temporary.delete();
        }
    }

    private static void writeAsset(File source, File target, int limit) throws IOException {
        if (source == null || !source.isFile() || source.length() == 0 || source.length() > limit) {
            throw new IOException("A sticker or tray image could not be saved.");
        }
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[16384];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw new IOException("A sticker or tray image is too large.");
                }
                output.write(buffer, 0, read);
            }
            output.getFD().sync();
        }
    }

    private static String gifName(String id) {
        return "gif_" + id + ".webp";
    }

    private static String trayName(String id) {
        return "tray_" + id + ".png";
    }

    static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.emptyList(), 0);
        private final List<String> gifIds;
        final long version;

        private Snapshot(List<String> gifIds, long version) {
            this.gifIds = gifIds;
            this.version = version;
        }

        String currentTray() {
            return gifIds.isEmpty() ? null : trayName(gifIds.get(0));
        }

        List<String> stickerFiles() {
            List<String> files = new ArrayList<>();
            for (String id : gifIds) {
                files.add(gifName(id));
            }
            if (gifIds.size() == 1 || gifIds.size() == 2) {
                files.add(SPARKLE_FILE);
            }
            if (gifIds.size() == 1) {
                files.add(HEART_FILE);
            }
            return files;
        }

        private boolean hasAsset(String fileName) {
            // Keep older tray and companion URIs readable while WhatsApp refreshes its cache.
            if (!gifIds.isEmpty() && (SPARKLE_FILE.equals(fileName) || HEART_FILE.equals(fileName))) {
                return true;
            }
            for (String id : gifIds) {
                if (gifName(id).equals(fileName) || trayName(id).equals(fileName)) {
                    return true;
                }
            }
            return false;
        }
    }
}
