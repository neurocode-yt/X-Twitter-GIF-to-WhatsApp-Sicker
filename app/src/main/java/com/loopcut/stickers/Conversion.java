package com.loopcut.stickers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

final class Conversion {
    private final Context context;
    private final StickerPackStore store;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    private Runnable observer;
    boolean running;
    String progress;
    String error;
    String completedLink;

    Conversion(Context context, StickerPackStore store) {
        this.context = context.getApplicationContext();
        this.store = store;
    }

    void observe(Runnable observer) {
        this.observer = observer;
        notifyObserver();
    }

    void start(String link) {
        if (running) return;
        if (link.trim().isEmpty()) {
            error = "Paste a link to an X or Twitter post first.";
            notifyObserver();
            return;
        }
        if (store.stickerCount() >= StickerPackStore.MAX_STICKERS) {
            error = "Your pack already has 30 stickers, the WhatsApp limit.";
            notifyObserver();
            return;
        }
        error = null;
        running = true;
        progress = "Finding GIF…";
        notifyObserver();
        new Thread(() -> convert(link), "Loopcut converter").start();
    }

    void clearError() {
        if (error == null) return;
        error = null;
        notifyObserver();
    }

    private void convert(String link) {
        File temporary = null;
        String failure = null;
        try {
            temporary = Files.createTempDirectory(context.getCacheDir().toPath(), "clip-").toFile();
            File source = new File(temporary, "source.mp4");
            File sticker = new File(temporary, "sticker.webp");
            File tray = new File(temporary, "tray.png");
            TwitterGifSource.download(link, source);
            mainThread.post(() -> {
                progress = "Making sticker…";
                notifyObserver();
            });
            StickerEncoder.convert(source, sticker, tray);
            File sparkle = null;
            File heart = null;
            if (store.stickerCount() == 0) {
                sparkle = new File(temporary, "sparkle.webp");
                heart = new File(temporary, "heart.webp");
                StickerEncoder.createCompanion(sparkle, 0);
                StickerEncoder.createCompanion(heart, 1);
            }
            store.save(sticker, tray, sparkle, heart);
        } catch (IOException exception) {
            failure = exception.getMessage();
            if (failure == null || failure.trim().isEmpty()) failure = "Couldn’t make this sticker. Try again.";
        } catch (RuntimeException exception) {
            Log.w("Loopcut", "Conversion failed", exception);
            failure = "Couldn’t make this sticker. Try again.";
        } finally {
            if (temporary != null) {
                File[] files = temporary.listFiles();
                if (files != null) {
                    for (File file : files) file.delete();
                }
                temporary.delete();
            }
        }
        String finalFailure = failure;
        mainThread.post(() -> {
            running = false;
            progress = null;
            error = finalFailure;
            if (finalFailure == null) completedLink = link;
            notifyObserver();
        });
    }

    private void notifyObserver() {
        if (observer != null) observer.run();
    }
}
