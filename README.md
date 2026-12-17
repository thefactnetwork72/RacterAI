# RacterAI — Ara
Native Android Kotlin + Jetpack Compose companion.

## Foundation implemented
- Google Filament Android renderer integration (1.70.0).
- Launch screen with a full-screen avatar/video-mode surface.
- Profile editing by double-tapping the top-left profile area.
- Cohere API key, custom personality, Hindi/Hinglish/English settings, and new chat.
- Android SpeechRecognizer microphone input and TextToSpeech output.
- Mic, Speaker, and End Call controls.

## Avatar asset still required
Place the licensed, rigged Ara humanoid GLB at `app/src/main/assets/character.glb`.
The current repository has no avatar model file. Lip-sync and facial-expression animation need a rigged model with mouth/face morph targets (or equivalent blend shapes), and are not active until that model is integrated.

## Build
Run `gradle :app:assembleDebug` or open the project in Android Studio.
Add the Cohere key inside Ara settings. Never commit API keys.
