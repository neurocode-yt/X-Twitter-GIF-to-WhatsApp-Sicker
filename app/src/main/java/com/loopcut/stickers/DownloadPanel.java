package com.loopcut.stickers;

import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.loopcut.stickers.MainActivity.INK;
import static com.loopcut.stickers.MainActivity.LIME;
import static com.loopcut.stickers.MainActivity.LINE;
import static com.loopcut.stickers.MainActivity.MUTED;
import static com.loopcut.stickers.MainActivity.PANEL;
import static com.loopcut.stickers.MainActivity.TEXT;

final class DownloadPanel extends LinearLayout {
    private final MainActivity activity;
    private final DownloadFlow flow;
    private final Runnable startDownload;
    private final boolean videoExports;
    private final LinearLayout savedFiles;
    private final LinearLayout attachments;
    private final TextView location;
    private final List<CheckBox> boxes = new ArrayList<>();
    private TextView selectedCount;
    private Button save;
    private View nextAction;
    private TwitterGifSource.Post shownPost;
    private MediaDownloads.Result shownResult;

    DownloadPanel(MainActivity activity, DownloadFlow flow, Runnable startDownload, boolean videoExports) {
        super(activity);
        this.activity = activity;
        this.flow = flow;
        this.startDownload = startDownload;
        this.videoExports = videoExports;
        setOrientation(VERTICAL);
        savedFiles = activity.column();
        attachments = activity.column();
        activity.append(this, savedFiles, 18);
        activity.append(this, attachments, 18);
        location = activity.text("Files are saved in Downloads / Loopcut.", 13, MUTED, "sans-serif");
        activity.append(this, location, 14);
    }

    void render() {
        if (shownResult != flow.result) {
            shownResult = flow.result;
            showSavedFiles();
        }
        if (shownPost != flow.post) {
            shownPost = flow.post;
            showAttachments();
            if (nextAction != null && isShown()) reveal(nextAction);
        }
        savedFiles.setVisibility(shownResult == null ? GONE : VISIBLE);
        attachments.setVisibility(shownPost == null ? GONE : VISIBLE);
        location.setVisibility(shownResult == null && shownPost == null ? VISIBLE : GONE);

        if (save != null) {
            int selected = flow.selectedCount();
            selectedCount.setText(selected + " selected");
            boolean enabled = selected > 0 && !flow.running;
            for (int index = 0; index < boxes.size(); index++) {
                CheckBox box = boxes.get(index);
                box.setEnabled(!flow.running);
                box.setChecked(flow.isSelected(shownPost.media.get(index)));
            }
            save.setEnabled(enabled);
            save.setAlpha(enabled || flow.running ? 1f : 0.5f);
            save.setText(flow.running ? flow.progress : selected > 1
                    ? "Download " + selected + " files" : "Download selected");
        }
    }

    private void showAttachments() {
        attachments.removeAllViews();
        boxes.clear();
        save = null;
        nextAction = null;
        if (shownPost == null) return;

        LinearLayout summary = activity.row();
        TextView title = sectionTitle("Attachments");
        summary.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        selectedCount = activity.text("", 12, LIME, "sans-serif-medium");
        selectedCount.setPadding(activity.dp(9), activity.dp(4), activity.dp(9), activity.dp(4));
        selectedCount.setBackground(activity.shape(0xff223126, 30, LINE));
        summary.addView(selectedCount, new LinearLayout.LayoutParams(-2, -2));
        activity.append(attachments, summary, 0);

        LinearLayout rows = activity.column();
        rows.setBackground(activity.shape(PANEL, 17, LINE));
        rows.setPadding(activity.dp(12), activity.dp(4), activity.dp(12), activity.dp(4));
        activity.append(attachments, rows, 10);
        ColorStateList checkTint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{LIME, MUTED});
        for (TwitterGifSource.Media media : shownPost.media) {
            LinearLayout row = activity.row();
            CheckBox select = new CheckBox(activity);
            select.setButtonTintList(checkTint);
            select.setTextColor(TEXT);
            select.setTextSize(14);
            select.setText(label(media));
            select.setMinHeight(activity.dp(47));
            select.setChecked(flow.isSelected(media));
            select.setOnCheckedChangeListener((button, checked) -> flow.select(media, checked));
            boxes.add(select);
            row.addView(select, new LinearLayout.LayoutParams(0, -2, 1));
            TextView type = activity.text(media.extension.toUpperCase(Locale.ROOT), 12, MUTED, "sans-serif-medium");
            type.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(type, new LinearLayout.LayoutParams(-2, -2));
            activity.append(rows, row, 0);
        }

        save = activity.button("Download selected", 15, INK, LIME, 14, 0);
        save.setOnClickListener(view -> startDownload.run());
        activity.append(attachments, save, 12, 49);
        nextAction = summary;
    }

    private void showSavedFiles() {
        savedFiles.removeAllViews();
        if (shownResult == null) return;
        if (!shownResult.saved.isEmpty()) {
            LinearLayout title = activity.row();
            title.addView(sectionTitle(videoExports ? "Export ready" : "Downloaded"),
                    new LinearLayout.LayoutParams(0, -2, 1));
            int count = shownResult.saved.size();
            TextView size = activity.text(count == 1 ? "1 file" : count + " files", 12, LIME, "sans-serif-medium");
            title.addView(size, new LinearLayout.LayoutParams(-2, -2));
            activity.append(savedFiles, title, 0);
            activity.append(savedFiles,
                    activity.text("Downloads / Loopcut", 13, MUTED, "sans-serif"), 6);
            LinearLayout rows = activity.column();
            rows.setBackground(activity.shape(PANEL, 17, LINE));
            rows.setPadding(activity.dp(12), activity.dp(4), activity.dp(8), activity.dp(4));
            activity.append(savedFiles, rows, 10);
            for (MediaDownloads.Saved file : shownResult.saved) {
                LinearLayout row = activity.row();
                TextView name = activity.text(file.filename, 13, TEXT, "sans-serif-medium");
                name.setMaxLines(2);
                name.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                String action = videoExports ? "Preview" : "Open";
                Button open = activity.button(action, 13, LIME, 0xff30344a, 10, 0);
                open.setContentDescription(action + " " + file.filename);
                open.setOnClickListener(view -> {
                    if (videoExports) preview(file);
                    else open(file);
                });
                LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(activity.dp(80), activity.dp(45));
                openParams.setMarginStart(activity.dp(8));
                row.addView(open, openParams);
                activity.append(rows, row, 3, 48);
            }
        }
        if (!shownResult.errors.isEmpty()) {
            TextView error = activity.text(TextUtils.join("\n", shownResult.errors), 13,
                    MainActivity.ERROR, "sans-serif");
            error.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            activity.append(savedFiles, error, 8);
        }
        if (isShown()) reveal(savedFiles);
    }

    private TextView sectionTitle(String label) {
        TextView title = activity.text(label, 22, TEXT, "sans-serif-medium");
        title.setAccessibilityHeading(true);
        return title;
    }

    private void reveal(View view) {
        post(() -> view.requestRectangleOnScreen(new Rect(0, 0, view.getWidth(),
                Math.min(view.getHeight(), activity.dp(100))), false));
    }

    private void open(MediaDownloads.Saved file) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException exception) {
            Toast.makeText(activity, "Open the file from Downloads / Loopcut.", Toast.LENGTH_LONG).show();
        }
    }

    private void preview(MediaDownloads.Saved file) {
        if ("video/mp4".equals(file.mimeType)) {
            VideoView video = new VideoView(activity);
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("MP4 loop")
                    .setView(video).setNegativeButton("Close", null)
                    .setPositiveButton("Open file", (sheet, action) -> open(file)).create();
            video.setOnPreparedListener(player -> {
                player.setLooping(true);
                video.start();
            });
            video.setOnErrorListener((player, what, extra) -> {
                dialog.dismiss();
                open(file);
                return true;
            });
            dialog.setOnDismissListener(sheet -> video.stopPlayback());
            dialog.show();
            video.setVideoURI(file.uri);
            return;
        }

        try {
            Drawable drawable = ImageDecoder.decodeDrawable(
                    ImageDecoder.createSource(activity.getContentResolver(), file.uri));
            ImageView image = new ImageView(activity);
            image.setAdjustViewBounds(true);
            image.setImageDrawable(drawable);
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Animated GIF")
                    .setView(image).setNegativeButton("Close", null)
                    .setPositiveButton("Open file", (sheet, action) -> open(file)).create();
            if (drawable instanceof AnimatedImageDrawable animation) {
                dialog.setOnDismissListener(sheet -> animation.stop());
                animation.start();
            }
            dialog.show();
        } catch (IOException | RuntimeException error) {
            open(file);
        }
    }

    private static String label(TwitterGifSource.Media media) {
        return switch (media.kind) {
            case "photo" -> "Photo " + media.index;
            case "gif" -> "GIF clip " + media.index;
            default -> "Video " + media.index;
        };
    }
}
