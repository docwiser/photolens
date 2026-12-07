# PhotoLens — Project Audit (2026-12-07)

> **Status (2026-12-07):** All findings fixed except the following.
> - **S1** left as is on purpose: the keystore and signing passwords stay in the repo, at the owner's request.
> - **B6** (string resources / localisation) is not done; UI strings are still hard-coded.
> - The committed `.idea/` and `.claude/settings.local.json` files have not been removed.
>
> The TTS reader, Thinking Mode and all accessibility-tool features were removed afterwards. `about.md`, `privacy.md` and `terms.md` still describe the app as an accessibility tool and need the owner's review.
> Verified: debug and release builds succeed, and 16 unit tests pass. Not yet run on a device.


Scope: everything in the repo at `c061d2c`, which means all Kotlin sources, the manifest, resources, the Gradle/build config, the docs and the repo hygiene.
Method: I read the code by hand. I did **not** build the project, run it, or run lint/tests.
Severity: 🔴 Critical · 🟠 High · 🟡 Medium · ⚪ Low

---

## 1. Security & privacy

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| S1 | 🔴 | **The release keystore and its passwords are committed to git.** `photolens.jks` has been there since the initial commit, and the store/key password `"photolens"` is hard-coded. Anyone with repo access (the GitHub remote `docwiser/photolens`, if it's public) can sign APKs as you. Rotate the key (Play App Signing upload-key reset), purge it from history, and load the credentials from `local.properties`/env. | `app/photolens.jks`, `app/build.gradle.kts:24-31` |
| S2 | 🔴 | **The vault is not encrypted.** "Secure" photos are plain copies in `filesDir/secure_photos`. They are readable on rooted devices, through `adb backup`/device transfer, and by anyone holding the FileProvider. The docs suggest real protection. | `PhotoRepository.kt:530-591` |
| S3 | 🔴 | **The backup exclusion rules are never applied.** The manifest has `allowBackup="true"` but no `android:dataExtractionRules` / `android:fullBackupContent`. So `data_extraction_rules.xml` is dead and the DB plus `secure_photos` get backed up to the cloud. | `AndroidManifest.xml:44`, `res/xml/data_extraction_rules.xml` |
| S4 | 🟠 | **The vault can be bypassed in several places.** Authentication is only required when you tap a secure album in the Collections tab. Secure photos still show in the Favorites tab, in search results, in smart categories that aren't flagged secure, in `ListScreen`, in "Similar photos", and when you open them by photo ID. Turning `enableSecureCollections` off shows them in the gallery. | `HomeViewModel.kt:103-116`, `ListScreen.kt:42`, `PhotoViewModel.kt:98-107` |
| S5 | 🟠 | **"Custom password" vault mode does nothing.** `verifyCustomPassword()` is never called. Unlocking always uses biometrics/device PIN, whatever `encryptionMode` is set to. | `SettingsViewModel.kt:135`, `HomeScreen.kt:255-266` |
| S6 | 🟠 | **`BIOMETRIC_STRONG or DEVICE_CREDENTIAL` throws `IllegalArgumentException` on API 28–29** (an androidx.biometric limitation), so unlocking the vault crashes on Android 9/10. `minSdk` is 24. | `SecurityUtils.kt:37` |
| S7 | 🟠 | **AI models live in public `Downloads/PhotoLens/models`.** Any app with storage access can swap out the model file, and nothing checks its integrity (no SHA-256). The path also flips to `filesDir` when the public dir isn't writable, so a downloaded model can "disappear" after a permission change. The README says "internal storage". | `ModelDownloadService.kt:51-66` |
| S8 | 🟡 | **The FileProvider exposes the whole `filesDir` and `cacheDir`** (`path="."`), including `secure_photos` and the temp copies of vault images. Narrow it to dedicated subfolders. | `res/xml/file_paths.xml` |
| S9 | 🟡 | **Decrypted/downscaled copies of vault photos pile up in `cacheDir`** (`converted_<id>.jpg`, `shared_*.jpg`, `local_*.jpg`, `temp_photo_*.jpg`). Nothing ever deletes them. | `PhotoRepository.kt:455`, `Utils.kt:123,198`, `HomeScreen.kt:273` |
| S10 | 🟡 | **Path traversal from shared content.** `uri.lastPathSegment` from a third-party URI goes straight into file names (`secure_photos/<id>_<name>`, `cache/local_…_<seg>`). A crafted provider can return `../..` segments. | `PhotoRepository.kt:504,536`, `Utils.kt:123,198` |
| S11 | 🟡 | **PBKDF2 uses only 10,000 iterations** (OWASP 2023+ recommends ≥600k for HMAC-SHA256). The docs also call it "SHA-256". | `PasswordHasher.kt:24` |
| S12 | ⚪ | **The exported `MainActivity` acts on any `ACTION_VIEW`/`SEND`,** including `file://` URIs that point into app-private storage, and on the `navigate_to_*` extras. | `MainActivity.kt:112-159` |

## 2. Data loss / correctness (core logic)

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| D1 | 🔴 | **Generating a description wipes the row.** `generateDescription()` (and `cancelGeneration()` / the queue error path) `upsert`s a fresh `PhotoDescriptionEntity` with REPLACE. That resets `isFavorite`, `isSecure`, `securePath`, `originalUri`, `ocrText`, rotation and metadata. For a **vault photo**, this drops it out of the vault index and leaves an orphaned file. Later writes read `currentEntity` *after* it has already been wiped. | `PhotoRepository.kt:267, 65, 79, 622` |
| D2 | 🔴 | **Resuming a model download corrupts the file.** `destFile.outputStream()` truncates the file, then `position(resumeBytes)` writes after a hole of zeros. Any interrupted download that resumes produces a corrupt model. Use `FileOutputStream(file, true)`. There's also no check that the final size matches `Content-Length`. | `ModelDownloadService.kt:135-139` |
| D3 | 🔴 | **`fallbackToDestructiveMigration()` with no exported schema.** Every DB version bump (GEMINI.md tells contributors to bump it) erases all descriptions, favorites **and the vault index**. The vault files stay but become invisible. | `AppModule.kt:24`, `PhotoLensDatabase.kt:67` |
| D4 | 🟠 | **Securing a photo can delete the original without making a copy.** If `openInputStream()` returns null, nothing is copied, but the original is still deleted (`File.delete()` + `contentResolver.delete`). The copy is never verified either. | `PhotoRepository.kt:539-556` |
| D5 | 🟠 | **Favorite, rotate, OCR-save and categories silently do nothing for photos with no DB row** (anything never described), because they're plain `UPDATE … WHERE photoId`. | `PhotoLensDatabase.kt:45-58`, `PhotoRepository.kt:511-512,593,627` |
| D6 | 🟠 | **Bulk delete is broken.** The selection-bar Delete opens the confirm dialog, but the confirm only deletes `actionPhoto`, which is null in selection mode. `bulkDelete()` is never called. | `HomeScreen.kt:108, 310`, `HomeViewModel.kt:215` |
| D7 | 🟠 | **"Regenerate description" does nothing**, because `generateDescription()` returns early when the state is GENERATED. Meanwhile the observer plays the success sound straight away. | `PhotoViewModel.kt:130`, `PhotoRepository.kt:265` |
| D8 | 🟠 | **Background descriptions fail while chat is open.** The requeue check looks for `"chat session is active"`, but the thrown message is `"…while chat is active"`. The exception is also already caught inside `generateDescriptionInternal`. Result: every queued photo is marked ERROR while the Ask screen is open. | `PhotoRepository.kt:62`, `LiteRtLmManager.kt:386` |
| D9 | 🟠 | **Race in chat start/end.** `onCleared` → `endChatSessionAsync()` runs later on another scope. If the user reopens Ask quickly, the late `endChatSession` replaces the new CHAT session with a DESCRIPTION one, and the next question throws "not in CHAT mode". | `AskViewModel.kt:233`, `LiteRtLmManager.kt:258-273` |
| D10 | 🟠 | **Opening Ask with no model downloaded crashes the app.** `prepareChatSession` → `initialize` throws, and nothing catches it inside `viewModelScope.launch`. | `AskViewModel.kt:64-70` |
| D11 | 🟠 | **Error replies in chat are wiped.** After `.catch` writes "Error: …", the code below it replaces the last message with an empty `fullResponse` and plays the reply sound. The same happens in `regenerateMessage`. | `AskViewModel.kt:122-148, 195-221` |
| D12 | 🟠 | **Deleting vault photos fails.** `contentResolver.delete(file://…)` throws. Deleting gallery photos on API 30+ also has no `createDeleteRequest` / `RecoverableSecurityException` flow, so it only works because of MANAGE_EXTERNAL_STORAGE. | `PhotoRepository.kt:595-604` |
| D13 | 🟠 | **Sharing a `file://` URI crashes with `FileUriExposedException`.** This affects vault photos and every photo opened via VIEW/SEND (`localizeUri` returns `file://`). | `Utils.kt:136-155`, `MainActivity.kt:122` |
| D14 | 🟡 | **"Rename collection" moves every photo whose *bucket name* matches into `Pictures/<new>`,** including e.g. `DCIM/Camera`. "Add to album" *moves* files rather than adding them. Album names go into `RELATIVE_PATH` unsanitized. On API < 29 these calls silently do nothing. | `PhotoRepository.kt:639-690` |
| D15 | 🟡 | **Un-securing a photo gives it a new MediaStore ID,** so its description is lost and the old row is orphaned. It also uses no `IS_PENDING`. | `PhotoRepository.kt:569-590` |
| D16 | 🟡 | **Transient photo IDs come from `uri.hashCode()`.** They can collide with MediaStore IDs, and the 10-entry LRU evicts photos while they're still being viewed. | `PhotoRepository.kt:35-37, 503` |
| D17 | 🟡 | **Shared multi-photo (`SEND_MULTIPLE`) is dropped.** It navigates to a "Shared Photos" list that filters by bucket name, so it's always empty. | `NavGraph.kt:44-46`, `ListScreen.kt:42` |
| D18 | 🟡 | **URIs are decoded twice.** `Screen.createRoute` encodes once, Navigation decodes once, and the VMs `URLDecoder.decode` again, which corrupts URIs containing `%` or `+`. `HomeScreen` builds `photo/-1?uri=$it` with **no** encoding at all. | `Screen.kt`, `PhotoViewModel.kt:60`, `AskViewModel.kt:60`, `HomeScreen.kt:88,92` |
| D19 | 🟡 | **App Links filter** (`photolens.susantswain.com`) sends web URLs into the image viewer as if they were photos. | `AndroidManifest.xml:83-90`, `MainActivity.kt:119` |
| D20 | 🟡 | **Settings are written as a whole-object read-modify-write** from `settings.value` (a `WhileSubscribed` StateFlow with an `AppSettings()` initial value). Concurrent toggles lose updates, and writes made before the first collection save **defaults** over the user's prefs. Use per-key `edit {}`. | `SettingsViewModel.kt:56-58`, `ModelConfigViewModel.kt`, `HomeViewModel.kt` |
| D21 | 🟡 | **A renamed or removed enum value crashes the app on launch.** `Enum.valueOf(storedString)` sits after `.catch`, so the exception isn't caught. | `SettingsDataStore.kt:125-189` |
| D22 | 🟡 | **Download cancel shows up as an error.** OkHttp's cancel throws `IOException`, not `CancellationException`. The response is never closed when the request fails. | `ModelDownloadService.kt:129,185-188` |
| D23 | ⚪ | `PhotoViewModel.loadPhoto` reads `settings.value` before it has been collected, so auto-generate on open never fires. | `PhotoViewModel.kt:73` |

## 3. LLM / ML pipeline

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| M1 | 🟠 | **"Multi-photo chat" only ever sends the first photo.** It prepends "[N photos]" to the prompt, which misleads the model. | `AskViewModel.kt:115-117` |
| M2 | 🟠 | **Every chat turn re-attaches the image** to the same conversation, so the context fills up after a few turns. Nothing handles overflow, and `chatMessageCount` is never used. | `LiteRtLmManager.kt:358-365` |
| M3 | 🟡 | **The vision backend is forced to GPU** even when the user picks CPU. Devices without OpenCL then fail. Changing the backend or sampler settings doesn't re-initialise the engine. | `LiteRtLmManager.kt:117-119` |
| M4 | 🟡 | **The engine leaks if `openDescriptionSession` throws during `initialize()`.** Deleting the active model doesn't shut down the engine. Model-switch failures are swallowed with `printStackTrace`. | `LiteRtLmManager.kt:123-142`, `ModelConfigViewModel.kt:150-158` |
| M5 | 🟡 | **The engine (2.4–4.5 GB) is loaded on every app launch,** even if the user never uses AI. There's no `onTrimMemory` handling. | `MainActivity.kt:69-82` |
| M6 | 🟡 | **The AI copy ignores EXIF orientation,** so the model sees sideways photos. *Every* image is re-encoded, not just HEIF (`isHeif` is unused). The cache map isn't thread-safe. | `PhotoRepository.kt:441-498` |
| M7 | ⚪ | *Unverified:* with `automaticToolCalling = true`, `response.toolCalls` may come back empty after the tool runs, so categories would always fall back to "Other". Needs a device test. | `GemmaAdapter.kt:37`, `LiteRtLmManager.kt:311-312` |
| M8 | ⚪ | **The 1 MB size check counts as "downloaded"**; there's no checksum. Docs say models are downloaded "to internal storage". | `ModelDownloadService.kt:74-75` |

## 4. Performance

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| P1 | 🔴 | **`getPhoto(id)` re-queries the *entire* MediaStore and sorts it** on every call. It runs per queued photo, per visible item while scrolling (`setVisiblePhotos` → `generateDescription` → `getPhoto`), per vault toggle, and so on. | `PhotoRepository.kt:500` |
| P2 | 🔴 | **Streaming writes the DB once per token.** Each write re-emits `getAllDescriptions()`, which re-runs `queryMediaStore()` over the whole library in `getPhotos()`. Every open `observePhoto` collector repeats that work. | `PhotoRepository.kt:295-317, 95-105, 509` |
| P3 | 🟡 | **No MediaStore `ContentObserver`.** New or deleted photos only show up after an unrelated DB or settings change. | `PhotoRepository.kt` |
| P4 | 🟡 | **Bitmap decode/encode runs on the main thread** in `sharePhoto(s)`/`prepareSecurePhoto` (called from Compose clicks and from `viewModelScope` on Main). | `Utils.kt:136-263`, `HomeViewModel.kt:291` |
| P5 | 🟡 | **The accessibility service walks the whole window tree** on every focus/click event. | `PhotoLensAccessibilityService.kt:19-22` |
| P6 | ⚪ | `loadModels()` re-reads and re-parses the JSON asset on every call (dozens of call sites). `largeHeap="true"` hides memory problems. | `Utils.kt:273`, `AndroidManifest.xml:52` |

## 5. Platform, policy & manifest

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| A1 | 🔴 | **The app is unusable without `MANAGE_EXTERNAL_STORAGE`** (the permission gate blocks everything on API 30+). Google Play will almost certainly reject a gallery app for this permission. Android 14's partial "Selected photos" access (`READ_MEDIA_VISUAL_USER_SELECTED`) also blocks the app. | `MainActivity.kt:195-238`, manifest `:11` |
| A2 | 🔴 | **The accessibility service can't work.** Nodes delivered to a service are sealed, so `node.addAction()` / `hintText =` throw `IllegalStateException`, and a service can't add actions to other apps' views anyway. `event.action` on `TYPE_VIEW_CLICKED` is never your custom action ID. Play also requires an accessibility-API declaration (`isAccessibilityTool`) for `canTakeScreenshot` + window retrieval. | `PhotoLensAccessibilityService.kt:19-71`, `accessibility_service_config.xml` |
| A3 | 🟡 | **`dataSync` foreground service on targetSdk 35** has a 6-hour limit and no `onTimeout()`, so slow 4.5 GB downloads get killed. | `ModelDownloadService.kt` |
| A4 | 🟡 | **Unused or over-broad permissions:** `READ_MEDIA_VIDEO` is requested as mandatory; `ACCESS_MEDIA_LOCATION` is requested but location is never read (`Photo.latitude` is never set); `requestLegacyExternalStorage`. | manifest, `MainActivity.kt:177-187` |
| A5 | ⚪ | **The intent is handled again on configuration change** (`onCreate` with saved state), which re-navigates and re-copies files. | `MainActivity.kt:67` |

## 6. Features advertised but not implemented

These settings show in the UI but nothing reads them: **Group similar**, **Stack burst shots**, **Response mode / thinking budget**, **Haptic feedback + sensitivity** (`performHapticFeedback()` is never called), **Location in details** (never populated), **Custom vault password** (S5), **Multi-photo chat** (M1). Both `features.md` and `whatsnew.md` describe them as shipped.

## 7. Audio / resources

| # | Sev | Issue | Location |
|---|-----|-------|----------|
| R1 | 🟡 | **The processing loop can play forever.** `startProcessingLoop()` creates the `MediaPlayer` asynchronously, so a `stopProcessingLoop()` that runs first (e.g. a fast or cached result) misses it. Two quick starts leak a player. The `AssetFileDescriptor` is never closed. | `SoundManager.kt:73-109` |
| R2 | ⚪ | `PhotoViewModel.generateDescription` collectors never finish after a cancel and pile up for each tap. | `PhotoViewModel.kt:115` |
| R3 | ⚪ | Voice input ignores the language setting. | `AskViewModel.kt:80` |

## 8. Build, tooling & hygiene

| # | Sev | Issue |
|---|-----|-------|
| B1 | 🟠 | **The release build depends on alpha/beta toolchains and libraries:** AGP `9.3.0-alpha04`, navigation `2.10.0-alpha04`, core-ktx/datastore/biometric alphas, lifecycle/hilt-nav betas. `autoupdate.ps1` bumps everything to "latest" blindly. |
| B2 | 🟠 | **There are effectively no tests**: only the template `2 + 2` test, and no instrumented tests. |
| B3 | 🟡 | **The version numbers are stale**: `versionCode = 2`, `versionName = "1.2.0"`, while commits say 1.3.0 RC2. |
| B4 | 🟡 | **The LiteRT-LM dependency is hard-coded** instead of going through the version catalog. Unused declarations: root `kotlin.android` plugin, `oss-licenses` plugin alias. `useLegacyPackaging = true` inflates the APK. |
| B5 | ⚪ | `proguard-rules.pro` says minify is off, but it's on. There are broad `-keep class okhttp3.**`, `coil.**` and `androidx.datastore.**` rules. |
| B6 | ⚪ | **There's essentially no string localisation**: one string resource, everything else hard-coded in Compose. `.claude/settings.local.json` and `.idea/*` are committed. |
| B7 | ⚪ | Typos in the folder name `skils/` and in the script text ("there latest", "catelog"). |

---

### Suggested fix order
1. **S1, D1, D2, D3, D4**: credentials leak and user-data loss.
2. **A1, A2, S3, S4, S6**: store policy, crashes and the vault's integrity.
3. **P1, P2**: the MediaStore re-scans make the gallery slow on large libraries.
4. The remaining 🟠 items, then the dead settings (§6) and the docs.
