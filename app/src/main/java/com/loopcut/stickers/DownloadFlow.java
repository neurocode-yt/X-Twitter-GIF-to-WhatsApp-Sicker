package com.loopcut.stickers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class DownloadFlow {
    private final Context context;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    private final Set<TwitterGifSource.Media> selection = new LinkedHashSet<>();
    private Runnable observer;
    private String currentLink = "";
    TwitterGifSource.Post post;
    MediaDownloads.Result result;
    boolean running;
    String progress;
    String error;
    String completedExport;

    DownloadFlow(Context context) {
        this.context = context.getApplicationContext();
    }

    void observe(Runnable observer) {
        this.observer = observer;
        notifyObserver();
    }

    void linkChanged(String link) {
        if (currentLink.equals(link)) return;
        currentLink = link;
        post = null;
        selection.clear();
        error = null;
        notifyObserver();
    }

    void find(String link) {
        if (running) return;
        linkChanged(link);
        if (link.trim().isEmpty()) {
            error = "Paste an X or Twitter post link first.";
            notifyObserver();
            return;
        }
        post = null;
        result = null;
        selection.clear();
        begin("Finding media…");
        new Thread(() -> {
            try {
                TwitterGifSource.Post found = TwitterGifSource.lookup(link);
                mainThread.post(() -> {
                    if (currentLink.equals(link)) {
                        post = found;
                        selection.addAll(found.media);
                    }
                    finish(null);
                });
            } catch (IOException exception) {
                mainThread.post(() -> finish(currentLink.equals(link)
                        ? message(exception, "Couldn’t load this post. Try again.") : null));
            } catch (RuntimeException exception) {
                Log.w("Loopcut", "Media lookup failed", exception);
                mainThread.post(() -> finish("Couldn’t load this post. Try again."));
            }
        }, "Loopcut media lookup").start();
    }

    void save() {
        if (running || post == null || selection.isEmpty()) return;
        TwitterGifSource.Post savingPost = post;
        List<TwitterGifSource.Media> selected = new ArrayList<>();
        for (TwitterGifSource.Media item : savingPost.media) {
            if (selection.contains(item)) selected.add(item);
        }
        result = null;
        begin("Saving files…");
        new Thread(() -> {
            try {
                MediaDownloads.Result saved = MediaDownloads.save(context, savingPost, selected,
                        status -> mainThread.post(() -> {
                            progress = status;
                            notifyObserver();
                        }));
                mainThread.post(() -> {
                    result = saved;
                    if (post == savingPost && !saved.saved.isEmpty()) {
                        selection.clear();
                        selection.addAll(saved.failed);
                    }
                    finish(null);
                });
            } catch (RuntimeException exception) {
                Log.w("Loopcut", "Media saving failed", exception);
                mainThread.post(() -> finish("Couldn’t save the selected files. Try again."));
            }
        }, "Loopcut media saver").start();
    }

    void exportVideo(String link, VideoExport.Format format) {
        if (running) return;
        result = null;
        begin("Finding video…");
        new Thread(() -> {
            File source = null;
            File output = null;
            try {
                TwitterGifSource.Post found = TwitterGifSource.lookup(link);
                TwitterGifSource.Media movie = null;
                for (TwitterGifSource.Media item : found.media) {
                    if ("video".equals(item.kind) || "gif".equals(item.kind)) {
                        movie = item;
                        break;
                    }
                }
                if (movie == null) throw new IOException("This post has no video or GIF to convert.");
                source = File.createTempFile("video-export-", ".mp4", context.getCacheDir());
                output = File.createTempFile("video-export-", ".tmp", context.getCacheDir());
                TwitterGifSource.download(movie, source);
                mainThread.post(() -> {
                    progress = format == VideoExport.Format.GIF ? "Encoding GIF…" : "Making MP4 loop…";
                    notifyObserver();
                });
                VideoExport.convert(source, output, format);
                String name = "x-" + found.id + "-" + movie.index + "-" + format.filename;
                MediaDownloads.Saved saved = MediaDownloads.saveFile(context, output, name, format.mime);
                mainThread.post(() -> {
                    completedExport = link;
                    result = new MediaDownloads.Result(Collections.singletonList(saved),
                            Collections.emptyList(), Collections.emptyList());
                    finish(null);
                });
            } catch (IOException exception) {
                mainThread.post(() -> finish(message(exception, "Couldn’t export this video.")));
            } catch (RuntimeException exception) {
                Log.w("Loopcut", "Video export failed", exception);
                mainThread.post(() -> finish("Couldn’t export this video."));
            } finally {
                if (source != null) source.delete();
                if (output != null) output.delete();
            }
        }, "Loopcut video export").start();
    }

    void select(TwitterGifSource.Media media, boolean checked) {
        if (running || post == null) return;
        boolean changed = checked ? selection.add(media) : selection.remove(media);
        if (changed) notifyObserver();
    }

    boolean isSelected(TwitterGifSource.Media media) {
        return selection.contains(media);
    }

    int selectedCount() {
        return selection.size();
    }

    private void begin(String status) {
        running = true;
        error = null;
        progress = status;
        notifyObserver();
    }

    private void finish(String failure) {
        running = false;
        progress = null;
        error = failure;
        notifyObserver();
    }

    private void notifyObserver() {
        if (observer != null) observer.run();
    }

    private static String message(IOException exception, String fallback) {
        String detail = exception.getMessage();
        return detail == null || detail.trim().isEmpty() ? fallback : detail;
    }
}
