# AutoSpace

Native Android app that creates 30-second vertical story videos from a topic.

## Current features

- Motivational, emotional and educational story generation with Gemini.
- Automatic scene-based image search through free online image providers.
- Hindi narration using Kitten TTS 2 Nano Hindi with Priya, Ananya, Arjun and Vikram voice choices.
- First-use download and local caching of the Hindi ONNX model and voice assets.
- eSpeak-NG native Hindi phonemization (GPL-3.0-or-later).
- Web Audio-generated background music; narration and music are mixed for the 30-second export.
- 5–6 scene storyboard with a total duration of exactly 30 seconds.
- 9:16, 1:1 and 16:9 video output using Media3 Transformer.
- Optional custom logo; narration text is not burned into scene images.
- Saved stories, WorkManager rendering and gallery export.
- Gemini API key stored locally using Android Keystore-backed encryption.

## Build

Requirements: Android Studio, Android SDK 36, JDK 17, Android NDK 27.0.12077973 and CMake 3.22.1.

```bash
./gradlew :app:assembleDebug
```

## First launch and model download

The Hindi Kitten TTS model and voice pack are downloaded on first use and cached in private app storage. Internet access is required for Gemini, image search and the initial model download. Subsequent Kitten synthesis uses the locally cached model.

## Licensing

The eSpeak-NG integration is GPL-3.0-or-later. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and the included license text under `app/src/main/assets/third_party/`. The Kitten Hindi model and voice assets have their own Apache-2.0 terms.
