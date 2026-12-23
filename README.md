# RacterAI — Ara

Native Android Kotlin + Jetpack Compose companion with a Google Filament 3D avatar.

## Included

- Rocketbox Female Adult 08 GLB avatar at `app/src/main/assets/character.glb`.
- Google Filament renderer with a warm, homely lobby backdrop and automatic camera framing.
- Profile photo/name editing and persistent chat history.
- Cohere-powered chat with configurable API key, personality, and Hindi/Hinglish/English response language.
- Android SpeechRecognizer microphone input and Android TextToSpeech output.
- Video/voice conversation controls, speech-state indicators, procedural facial morph handling, and conversation-driven activity selection.
- Optional Pollinations image generation with a custom image instruction.
- Light/dark appearance settings.

## Voice-mode limitation

The current implementation keeps Android's turn-based `SpeechRecognizer` active while TextToSpeech speaks and uses partial-result filtering to stop Ara when a likely user interruption is detected (barge-in). Recognition sessions are reopened automatically after each result or recoverable timeout. This is **interruptible concurrent listening**, not studio-grade full-duplex: Android's platform recognizer does not expose a guaranteed acoustic-echo-cancellation path for this app, so speaker echo and device-specific recognition behavior still need real-device testing. A production-grade full-duplex upgrade should use a streaming audio stack with echo cancellation.

## Avatar animation requirements

The app loads the included Rocketbox GLB. Facial morph/lip-sync quality depends on the facial morph targets and rig data present in that asset. The renderer also uses procedural expressions and viseme weights where compatible morph targets are available.

## Build

Open the project in Android Studio or run:

```bash
gradle :app:assembleDebug
```

The GitHub Actions workflow downloads the Filament environment KTX assets before building the APK. Add the Cohere API key inside Ara settings; never commit API keys.
