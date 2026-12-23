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

The current implementation uses Android's turn-based `SpeechRecognizer`. It pauses recognition while Ara speaks, then automatically starts listening again after the reply. This is automatic turn-taking, **not true full-duplex audio**. Reliable simultaneous listening and speaking needs a streaming speech-input/audio-session implementation with echo handling; it must not be described as full-duplex yet.

## Avatar animation requirements

The app loads the included Rocketbox GLB. Facial morph/lip-sync quality depends on the facial morph targets and rig data present in that asset. The renderer also uses procedural expressions and viseme weights where compatible morph targets are available.

## Build

Open the project in Android Studio or run:

```bash
gradle :app:assembleDebug
```

The GitHub Actions workflow downloads the Filament environment KTX assets before building the APK. Add the Cohere API key inside Ara settings; never commit API keys.
