# X gif to sticker

X gif to sticker downloads photos, videos, and GIF clips from public X or Twitter posts and converts GIF clips into animated WhatsApp stickers. It runs on Android 9 or newer.

## Download media

1. Copy a public post link from X or share the post to X gif to sticker.
2. Choose **Downloads** and tap **Paste & find media**. For a typed or shared link, tap **Find media**.
3. Select the attachments you want and tap **Download selected**. Open saved files from the results or find them in **Downloads / Loopcut**.

X gif to sticker downloads the source files. X serves GIF clips as MP4, so those downloads use the `.mp4` extension. Downloads are limited to 250 MiB per video or GIF clip and 25 MiB per photo. On Android 9, the app asks for storage permission the first time you save a download.

## Make a sticker

1. Copy a public GIF post link from X or share the post to X gif to sticker.
2. Choose **Stickers** and tap **Paste & convert**. For a typed or shared link, tap **Convert**.
3. Preview the result. Tap **Add to WhatsApp** and confirm in WhatsApp or WhatsApp Business. Look for **Loopcut GIFs** in the sticker tray.

WhatsApp requires at least three stickers per pack, so X gif to sticker adds up to two animated starter stickers. Your second and third GIFs replace the starters. The pack holds up to 30 GIF stickers, with the newest first.

Each saved sticker advances the pack’s data version and notifies observers of both the pack metadata and sticker list. WhatsApp controls when its sticker tray reloads. The app publishes updates automatically, but immediate tray refresh depends on WhatsApp.

## Make a video loop

1. Copy a public X video post link and choose **Video GIF**.
2. Choose **GIF · silent** for an animated GIF or **MP4 · with audio** to keep the source’s audio track when it has one.
3. Tap **Paste & convert**. The app exports the first six seconds, previews on repeat, and saves the file to **Downloads / Loopcut**. MP4 repeat playback in other apps depends on the player.

X gif to sticker sends the post ID to FxEmbed for lookup and fetches attachments from X’s media CDN. Stickers are generated on your device and saved in the app’s private storage. The app needs an internet connection for lookup and download. Sticker animations use the first 10 seconds of long GIFs and choose the first GIF when a post has several. Sticker conversion requires an X GIF attachment.

## Build

Open this folder in Android Studio with JDK 17 and Android SDK 35, then run the app. From a terminal, run `gradlew.bat assembleDebug` on Windows or `./gradlew assembleDebug` on macOS or Linux. The generated APK is in `app/build/outputs/apk/debug/`.

- [WhatsApp Android sticker format and import contract](https://github.com/WhatsApp/stickers/blob/main/Android/README.md)
- [FxEmbed API](https://docs.fxembed.com/api/introduction/)
