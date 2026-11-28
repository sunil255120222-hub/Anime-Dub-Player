# Anime Dub Player — starter Android project

This is the first native Android milestone: local video selection and playback using AndroidX Media3 ExoPlayer.

## Current functionality
- Opens a video from the phone using Android's system file picker.
- Plays supported local video files through Media3.
- Includes placeholder controls for Live AI Dubbing and Pre-Process Dubbing.
- Shows a basic count of audio track groups.

## Important limitations
- Hindi AI voice generation is **not implemented yet**.
- Original dialogue ducking / music separation is **not implemented yet**.
- File extensions do not guarantee codec support; playback depends on the codecs supported by the device and Media3.
- The first build is a starter, not a finished dubbing player.

## Build APK on a cloud runner
1. Create a GitHub repository and upload the contents of this folder.
2. Open the repository's **Actions** tab.
3. Run **Build Android APK** (or push to `main`).
4. Open the completed workflow run and download the `Anime-Dub-Player-debug` artifact.
5. Extract the ZIP on your Android phone and install the APK. Android may ask permission to install unknown apps.

The GitHub Actions workflow uses JDK 17 and Gradle 8.11.1 to build a debug APK.
