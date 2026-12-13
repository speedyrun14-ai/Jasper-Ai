# Jasper Release Output

- **File:** `release/Jasper-Updated.apk`
- **Build Variant:** `debug` signed with project `debugConfig` (`debug.keystore`, matching the existing installed Jasper signing key and registered Firebase SHA-1)
- **Size:** `45.5 MiB` (`47,711,170` bytes)
- **SHA-256:** `df3a29a7c56dafbab39637481ecceeaa1bf1fd7fa4d99706c6d11a29f722f8ba`
- **Package ID:** `com.aistudio.jasper.k7m2px` (unchanged for seamless in-place update)
- **Version:** `2.0` (`versionCode = 7`)
- **Signing Certificate (SHA-1):** `b48c74bf5b11885e509166dd4606bf4b45ce357d`
- **Signing Certificate (SHA-256):** `0258721328a8647ec2b51a44446d25e2100aa82f3b5139184cf52783b33b93e8`

## What's Included in v2.0 (`versionCode = 7`)

- **Auth & Continue with Apple Fixes:** Decoupled Credential Manager auto-sign-in from manual provider taps (`cancelAutoSignIn()` on Google/Apple button click so taps during startup are never dropped), added `consumePendingOAuthSignIn()` on `AuthScreen` launch to recover Apple OAuth redirects across Activity recreation/process death, fixed structured coroutine cancellation in `GoogleAuthManager.kt`, and preserved explicit Firebase Authentication Apple provider error reporting (`ERROR_OPERATION_NOT_ALLOWED`).
- **Login Screen Cleanup:** Removed the top-center `Jasper AI` pill badge from `AuthScreen.kt` and balanced vertical viewport centering cleanly without leaving an empty top gap.
- **Backend API Alignment & Sync Concurrency Fix:** Aligned `/server/app.py` and `CloudflareImageClient.kt` so image generation sends `width`/`height`/`aspect_ratio` cleanly and both flat (`limit`/`used`) and nested (`quota` + `X-Jasper-Quota-*` headers) quota schemas parse identically; serialized per-conversation Firestore writes in `JasperViewModel.kt` so fast deterministic/offline replies never race initial conversation creation.
- **Launcher Icon Update:** Replaced the Android launcher, adaptive, and round icons (`ic_jasper_icon_fg.png` & mipmaps) with the supplied liquid-silver fluid Jasper logo while keeping `JasperOrbAvatar`, `ic_stat_jasper.xml`, and `ic_jasper_logo.png` untouched inside the app.
- **Cloudflare Image Generation + Rolling 7/24h Quota:** Added `/server` Cloudflare Workers AI proxy (`server/app.py`, `server/cloudflare_image.py`, `server/quota_store.py`) and Android client (`CloudflareImageClient.kt`) authenticated with Firebase ID tokens (`X-Jasper-Quota-*` headers, no secrets embedded in APK), plus fullscreen zoom viewer, MediaStore save (`Pictures/Jasper`), and `FileProvider` share.
- **Image Generation Loading Animation:** Added `ImageGenerationLoadingCard` (`ImageGenerationAnimation.kt`) displayed solely during in-chat image generation with zero overlay text.
- **Multimodal Vision, Document Parsing, Creation & Editing:** Enhanced `DocumentProcessor.kt` and added `DocumentGenerator.kt` supporting creation and non-destructive `_edited` editing for `.txt`, `.md`, `.csv`, `.json`, `.pdf`, `.docx`, `.xlsx`, and `.pptx`, with SAF export, Share, and in-app preview.
- **Offline Model Fixes, Web Search & Strict Data Isolation:** Fixed offline model download byte/progress resets when switching models (`LocalModelManager.kt`, `QwenModelDownloadWorker.kt`), prevented background prewarm from blocking active inference (`LocalLlmEngine.kt`), preserved unboxed prose responses, and verified strict per-UID isolation across Room, DataStore, app file directories, and `firestore.rules`.

## Verification Results

- **Android JVM & Robolectric Tests:** `159/159` passed (`0` failures, `0` errors, `0` skipped) across `15` test suites (`./gradlew :app:testDebugUnitTest`).
- **Python Backend Unit Tests:** `7/7` passed (`PYTHONPATH=server python3 -m unittest server/test_server.py -v`) plus `python3 -m py_compile`.
- **Build & APK Checks:** `compile_applet`, `./gradlew :app:assembleDebug`, `unzip -tq release/Jasper-Updated.apk`, `aapt2 dump badging release/Jasper-Updated.apk`, and `apksigner verify --verbose --print-certs release/Jasper-Updated.apk` (APK Signature Scheme v2) all succeeded.

## Verification Scope & External Setup Notes

- **NOT TESTED in this headless container:** Live `arm64-v8a` device runtime / GGUF native inference, physical device install, live Cloudflare Workers AI backend requests with real credentials, live Apple Sign-In OAuth redirect against Apple Developer Portal, and Play Store `assembleRelease` signing (no emulator/`adb` or private `my-upload-key.jks` / `KEYSTORE_PATH` is present).
- **External Setup Required for Live Production Features:**
  1. Deploy `/server` with your Cloudflare Workers AI credentials and configure `JASPER_BACKEND_URL` in AI Studio Secrets (or `.env`) before rebuilding if using a custom hosted endpoint.
  2. Enable the Apple Sign-In provider in Firebase Console using your Apple Developer Service ID, Team ID, Key ID, and `.p8` private key (never store Cloudflare tokens or Apple `.p8` keys in the APK).
