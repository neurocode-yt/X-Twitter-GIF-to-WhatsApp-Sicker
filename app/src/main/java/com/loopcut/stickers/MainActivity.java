package com.loopcut.stickers;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;

public final class MainActivity extends Activity {
    static final int BACK = 0xff11121c;
    static final int PANEL = 0xff1b1d2b;
    static final int LINE = 0xff3a3e54;
    static final int TEXT = 0xfff6f5ff;
    static final int MUTED = 0xffb9b9cb;
    static final int LIME = 0xffbdf383;
    static final int INK = 0xff161b22;
    private static final int LAVENDER = 0xffd6ccff;
    static final int ERROR = 0xffffb4a8;
    private static final int IMPORT_REQUEST = 40;
    private static final int DOWNLOAD_PERMISSION_REQUEST = 41;
    private static final String WHATSAPP = "com.whatsapp";
    private static final String BUSINESS = "com.whatsapp.w4b";
    private static final String ADD_PACK = "com.whatsapp.intent.action.ENABLE_STICKER_PACK";

    private StickerPackStore store;
    private Conversion conversion;
    private DownloadFlow downloads;
    private DownloadFlow exports;
    private DownloadPanel downloadPanel;
    private DownloadPanel exportPanel;
    private LinearLayout stickerPanel;
    private ScrollView scroll;
    private Button stickerTab;
    private Button downloadTab;
    private Button videoTab;
    private Button gifFormat;
    private Button soundFormat;
    private LinearLayout formats;
    private TextView heading;
    private TextView accent;
    private TextView description;
    private EditText link;
    private Button convert;
    private Button add;
    private FrameLayout inputFrame;
    private TextView feedback;
    private TextView count;
    private TextView packNote;
    private ImageView image;
    private View emptyPreview;
    private ProgressBar progress;
    private File shownSticker;
    private boolean visible;
    private enum Mode { STICKERS, VIDEO, DOWNLOADS }
    private Mode mode = Mode.STICKERS;
    private VideoExport.Format exportFormat = VideoExport.Format.GIF;
    private String clipboardLink;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new StickerPackStore(getApplicationContext());
        Session retained = (Session) getLastNonConfigurationInstance();
        conversion = retained == null ? new Conversion(this, store) : retained.conversion();
        downloads = retained == null ? new DownloadFlow(this) : retained.downloads();
        exports = retained == null ? new DownloadFlow(this) : retained.exports();
        if (state != null) {
            mode = Mode.valueOf(state.getString("mode", Mode.STICKERS.name()));
            exportFormat = VideoExport.Format.valueOf(state.getString("format", VideoExport.Format.GIF.name()));
            clipboardLink = state.getString("clipboardLink");
        } else if (getPreferences(MODE_PRIVATE).getBoolean("downloads", false)) {
            mode = Mode.DOWNLOADS;
        }
        setContentView(makeScreen());
        applyMode();
        if (state != null) {
            link.setText(state.getString("link", ""));
        } else {
            readShare(getIntent());
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        conversion.observe(this::render);
        downloads.observe(this::render);
        exports.observe(this::render);
    }

    @Override
    protected void onStop() {
        visible = false;
        conversion.observe(null);
        downloads.observe(null);
        exports.observe(null);
        stopPreview();
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readShare(intent);
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return new Session(conversion, downloads, exports);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString("link", link.getText().toString());
        state.putString("mode", mode.name());
        state.putString("format", exportFormat.name());
        state.putString("clipboardLink", clipboardLink);
        super.onSaveInstanceState(state);
    }

    private View makeScreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff26223a, BACK, BACK}));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout centered = new FrameLayout(this);
        centered.setFocusableInTouchMode(true);
        scroll.addView(centered, new ScrollView.LayoutParams(-1, -2));
        LinearLayout page = column();
        page.setPadding(dp(22), dp(17), dp(22), dp(23));
        centered.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        centered.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = Math.min(right - left, dp(484));
            if (width > 0 && page.getLayoutParams().width != width) {
                page.getLayoutParams().width = width;
                page.requestLayout();
            }
        });
        centered.requestFocus();

        LinearLayout brand = row();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_loopcut);
        brand.addView(logo, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView appName = text(getString(R.string.app_name), 22, TEXT, "sans-serif-medium");
        LinearLayout.LayoutParams appNameParams = new LinearLayout.LayoutParams(-2, -2);
        appNameParams.setMarginStart(dp(10));
        brand.addView(appName, appNameParams);
        append(page, brand, 0);

        LinearLayout modes = row();
        modes.setBackground(shape(0xff171826, 16, LINE));
        modes.setPadding(dp(4), dp(4), dp(4), dp(4));
        append(page, modes, 17);
        stickerTab = button("Stickers", 14, TEXT, PANEL, 11, 0);
        videoTab = button("Video GIF", 14, TEXT, PANEL, 11, 0);
        downloadTab = button("Downloads", 14, TEXT, PANEL, 11, 0);
        modes.addView(stickerTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        modes.addView(videoTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        modes.addView(downloadTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        stickerTab.setOnClickListener(view -> switchMode(Mode.STICKERS));
        videoTab.setOnClickListener(view -> switchMode(Mode.VIDEO));
        downloadTab.setOnClickListener(view -> switchMode(Mode.DOWNLOADS));

        heading = text("", 40, TEXT, "sans-serif-black");
        heading.setLetterSpacing(-0.04f);
        heading.setAccessibilityHeading(true);
        append(page, heading, 25);
        accent = text("", 40, LIME, "sans-serif-black");
        accent.setLetterSpacing(-0.04f);
        append(page, accent, 0);
        description = text("", 15, MUTED, "sans-serif");
        description.setLineSpacing(dp(3), 1f);
        append(page, description, 13);

        LinearLayout form = column();
        form.setBackground(shape(PANEL, 23, LINE));
        form.setPadding(dp(15), dp(15), dp(15), dp(15));
        append(page, form, 23);

        TextView linkLabel = text("Post link", 14, TEXT, "sans-serif-medium");
        append(form, linkLabel, 0);
        inputFrame = new FrameLayout(this);
        inputFrame.setBackground(shape(BACK, 13, LINE));
        append(form, inputFrame, 9, 56);
        LinearLayout inputRow = row();
        inputRow.setPadding(dp(12), 0, dp(5), 0);
        inputFrame.addView(inputRow, new FrameLayout.LayoutParams(-1, -1));
        LoopArt linkGlyph = new LoopArt(this, LoopArt.LINK, MUTED);
        inputRow.addView(linkGlyph, new LinearLayout.LayoutParams(dp(19), dp(19)));
        link = new EditText(this);
        link.setId(View.generateViewId());
        linkLabel.setLabelFor(link.getId());
        link.setSingleLine(true);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        link.setImeOptions(EditorInfo.IME_ACTION_GO);
        link.setHint("Paste or enter an X post link");
        link.setTextSize(14);
        link.setTextColor(TEXT);
        link.setHintTextColor(0xffa1aea5);
        link.setBackground(null);
        link.setPadding(dp(9), 0, dp(6), 0);
        link.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        link.setOnFocusChangeListener((view, focused) -> updateInputOutline());
        inputRow.addView(link, new LinearLayout.LayoutParams(0, -1, 1));
        formats = row();
        formats.setBackground(shape(BACK, 13, LINE));
        formats.setPadding(dp(4), dp(4), dp(4), dp(4));
        gifFormat = button("GIF · silent", 13, TEXT, PANEL, 9, 0);
        soundFormat = button("MP4 · with audio", 13, TEXT, PANEL, 9, 0);
        formats.addView(gifFormat, new LinearLayout.LayoutParams(0, dp(44), 1));
        formats.addView(soundFormat, new LinearLayout.LayoutParams(0, dp(44), 1));
        gifFormat.setOnClickListener(view -> chooseFormat(VideoExport.Format.GIF));
        soundFormat.setOnClickListener(view -> chooseFormat(VideoExport.Format.MP4));
        append(form, formats, 10);

        FrameLayout primary = new FrameLayout(this);
        append(form, primary, 11, 51);
        convert = button("Convert to sticker", 15, INK, LIME, 14, 0);
        primary.addView(convert, new FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this);
        progress.setIndeterminateTintList(ColorStateList.valueOf(INK));
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(19), dp(19),
                Gravity.END | Gravity.CENTER_VERTICAL);
        progressParams.setMarginEnd(dp(15));
        primary.addView(progress, progressParams);
        convert.setId(View.generateViewId());
        convert.setOnClickListener(view -> submitLink());
        link.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO) return false;
            submitLink();
            return true;
        });
        feedback = text("", 13, ERROR, "sans-serif");
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        append(form, feedback, 10);
        feedback.setVisibility(View.GONE);
        link.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                conversion.clearError();
                downloads.linkChanged(s.toString());
                exports.linkChanged(s.toString());
                updateActionText();
            }
            @Override public void afterTextChanged(Editable editable) {}
        });

        stickerPanel = column();
        append(page, stickerPanel, 0);
        addStickerPreview();
        downloadPanel = new DownloadPanel(this, downloads, this::downloadSelected, false);
        append(page, downloadPanel, 0);
        exportPanel = new DownloadPanel(this, exports, this::downloadSelected, true);
        append(page, exportPanel, 0);
        return root;
    }

    private void addStickerPreview() {
        LinearLayout previewHeader = row();
        TextView title = text("Preview", 22, TEXT, "sans-serif-medium");
        title.setAccessibilityHeading(true);
        previewHeader.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        count = text("", 12, LIME, "sans-serif-medium");
        count.setPadding(dp(9), dp(4), dp(9), dp(4));
        count.setBackground(shape(0xff26283a, 30, LINE));
        previewHeader.addView(count, new LinearLayout.LayoutParams(-2, -2));
        append(stickerPanel, previewHeader, 23);

        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(shape(0xff1a1c2a, 19, LINE));
        preview.setClipToOutline(true);
        preview.addView(new LoopArt(this, LoopArt.GRID, 0xff27283a), new FrameLayout.LayoutParams(-1, -1));
        append(stickerPanel, preview, 10, 150);
        image = new ImageView(this);
        image.setPadding(dp(8), dp(6), dp(8), dp(6));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("Latest animated sticker");
        preview.addView(image, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout placeholder = column();
        placeholder.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams placeholderParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        preview.addView(placeholder, placeholderParams);
        LoopArt artwork = new LoopArt(this, LoopArt.PLACEHOLDER, LIME);
        placeholder.addView(artwork, new LinearLayout.LayoutParams(dp(104), dp(82)));
        TextView emptyLabel = text("Your sticker will appear here", 13, MUTED, "sans-serif-medium");
        emptyLabel.setGravity(Gravity.CENTER);
        append(placeholder, emptyLabel, 4);
        emptyPreview = placeholder;

        add = button("Add to WhatsApp", 15, LIME, 0xff222a2c, 14, 0xff505b68);
        add.setOnClickListener(view -> addToWhatsApp());
        append(stickerPanel, add, 13, 50);

        packNote = text("", 12, MUTED, "sans-serif");
        packNote.setGravity(Gravity.CENTER);
        packNote.setLineSpacing(dp(2), 1f);
        append(stickerPanel, packNote, 8);
    }

    private void readShare(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared == null || shared.length() == 0) return;
        clipboardLink = null;
        link.setText(shared);
        link.setSelection(0);
    }

    private String readClipboard() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        CharSequence pasted = clip == null || clip.getItemCount() == 0
                ? null : clip.getItemAt(0).getText();
        return pasted == null ? "" : pasted.toString().trim();
    }

    private void submitLink() {
        if (busy()) return;
        if (usesClipboard()) {
            String pasted = readClipboard();
            if (!pasted.isEmpty()) {
                clipboardLink = pasted;
                if (!pasted.contentEquals(link.getText())) link.setText(pasted);
                clipboardLink = link.getText().toString();
            } else if (link.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, "Copy an X post link first.", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        hideKeyboard();
        String submitted = link.getText().toString();
        switch (mode) {
            case STICKERS -> conversion.start(submitted);
            case VIDEO -> downloadSelected();
            case DOWNLOADS -> downloads.find(submitted);
        }
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(link.getWindowToken(), 0);
        link.clearFocus();
        link.setSelection(0);
    }

    private void switchMode(Mode choice) {
        if (mode == choice || busy()) return;
        hideKeyboard();
        mode = choice;
        getPreferences(MODE_PRIVATE).edit().putBoolean("downloads", mode == Mode.DOWNLOADS).apply();
        applyMode();
        render();
        scroll.scrollTo(0, 0);
    }

    private void chooseFormat(VideoExport.Format format) {
        exportFormat = format;
        styleTab(gifFormat, format == VideoExport.Format.GIF);
        styleTab(soundFormat, format == VideoExport.Format.MP4);
    }

    private void applyMode() {
        switch (mode) {
            case STICKERS -> {
                heading.setText("Turn a GIF into");
                accent.setText("a sticker.");
                description.setText("Copy an X GIF post link and turn it into an animated WhatsApp sticker.");
            }
            case VIDEO -> {
                heading.setText("Turn X videos");
                accent.setText("into loops.");
                description.setText("Convert the first 6 seconds. Choose a silent GIF or an MP4 with the original audio.");
            }
            case DOWNLOADS -> {
                heading.setText("Save media");
                accent.setText("from X.");
                description.setText("Download photos, videos, and GIF clips from a public post.");
            }
        }
        accent.setTextColor(mode == Mode.VIDEO ? LAVENDER : LIME);
        styleTab(stickerTab, mode == Mode.STICKERS);
        styleTab(videoTab, mode == Mode.VIDEO);
        styleTab(downloadTab, mode == Mode.DOWNLOADS);
        chooseFormat(exportFormat);
        formats.setVisibility(mode == Mode.VIDEO ? View.VISIBLE : View.GONE);
        stickerPanel.setVisibility(mode == Mode.STICKERS ? View.VISIBLE : View.GONE);
        downloadPanel.setVisibility(mode == Mode.DOWNLOADS ? View.VISIBLE : View.GONE);
        exportPanel.setVisibility(mode == Mode.VIDEO ? View.VISIBLE : View.GONE);
    }

    private void styleTab(Button tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(selected ? INK : MUTED);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x29ffffff),
                shape(selected ? LAVENDER : 0x00000000, 11, 0), shape(Color.WHITE, 11, 0)));
    }

    private void render() {
        String completed = mode == Mode.STICKERS ? conversion.completedLink
                : mode == Mode.VIDEO ? exports.completedExport : null;
        if (completed != null) {
            conversion.completedLink = null;
            exports.completedExport = null;
            if (completed.contentEquals(link.getText())) link.setText("");
        }
        boolean running = busy();
        stickerTab.setEnabled(!running);
        videoTab.setEnabled(!running);
        downloadTab.setEnabled(!running);
        link.setEnabled(!running);
        gifFormat.setEnabled(!running);
        soundFormat.setEnabled(!running);
        convert.setEnabled(!running);
        updateActionText();
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
        String error = mode == Mode.STICKERS ? conversion.error : activeDownloads().error;
        feedback.setText(error);
        feedback.setVisibility(error == null ? View.GONE : View.VISIBLE);
        updateInputOutline();
        if (mode == Mode.STICKERS) {
            renderSticker();
        } else {
            stopPreview();
            if (mode == Mode.VIDEO) exportPanel.render();
            else downloadPanel.render();
        }
    }

    private boolean busy() {
        return conversion.running || downloads.running || exports.running;
    }

    private DownloadFlow activeDownloads() {
        return mode == Mode.VIDEO ? exports : downloads;
    }

    private void updateActionText() {
        String status = mode == Mode.STICKERS ? conversion.progress : activeDownloads().progress;
        String action = mode == Mode.DOWNLOADS
                ? (usesClipboard() ? "Paste & find media" : "Find media")
                : (usesClipboard() ? "Paste & convert" : "Convert");
        convert.setText(status != null ? status : action);
    }

    private boolean usesClipboard() {
        String entered = link.getText().toString();
        return entered.equals(clipboardLink) || entered.trim().isEmpty();
    }

    private void renderSticker() {
        int stickers = store.stickerCount();
        boolean ready = stickers > 0 && store.isReady();
        count.setVisibility(ready ? View.VISIBLE : View.GONE);
        count.setText(stickers == 1 ? "1 GIF in pack" : stickers + " GIFs in pack");
        add.setEnabled(ready && !conversion.running);
        add.setAlpha(ready && !conversion.running ? 1f : 0.54f);
        packNote.setVisibility(ready ? View.VISIBLE : View.GONE);
        if (stickers == 1) packNote.setText("Includes 2 starter stickers to meet WhatsApp’s 3-sticker minimum.");
        else if (stickers == 2) packNote.setText("Includes 1 starter sticker to meet WhatsApp’s 3-sticker minimum.");
        else if (stickers >= 30) packNote.setText("Your Loopcut pack is full.");
        else packNote.setVisibility(View.GONE);

        File current = ready ? store.preview() : null;
        if (current != null && !current.equals(shownSticker)) {
            stopPreview();
            try {
                Drawable decoded = ImageDecoder.decodeDrawable(ImageDecoder.createSource(current));
                image.setImageDrawable(decoded);
                shownSticker = current;
            } catch (IOException | RuntimeException exception) {
                Log.w("Loopcut", "Preview unavailable", exception);
                image.setImageDrawable(null);
                shownSticker = null;
            }
        }
        if (current == null) {
            stopPreview();
            image.setImageDrawable(null);
            shownSticker = null;
        }
        image.setVisibility(shownSticker == null ? View.GONE : View.VISIBLE);
        emptyPreview.setVisibility(shownSticker == null ? View.VISIBLE : View.GONE);
        if (visible && image.getDrawable() instanceof AnimatedImageDrawable animation && !animation.isRunning()) {
            animation.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
            animation.start();
        }
    }

    private void stopPreview() {
        if (image.getDrawable() instanceof AnimatedImageDrawable animation) animation.stop();
    }

    private void updateInputOutline() {
        String error = mode == Mode.STICKERS ? conversion.error : activeDownloads().error;
        int border = error != null ? ERROR : link.hasFocus() ? LIME : LINE;
        inputFrame.setBackground(shape(BACK, 13, border));
    }

    private void downloadSelected() {
        if (Build.VERSION.SDK_INT == 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, DOWNLOAD_PERMISSION_REQUEST);
            return;
        }
        saveSelectedMedia();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != DOWNLOAD_PERMISSION_REQUEST) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            saveSelectedMedia();
        } else {
            Toast.makeText(this, "Allow storage access to save files on Android 9.", Toast.LENGTH_LONG).show();
        }
    }

    private void saveSelectedMedia() {
        if (mode == Mode.VIDEO) exports.exportVideo(link.getText().toString(), exportFormat);
        else downloads.save();
    }

    private void addToWhatsApp() {
        boolean personal = isInstalled(WHATSAPP);
        boolean business = isInstalled(BUSINESS);
        if (personal && business) {
            new AlertDialog.Builder(this)
                    .setTitle("Add sticker pack to")
                    .setItems(new String[]{"WhatsApp", "WhatsApp Business"},
                            (dialog, selected) -> sendPack(selected == 0 ? WHATSAPP : BUSINESS))
                    .show();
        } else if (personal || business) {
            sendPack(personal ? WHATSAPP : BUSINESS);
        } else {
            Toast.makeText(this, "Install WhatsApp or WhatsApp Business to add your pack.", Toast.LENGTH_LONG).show();
        }
    }

    private boolean isInstalled(String packageName) {
        try {
            getPackageManager().getApplicationInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException exception) {
            return false;
        }
    }

    private void sendPack(String packageName) {
        Intent request = new Intent(ADD_PACK).setPackage(packageName)
                .putExtra("sticker_pack_id", StickerPackStore.PACK_ID)
                .putExtra("sticker_pack_authority", StickerPackStore.authority(this))
                .putExtra("sticker_pack_name", StickerPackStore.PACK_NAME);
        try {
            if (isAlreadyAdded(packageName)) {
                Intent openWhatsApp = getPackageManager().getLaunchIntentForPackage(packageName);
                if (openWhatsApp != null) {
                    Toast.makeText(this, "Find Loopcut GIFs in WhatsApp’s sticker tray.", Toast.LENGTH_LONG).show();
                    startActivity(openWhatsApp);
                    return;
                }
            }
            startActivityForResult(request, IMPORT_REQUEST);
        } catch (ActivityNotFoundException | SecurityException exception) {
            Toast.makeText(this, "Couldn’t add the pack. Check that WhatsApp is up to date.", Toast.LENGTH_LONG).show();
        }
    }

    private boolean isAlreadyAdded(String packageName) {
        Uri uri = new Uri.Builder().scheme("content").authority(packageName + ".provider.sticker_whitelist_check")
                .appendPath("is_whitelisted").appendQueryParameter("authority", StickerPackStore.authority(this))
                .appendQueryParameter("identifier", StickerPackStore.PACK_ID).build();
        try (Cursor result = getContentResolver().query(uri, null, null, null, null)) {
            int column = result == null ? -1 : result.getColumnIndex("result");
            return column >= 0 && result.moveToFirst() && result.getInt(column) == 1;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != IMPORT_REQUEST) return;
        if (result == RESULT_OK) {
            Toast.makeText(this, "Sticker pack added.", Toast.LENGTH_SHORT).show();
        } else if (data != null && data.hasExtra("validation_error")) {
            Log.w("Loopcut", "WhatsApp rejected the pack: " + data.getStringExtra("validation_error"));
            Toast.makeText(this, "WhatsApp couldn’t add this sticker pack.", Toast.LENGTH_LONG).show();
        }
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    void append(LinearLayout parent, View child, int top) {
        append(parent, child, top, -2);
    }

    void append(LinearLayout parent, View child, int top, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height == -2 ? -2 : dp(height));
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    TextView text(String value, int size, int color, String font) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(font, Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    Button button(String label, int size, int foreground, int fill, int radius, int border) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(size);
        button.setTextColor(foreground);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x29ffffff),
                shape(fill, radius, border), shape(Color.WHITE, radius, 0)));
        return button;
    }

    GradientDrawable shape(int fill, int radius, int border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (border != 0) drawable.setStroke(dp(1), border);
        return drawable;
    }

    int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private record Session(Conversion conversion, DownloadFlow downloads, DownloadFlow exports) {}
}
