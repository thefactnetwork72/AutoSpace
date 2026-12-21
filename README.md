# My Space

A native Android app that turns a short idea into a narrated 30-second story video.

## Features

- Motivational, Emotional, and Educational story types.
- Gemini text generation and strict storyboard JSON generation.
- Gemini scene image generation with 9:16, 1:1, and 16:9 aspect ratios.
- Android system Text-to-Speech narration using the device-installed Hindi (India) voice; no speech API key or bundled model.
- Media3 Transformer MP4 export (H.264 video + AAC audio, 30 fps).
- Ken Burns-style gradual zoom on still-image scenes.
- Room database for saved stories and videos.
- DataStore preferences; Gemini API key encrypted with Android Keystore AES-GCM.
- Generate, Result, and Saved tabs; settings, about, sharing, and exit confirmation.
- WorkManager foreground rendering and automatic MediaStore gallery export.

## Build

Requirements: Android Studio with Android SDK 36 and JDK 17.

1. Clone this repository and open the project root in Android Studio.
2. Allow Gradle sync to download Gradle 8.13 and Android dependencies.
3. Run the app on an Android 8.0+ device or emulator.

Command-line debug build:

```bash
./gradlew :app:assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Gemini API key

1. Create a key in [Google AI Studio](https://aistudio.google.com/app/apikey).
2. Open My Space → three-dot menu → Settings.
3. Paste the key, tap **Validate key**, then **Save key**.
4. Return to Generate and create a story.

The key is stored locally using Android Keystore-backed AES-GCM encryption and is not committed to this repository. Client-side keys can still be extracted from a compromised or reverse-engineered app/device; use a backend proxy and per-user quotas for a public commercial release.

## Video behavior

The storyboard validator requires 5–6 scenes whose durations sum to exactly 30 seconds. The renderer uses each scene image as a timed clip, applies a slow zoom, generates Hindi narration using the Android device TTS engine, and exports an MP4. The generated video is copied into the device's Movies/My Space gallery folder.

## Notes

- Image generation is a separate Gemini API request for each scene; API availability, billing, and quota depend on the Google AI account and selected model.
- Azure Speech requires a Speech resource key and region. The key is encrypted locally with Android Keystore. The Azure F0 tier currently lists 500,000 text characters per month, subject to Microsoft's terms and regional availability.
- The app requires internet access for Gemini generation.
