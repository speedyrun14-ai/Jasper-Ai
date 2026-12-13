# Jasper Android — Ultimate Master Upgrade 2.0 Release & QA Report

## 1. Signed Deliverable Verification
- **APK Path**: `release/Jasper.apk`
- **File Size**: `46,359,207` bytes (~44.2 MiB)
- **SHA-256 Checksum**: `7b9213ed0c5a59351fc09a8bb1f7230c3aaf397c2ada7365491307c0cb4b389d`
- **Application ID**: `com.aistudio.jasper.k7m2px`
- **Version**: `1.0` (`versionCode = 1`)
- **SDK Levels**: `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`
- **ZIP Archive Integrity (`unzip -tq`)**: `No errors detected in compressed data of release/Jasper.apk.`
- **Signature Verification (`apksigner verify`)**: Verified via APK Signature Scheme v2 (`CN=Android Debug`, RSA 2048-bit, cert SHA-256 `0258721328a8647ec2b51a44446d25e2100aa82f3b5139184cf52783b33b93e8`).
- **Least-Privilege Permissions**: Uses `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `USE_BIOMETRIC`, `USE_FINGERPRINT`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`. No `RECORD_AUDIO` or broad storage/media permissions (`pick` uses Photo Picker / SAF; voice input uses `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`).

---

## 2. Automated Test Suite Results (`gradle :app:testDebugUnitTest --console=plain`)
All **113 / 113** automated JVM, Robolectric (`sdk = [36]`), MockWebServer, Room, and Jetpack Compose UI tests passed (`0` failures, `0` skipped):

| Test Suite | Passed | Failed | Skipped |
|---|---:|---:|---:|
| `AiStressAndControllerTest` | 9 | 0 | 0 |
| `DualEngineAndQwenTest` | 24 | 0 | 0 |
| `ExampleRobolectricTest` | 25 | 0 | 0 |
| `ExampleUnitTest` | 1 | 0 | 0 |
| `JasperComprehensiveVerificationTest` | 16 | 0 | 0 |
| `JasperIntelligenceTest` | 19 | 0 | 0 |
| `JasperNotificationTest` | 7 | 0 | 0 |
| `JasperUpgrade2VerificationTest` | 12 | 0 | 0 |
| **Total** | **113** | **0** | **0** |

---

## 3. Measured Container Benchmarks (`JasperUpgrade2VerificationTest`)
Measured directly in Robolectric / JVM container stdout (`[UPGRADE2_BENCHMARK]`):

| Benchmark | Measured Value |
|---|---|
| `DocumentProcessor.selectRelevantPassages` (50 iterations over ~30 KB text, 200 passages) | `111 ms` |
| `DocumentProcessor.buildPromptDocumentContext` (single budget pass) | `5,157 us` (`~5.16 ms`) |
| Room `MessageDao.upsertAll` (200 messages, in-memory) | `194 ms` |
| Room `MessageDao.getMessagesOnce` (200 messages, indexed query) | `27 ms` |
| `SelfHostedAiClient` MockWebServer SSE TTFT (first chunk) | `94 ms` |
| `SelfHostedAiClient` MockWebServer SSE total stream (41 emissions) | `127 ms` |
| `MarkdownText` first-frame Compose render (heading, list, code, table) | `94 ms` |
| `AiGenerationController` stress guard (50 runs) | `150` duplicate actions blocked, `50` late chunks blocked, `0` leaks |

---

## 4. Real-Device & Live Cloud Metrics (`NOT TESTED`)
Per build-environment constraints (no physical Android device, no ADB/emulator runtime access, and no live production API keys in CI tests), the following metrics were **NOT TESTED** in this container:

| Category | Status | Notes |
|---|---|---|
| Live Cloud AI End-to-End Latency & TTFT | `NOT TESTED` | Live remote endpoint latency/quota depends on device connectivity and backend credentials. |
| On-Device `llama.cpp` JNI Tok/s & Peak RSS | `NOT TESTED` | Native C++ GGUF ARM64 inference speed and thermal behavior require physical ARM64 hardware. |
| Physical Device GPU Glassmorphism Frame Time / Janks | `NOT TESTED` | Compose SurfaceFlinger frame pacing requires on-device GPU profiling (`dumpsys gfxinfo`). |
| Real Hardware Microphone Voice Recognition Dialog | `NOT TESTED` | Verified intent query & fallback UX via Compose UI tests; live Google Speech activity requires device UI. |
| Firebase App Check + Google Sign-In Live Token Flow | `NOT TESTED` | Requires real Google Play Services account and signed-in Android device session. |
