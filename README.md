<div align="center">

<img    src="photolens.png" width="96" height="96" alt="PhotoLens icon" />

# PhotoLens

### AI-Powered Accessible Photo Gallery for Android

**100% On-Device · No Cloud · No Account · Works Offline**

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![API](https://img.shields.io/badge/API-24%2B-brightgreen.svg)](https://android-arsenal.com/api?level=24)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-purple.svg)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.12-blue.svg)](https://developer.android.com/compose)
[![AI Engine](https://img.shields.io/badge/AI-Gemma%204%20%2F%20LiteRT--LM-orange.svg)](https://ai.google.dev/edge/litert)

[Download](#installation) · [Features](#features) · [Architecture](#architecture) · [Contributing](#contributing) · [Sponsor](https://github.com/sponsors/docwiser)

</div>

---

## The Story Behind This App

There is a quiet, particular kind of exclusion that has no name yet.

It is not the loneliness of being alone. It is the loneliness of being surrounded by people you love — people saying *look at this, look at that* — and standing in the middle of all of it with absolute clarity that the world around you is beautiful. Knowing it is beautiful. And not being able to see it.

I am visually impaired. On a family trip to a remote area — somewhere beautiful and far from any signal — I had my phone full of photographs and not a single tool capable of telling me what was in them. Every AI assistant I had prepared failed the same way: they needed the internet, and there was no internet.

I put the phone in my pocket and listened to the birds.

And somewhere in the silence, a question formed: *I am a software engineer. What would it actually take to fix this?*

PhotoLens is the answer to that question. It was built from frustration — clean, focused frustration — by a visually impaired developer who needed it to exist and decided to build it himself.

---

## Features

### 🧠 On-Device AI — No Internet Required

PhotoLens uses **Google Gemma 4** running locally through the **LiteRT-LM** inference framework. Every photo analysis, description, and question-answer session happens entirely on your device. No photo ever leaves your phone — not for AI processing, not for anything.

- **Natural language descriptions** — Gemma 4 describes what it sees in full sentences, not keywords
- **Interactive Ask mode** — ask anything about a photo: *"What colour is my shirt?"*, *"Is there any text in this image?"*, *"Where was this taken?"*
- **Smart categorisation** — photos automatically grouped into Nature, People, Food, Documents, Travel, Architecture, Pets, Sports
- **Thinking Mode** — see the model's chain-of-thought reasoning before the final description, for transparency
- **OCR / text recognition** — extract printed text, signs, labels, documents, and handwriting from any image
- **Multilingual output** — descriptions in 13 languages including Hindi, Spanish, French, German, Chinese, Japanese, Korean, Portuguese, Italian, Russian, Arabic, and Bengali

### ♿ Accessibility First — Not as an Afterthought

Accessibility is the reason this app exists, not a checkbox on a feature list.

- **Full TalkBack optimisation** — every UI element is rigorously labelled; every status change announced; every screen navigable by swipe alone
- **WCAG 2.1 Level AA compliance** — high contrast, generous touch targets, predictable navigation
- **Live progress announcements** — download progress, AI generation status, and session loading all announced automatically via Polite live regions without requiring focus navigation
- **Built-in TTS reader** — every description, OCR result, and chat response can be read aloud with Prev / Play / Next segment controls
- **Multiple reading modes** — Characters, Words, Sentences, Paragraphs, Lines
- **Voice input** — ask questions about photos by speaking, with microphone permission properly gated
- **Independent onboarding** — the entire model download and setup flow is navigable with a screen reader

### 🔒 Privacy by Design

- **Zero data collection** — no analytics, no telemetry, no crash reporters, no advertising SDKs
- **Zero cloud uploads** — photos are processed locally on the device GPU/NPU
- **No account required** — install and use immediately; no email, no sign-in
- **Secure Vault** — hide sensitive photos from the gallery behind biometric or custom password authentication; vault photos are physically moved to private internal storage, not just hidden in a database
- **Vault passwords hashed** — SHA-256 + random salt + 10,000 iterations; the raw password is never stored
- **Share protection** — strip GPS location data and device EXIF metadata before sharing

### 📱 Gallery Features

- Grid and list layouts with adjustable density (2–5 columns)
- Date-grouped photo timeline with sticky headers
- Smart Collections — AI-powered dynamic albums built from photo categories
- Local Albums — MediaStore-backed photo albums
- Multi-select bulk operations: favourite, describe, share, move, delete
- Advanced filters: date range, file type, dimensions, MIME type, hide screenshots/RAW/hidden
- Sort by date taken, date added, filename, or file size
- Pinch-to-zoom and rotation with persistence
- Share with metadata stripping, HEIC→JPEG auto-conversion

---

## Screenshots

> *Screenshots to be added after first public release.*

---

## Architecture

PhotoLens follows MVVM with a Repository pattern, built entirely with modern Android stack.

```
┌─────────────────────────────────────────────────────────────┐
│                        UI Layer                              │
│  Jetpack Compose + Material 3 · Navigation Compose          │
│  HomeScreen · PhotoScreen · AskScreen · SettingsScreen      │
└───────────────────────┬─────────────────────────────────────┘
                        │ StateFlow / collectAsStateWithLifecycle
┌───────────────────────▼─────────────────────────────────────┐
│                   ViewModel Layer                            │
│  HomeViewModel · PhotoViewModel · AskViewModel              │
│  SettingsViewModel · ModelConfigViewModel                   │
└───────────────────────┬─────────────────────────────────────┘
                        │
┌───────────────────────▼─────────────────────────────────────┐
│                  Repository Layer                            │
│  PhotoRepository (single source of truth)                   │
│  • MediaStore queries       • Secure photo management       │
│  • Bounded generation queue • HEIC conversion cache         │
└──────────┬────────────────────────┬────────────────────────-┘
           │                        │
┌──────────▼──────────┐  ┌──────────▼──────────────────────┐
│   Local Database    │  │       AI Engine                 │
│   Room (v9)         │  │   LiteRtLmManager               │
│   PhotoDescEntity   │  │   • Single-session constraint   │
│   DataStore Prefs   │  │   • DESCRIPTION / CHAT modes    │
└─────────────────────┘  │   • GemmaAdapter (tool calls)   │
                         └──────────┬──────────────────────┘
                                    │
                         ┌──────────▼──────────────────────┐
                         │  Google Gemma 4 via LiteRT-LM   │
                         │  • E2B (2.41 GB) or E4B (4.56 GB)│
                         │  • GPU / CPU / NPU backend       │
                         │  • 100% on-device inference      │
                         └─────────────────────────────────┘
```

### Key architectural decisions

**Single-session AI constraint.** Gemma 4 / LiteRT-LM only allows one `Conversation` alive at a time on a given `Engine`. `LiteRtLmManager` enforces this with a single `activeSession` slot, a `SessionMode` enum (`DESCRIPTION` / `CHAT`), and an explicit hand-off protocol: when the user opens AskScreen, the description session is closed and a chat session is opened; when AskScreen closes, the chat session is closed and the description session re-opens. This prevents the native error that would otherwise fire on a second `createConversation` call.

**Bounded generation queue.** Auto-generate description requests are serialised through a `Channel` consumer rather than launching one coroutine per visible photo. When scrolling fast through a large gallery with auto-generate on, only one inference runs at a time.

**Non-blocking TTS.** `TtsManager.speak()` reads settings on `Dispatchers.IO`, then posts the single non-blocking `tts.speak()` call to Main via `withContext(Dispatchers.Main)`. The UI thread is never held waiting for TTS to start.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin 2.2 |
| UI | Jetpack Compose + Material 3 |
| Navigation | Navigation Compose |
| State | ViewModel + StateFlow |
| Dependency Injection | Hilt 2.57 |
| Local Database | Room 2.6 |
| Preferences | DataStore 1.1 |
| Photo Access | MediaStore (API 24+ compatible) |
| AI Inference | Google AI Edge LiteRT-LM 0.11 |
| AI Model | Google Gemma 4 E2B / E4B (multimodal) |
| Image Loading | Coil 2.7 |
| Model Download | OkHttp 4.12 + ForegroundService |
| Accessibility | AndroidX Biometric + TalkBack semantics |
| Permissions | Accompanist Permissions 0.36 |
| Open-source notices | Google OSS Licenses Plugin |

---

## Models

PhotoLens supports two Gemma 4 model variants, both available from the [LiteRT Community on Hugging Face](https://huggingface.co/litert-community).

| Model | Size | RAM (min) | RAM (rec) | Best for |
|---|---|---|---|---|
| **Gemma 4 E2B** *(default)* | 2.41 GB | 2 GB | 4 GB | Most devices, real-time interaction |
| **Gemma 4 E4B** | 4.56 GB | 6 GB | 8 GB | Advanced reasoning, higher accuracy |

Both models are natively multimodal — they understand images and text as a unified input, not as separate pipelines stitched together. Both support tool calling (structured JSON output for categories and metadata) and Thinking Mode (chain-of-thought reasoning).

The model is downloaded once to internal storage on first launch. After that, all AI features work fully offline — on a plane, in the mountains, in any remote area with no signal.

---

## Installation

### Prerequisites

- Android Studio Ladybug or newer
- Android SDK 35
- A physical Android device with at least **4 GB RAM** (8 GB recommended for E4B)
- ~3 GB free storage (for the E2B model)
- Internet connection for the one-time model download only

### Build from source

```bash
# Clone the repository
git clone https://github.com/docwiser/photolens.git
cd photolens

# Open in Android Studio and sync Gradle
# Then build and run on your device
```

> The release signing keystore (`photolens.jks`) is not included in the repository. To build a release APK, generate your own keystore and update `app/build.gradle.kts` accordingly.

### First launch

1. Grant the **Photos** permission when prompted
2. Navigate to **More → Models Manager**
3. Tap **Download** on your preferred model (E2B recommended for first-time users)
4. Wait for the download to complete (~2.41 GB for E2B)
5. Return to the gallery — descriptions and Ask mode are now fully functional

---

## Accessibility Guide

PhotoLens is designed to be fully usable with TalkBack enabled from the very first screen.

### Navigating with TalkBack

- **Gallery grid** — swipe right/left to move between photos; double-tap to open; long-press (or swipe up then right) to open the actions sheet
- **Generate description** — open any photo, navigate to the "Describe" button and double-tap
- **Ask a question** — tap the AI chat button in the bottom-right corner of any photo, or use the Ask option in the actions sheet
- **Reader controls** — after a description is generated, three buttons appear: Previous segment, Play/Pause, and Next segment; each is labelled with the current reading mode (Line, Sentence, Word, etc.)
- **Collections** — swipe through Smart Collections and Local Albums; each card announces its name and photo count

### TalkBack-specific design choices

- When a description finishes generating, focus moves automatically to the description output — you do not need to navigate to it
- Download progress in the Models Manager is announced automatically at each percentage update via a live region
- AI session preparation ("Preparing AI Environment") is announced via a live region so you know when chat is ready
- Every settings toggle announces its current on/off state
- Every screen has a "Back" button labelled "Back" for unambiguous navigation

### Reporting accessibility issues

Accessibility bugs are treated as critical — they go to the top of the priority list, not a backlog. If anything is not announced correctly, behaves unexpectedly, or is unreachable via swipe navigation, please [open an issue](https://github.com/docwiser/photolens/issues) or contact directly (see below).

---

## Privacy

PhotoLens is architecturally incapable of sending your photos anywhere.

- **No API calls during photo analysis** — the AI model runs on your device hardware
- **No analytics or crash reporting** — no Firebase, no Mixpanel, no Sentry, no advertising SDK of any kind
- **No account** — there is no server to store anything on
- **Vault photos are physically isolated** — moved to private internal storage (`filesDir/secure_photos`), inaccessible to other apps without root
- **Vault passwords are hashed** — SHA-256 + 16-byte random salt + 10,000 iterations; constant-time comparison prevents timing attacks; the raw password is never written to disk
- **Share privacy controls** — GPS location and EXIF device metadata can be stripped before any photo leaves the device

The full Privacy Policy is available in-app under Settings → Privacy Policy and in [`app/src/main/res/raw/privacy.md`](app/src/main/res/raw/privacy.md).

---

## Project Structure

```
app/src/main/java/com/photolens/
├── MainActivity.kt                  # Entry point, permission gate, intent handling
├── PhotoLensApp.kt                  # Hilt application class
├── data/
│   ├── local/
│   │   ├── LiteRtLmManager.kt       # Single-session AI engine manager
│   │   ├── ModelDownloadService.kt  # Foreground download service with resume
│   │   ├── PhotoLensDatabase.kt     # Room database (v9)
│   │   ├── SettingsDataStore.kt     # DataStore preferences
│   │   └── adapters/
│   │       ├── ModelAdapter.kt      # Interface for model-specific behaviour
│   │       └── GemmaAdapter.kt      # Gemma 4 tool-call + JSON response parsing
│   ├── model/
│   │   └── Models.kt                # All data classes and enums
│   └── repository/
│       └── PhotoRepository.kt       # Single source of truth; generation queue
├── di/
│   └── AppModule.kt                 # Hilt module (Room, OkHttp)
├── ui/
│   ├── NavGraph.kt                  # Navigation graph
│   ├── Screen.kt                    # Sealed route definitions
│   ├── components/
│   │   ├── MarkdownContent.kt       # Full Markdown renderer (no external dep)
│   │   ├── PhotoList.kt             # Grid/list photo component
│   │   ├── ReaderComponent.kt       # TTS reader with segment controls
│   │   └── ReasoningBlock.kt        # Expandable thinking-mode block
│   ├── screens/
│   │   ├── ask/                     # AI chat screen
│   │   ├── home/                    # Main gallery + collections
│   │   ├── list/                    # Collection/album detail
│   │   ├── markdown/                # Generic Markdown screen
│   │   ├── modelconfig/             # Model download + selection
│   │   ├── photo/                   # Full-screen photo detail
│   │   └── settings/                # Full settings screen
│   └── theme/                       # Material 3 colour schemes, typography
├── util/
│   ├── PasswordHasher.kt            # SHA-256 + salt vault password hashing
│   ├── SecurityUtils.kt             # Biometric authentication helper
│   ├── SoundManager.kt              # Non-blocking sound and haptic feedback
│   ├── TtsManager.kt                # Non-blocking TTS (all work off Main thread)
│   ├── Utils.kt                     # Formatting, sharing, MediaStore helpers
│   └── VoiceToTextParser.kt         # SpeechRecognizer wrapper with lifecycle
└── res/
    └── raw/
        ├── about.md                 # About page (Markdown)
        ├── help_support.md          # Help & Support (Markdown)
        ├── privacy.md               # Privacy Policy (Markdown)
        └── terms.md                 # Terms and Conditions (Markdown)
```

---

## Contributing

Contributions are welcome — especially those that improve accessibility, description quality, or support for low-end devices.

### Where to start

- **Accessibility issues** are the highest priority. If TalkBack doesn't announce something correctly, that's a critical bug.
- **Model adapter** — adding support for a new `.litertlm` model requires implementing `ModelAdapter` and registering the adapter in `LiteRtLmManager.getAdapter()`, then adding the model entry to `assets/models.json`.
- **Language support** — new response languages can be added to `assets/languages.json`.
- **Description quality** — improvements to the system instruction in `GemmaAdapter.getSystemInstruction()` or the analysis prompt in `LiteRtLmManager.analyzePhoto()` are always welcome.

### Pull request process

1. Fork the repository and create a branch from `main`
2. Follow the existing code style — Kotlin idioms, Jetpack Compose best practices, WCAG 2.1 semantics on every new UI element
3. Test with TalkBack enabled before submitting any UI change
4. Update `changelog.md` with a brief description of your change
5. Open a pull request with a clear description of the problem and the solution

### Reporting bugs

Please use [GitHub Issues](https://github.com/docwiser/photolens/issues). For accessibility bugs, add the `accessibility` label. Include your device model, Android version, and TalkBack version where relevant.

---

## Sponsor

PhotoLens is built and maintained by one person, built from personal need, and given freely to anyone who can use it.

If this app has helped you, or someone you care about, experience their visual memories more independently — please consider supporting its continued development.

**[❤️ Sponsor on GitHub](https://github.com/sponsors/docwiser)**

Sponsorship directly funds:
- Time spent maintaining and improving the app
- Testing on a wider range of devices
- Accessibility audits with real TalkBack users
- Future features like video description and batch processing

Every amount helps. Thank you.

---

## Contact

PhotoLens is developed independently by **Susant Swain**, Bhubaneswar, Odisha, India.

| Channel | Details |
|---|---|
| Email | [info@susantswain.com](mailto:info@susantswain.com) |
| WhatsApp | [+91 98615 74469](https://wa.me/919861574469) |
| Telegram | [@susantswain](https://telegram.me/susantswain) |
| GitHub | [@docwiser](https://github.com/docwiser) |
| Sponsor | [github.com/sponsors/docwiser](https://github.com/sponsors/docwiser) |

For faster responses, WhatsApp or Telegram is recommended over email.

---

## Acknowledgements

- **[Google AI Edge](https://ai.google.dev/edge/litert)** — for the LiteRT-LM inference framework and the open Gemma 4 model weights that make fully private on-device vision AI possible
- **[LiteRT Community on Hugging Face](https://huggingface.co/litert-community)** — for the pre-converted `.litertlm` model files
- **[Android Accessibility Team](https://developer.android.com/guide/topics/ui/accessibility)** — for TalkBack and the accessibility APIs that this app depends on
- Every person who wrote in with a bug report, a suggestion, or simply to say the app helped — you are the reason this exists

---

## Legal

**Copyright © 2026 Susant Swain.** All rights reserved.

PhotoLens is released under the [MIT License](LICENSE).

*Gemma 4, LiteRT-LM, and all associated model weights are the property of Google LLC and its licensors, used in accordance with the [Gemma Terms of Use](https://ai.google.dev/gemma/terms). PhotoLens is not affiliated with, endorsed by, or sponsored by Google LLC.*

---

<div align="center">

Built with love, for everyone who deserves to experience their photos.

**[⬆ Back to top](#photolens)**

</div>
