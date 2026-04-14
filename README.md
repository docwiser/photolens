# PhotoLens – AI Gallery Setup Guide

## What's in this ZIP

All files here map directly into your Android Studio project. Extract and paste each file into the matching path inside your project root.

---

## File Placement Guide

```
YOUR_PROJECT_ROOT/
├── build.gradle.kts                          ← replace existing
├── gradle/
│   └── libs.versions.toml                    ← replace existing
└── app/
    ├── build.gradle.kts                      ← replace existing
    └── src/main/
        ├── AndroidManifest.xml               ← replace existing
        ├── java/com/photolens/
        │   ├── MainActivity.kt
        │   ├── PhotoLensApp.kt
        │   ├── data/
        │   │   ├── local/
        │   │   │   ├── PhotoLensDatabase.kt
        │   │   │   ├── SettingsDataStore.kt
        │   │   │   ├── LiteRtLmManager.kt
        │   │   │   └── ModelDownloadService.kt
        │   │   ├── model/
        │   │   │   └── Models.kt
        │   │   └── repository/
        │   │       └── PhotoRepository.kt
        │   ├── di/
        │   │   └── AppModule.kt
        │   ├── ui/
        │   │   ├── Screen.kt
        │   │   ├── NavGraph.kt
        │   │   ├── theme/
        │   │   │   └── Theme.kt
        │   │   └── screens/
        │   │       ├── home/
        │   │       │   ├── HomeViewModel.kt
        │   │       │   └── HomeScreen.kt
        │   │       ├── photo/
        │   │       │   ├── PhotoViewModel.kt
        │   │       │   └── PhotoScreen.kt
        │   │       ├── settings/
        │   │       │   ├── SettingsViewModel.kt
        │   │       │   └── SettingsScreen.kt
        │   │       ├── modelconfig/
        │   │       │   ├── ModelConfigViewModel.kt
        │   │       │   └── ModelConfigScreen.kt
        │   │       └── about/
        │   │           └── AboutScreen.kt
        │   └── util/
        │       └── Utils.kt
        └── res/
            ├── values/
            │   ├── strings.xml
            │   └── themes.xml
            └── xml/
                └── file_paths.xml
```

---

## Required Steps After Pasting Files

### 1. Sync Gradle
Click **Sync Now** in Android Studio after pasting all files.

### 2. Package name
If your app's package is NOT `com.photolens`, do a global Find & Replace:
- Find: `com.photolens`
- Replace: `com.yourpackage`

Also update `namespace` and `applicationId` in `app/build.gradle.kts`.

### 3. Keep existing Theme files if you have them
If Android Studio already generated `ui/theme/Color.kt` and `ui/theme/Type.kt`, keep them — only `Theme.kt` is replaced.

### 4. LiteRT-LM dependency
The `litertlm-android:0.1.0` version in `app/build.gradle.kts` is the initial release. Check [Google Maven](https://maven.google.com/web/index.html#com.google.ai.edge.litertlm:litertlm-android) for the latest version and update if needed.

### 5. Model Download
- Run the app, go to **More → AI Model Configuration**
- Tap **Download Model** (2.58 GB download)
- The model downloads to internal storage (`filesDir`)
- Once downloaded, AI descriptions work fully offline

---

## Architecture Overview

| Layer | Technology |
|---|---|
| UI | Jetpack Compose + Material 3 |
| Navigation | Navigation Compose |
| State | ViewModel + StateFlow |
| DI | Hilt |
| DB | Room (descriptions cache) |
| Preferences | DataStore |
| Photos | MediaStore (API 24+ compat) |
| AI Inference | Google AI Edge LiteRT-LM |
| Model | Gemma 4 E2B IT (multimodal) |
| Image loading | Coil |
| Download | OkHttp + ForegroundService |

---

## Accessibility Features

- Full TalkBack / screen reader support with `contentDescription` on every interactive element
- Back buttons labelled "Back" for screen reader users
- Photo content descriptions auto-generated: format is _"Photo. [AI description] [date], [location]"_ when generated, or _"Photo taken on [date]. Description not generated"_ otherwise
- Custom accessibility actions on grid/list items (Open photo, Show actions)
- Long-press bottom sheet with accessible action list
- All settings controls are labelled with current state (e.g. "Auto-generate descriptions: On")
- Download progress announced via `contentDescription` with percentage, speed, and ETA

---

## Known Integration Notes

- **LiteRT-LM Engine initialisation** takes 5–10 seconds on first load. It runs on a background coroutine.
- **GPU backend** requires `libOpenCL.so` to be available on the device. Falls back gracefully if not.
- **Image URI access** for LiteRT-LM uses `/proc/self/fd/` to pass content URIs as file paths to the native engine.
- **Minimum SDK**: 24 (Android 7.0). MediaStore queries use API-level guards throughout.
