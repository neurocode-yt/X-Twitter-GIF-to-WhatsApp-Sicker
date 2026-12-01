package com.loopcut.stickers;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public final class StickerContentProvider extends ContentProvider {
    private static final int METADATA = 1;
    private static final int SINGLE_PACK = 2;
    private static final int STICKERS = 3;
    private static final int ASSET = 4;

    private static final String[] METADATA_COLUMNS = {
            "sticker_pack_identifier",
            "sticker_pack_name",
            "sticker_pack_publisher",
            "sticker_pack_icon",
            "android_play_store_link",
            "ios_app_download_link",
            "sticker_pack_publisher_email",
            "sticker_pack_publisher_website",
            "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website",
            "image_data_version",
            "whatsapp_will_not_cache_stickers",
            "animated_sticker_pack"
    };

    private static final String[] STICKER_COLUMNS = {
            "sticker_file_name", "sticker_emoji", "sticker_accessibility_text"
    };

    private final UriMatcher matcher = new UriMatcher(UriMatcher.NO_MATCH);
    private StickerPackStore store;
    private String authority;

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context == null) {
            return false;
        }
        store = new StickerPackStore(context);
        authority = StickerPackStore.authority(context);
        matcher.addURI(authority, "metadata", METADATA);
        matcher.addURI(authority, "metadata/*", SINGLE_PACK);
        matcher.addURI(authority, "stickers/*", STICKERS);
        matcher.addURI(authority, "stickers_asset/*/*", ASSET);
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        int route = matcher.match(uri);
        MatrixCursor cursor;
        if (route == METADATA || route == SINGLE_PACK) {
            cursor = new MatrixCursor(METADATA_COLUMNS);
            StickerPackStore.Snapshot pack = store.snapshot();
            String tray = pack.currentTray();
            if (tray != null && (route == METADATA || isPack(uri.getLastPathSegment()))) {
                cursor.addRow(new Object[] {
                        StickerPackStore.PACK_ID, StickerPackStore.PACK_NAME, StickerPackStore.PUBLISHER,
                        tray, "", "", "", "", "", "", Long.toString(pack.version), 0, 1
                });
            }
        } else if (route == STICKERS) {
            cursor = new MatrixCursor(STICKER_COLUMNS);
            if (isPack(uri.getLastPathSegment())) {
                for (String name : store.snapshot().stickerFiles()) {
                    cursor.addRow(stickerRow(name));
                }
            }
        } else {
            throw new IllegalArgumentException("Unknown sticker pack URI: " + uri);
        }
        cursor.setNotificationUri(getContext().getContentResolver(), uri);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        switch (matcher.match(uri)) {
            case METADATA:
                return "vnd.android.cursor.dir/vnd." + authority + ".metadata";
            case SINGLE_PACK:
                return "vnd.android.cursor.item/vnd." + authority + ".metadata";
            case STICKERS:
                return "vnd.android.cursor.dir/vnd." + authority + ".stickers";
            case ASSET:
                File file = findAsset(uri);
                if (file != null) {
                    return file.getName().endsWith(".png") ? "image/png" : "image/webp";
                }
                return null;
            default:
                throw new IllegalArgumentException("Unknown sticker pack URI: " + uri);
        }
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        ParcelFileDescriptor descriptor = openFile(uri, mode);
        return new AssetFileDescriptor(descriptor, 0, descriptor.getStatSize());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Sticker files are read-only.");
        }
        File file = matcher.match(uri) == ASSET ? findAsset(uri) : null;
        if (file == null) {
            throw new FileNotFoundException("Sticker file not found: " + uri);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Sticker provider is read-only.");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Sticker provider is read-only.");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Sticker provider is read-only.");
    }

    private File findAsset(Uri uri) {
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 3 || !isPack(segments.get(1))) {
            return null;
        }
        return store.asset(store.snapshot(), segments.get(2));
    }

    private static boolean isPack(String identifier) {
        return StickerPackStore.PACK_ID.equals(identifier);
    }

    private static Object[] stickerRow(String fileName) {
        if (StickerPackStore.SPARKLE_FILE.equals(fileName)) {
            return new Object[] {fileName, "✨", "Pulsing sparkles."};
        }
        if (StickerPackStore.HEART_FILE.equals(fileName)) {
            return new Object[] {fileName, "💗", "A pulsing pink heart."};
        }
        return new Object[] {fileName, "🎞️", null};
    }
}
