# Loopverb

An Android music app for the songs you find on YouTube, TikTok and Instagram: import the audio, then slow it, bass-boost it, add reverb, cut the parts you skip, loop it, and share your version with friends.

> Personal-use app. Only download what you have the right to, and respect the creators and the platforms' terms.

## Features
- **Import** from a YouTube, TikTok or Instagram link (paste it, or Share → Loopverb). Songs live on your phone and play offline and in the background.
- **Effects per song**: speed, pitch, volume boost (up to +24 dB with a soft limiter), bass, reverb + room size, muffle, 8D, fades.
- **Effect curves**: make any effect change over the song (e.g. reverb swells into the chorus) with a graph editor.
- **Cuts**: remove parts of a song; playback fades out, skips, fades back in.
- **Presets** (global or per song, in categories) and **per-playlist presets**.
- **Synced lyrics** from LRCLIB, cached for offline, with timing nudges.
- **Share as a link**: your title, effects, cuts and curves travel in the link; the other person's app downloads the song and applies them.
- **Make video**: turn your edited song into a 9:16 MP4 for TikTok / Reels, with the cover, a glass title card, synced lyrics and a time bar, over a background that moves with the music (Aggressive, Smooth, Clean, Mystic).
- **Playback**: loop modes, A–B loop, crossfade, sleep timer, play next / queue, even-out volume.
- **More**: MP3 download (original or with effects), backup & restore, liquid-glass UI (dark / light), home-screen widget, notification / lock screen / Samsung Now Bar controls, Android Auto.

## Install
1. Download the latest `Loopverb-x.y.z.apk` from [Releases](../../releases/latest).
2. Open it on your Android phone (Android 8 or newer, 64-bit ARM) and allow installing from that app when asked.
3. Updates: install the newer APK over the old one; your library stays. Settings → Check for updates tells you when there's one.

Not on Google Play: apps that download from YouTube/TikTok aren't allowed there.

## Build it yourself
Requirements: Android Studio (bundled JDK), Android SDK 37.
```
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
```
Release builds are signed with `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) if present, otherwise with your debug key. Never commit keystores.

## How it's built
Kotlin, Jetpack Compose (Material 3), Media3 (ExoPlayer + MediaLibraryService), Room, a pure-Kotlin effects engine, [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp + ffmpeg), [Haze](https://github.com/chrisbanes/haze) for the glass, Coil, LRCLIB for lyrics.

## Licence
GPL-3.0 (see [LICENSE](LICENSE)), because it bundles youtubedl-android (GPL-3.0). Other libraries are Apache-2.0.
