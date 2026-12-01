# Jasper Release Output

- **Package ID:** `com.aistudio.jasper.k7m2px`
- **Version:** `1.0` (`versionCode = 1`)
- **Signing Certificate (SHA-1):** `B4:8C:74:BF:5B:11:88:5E:50:91:66:DD:46:06:BF:4B:45:CE:35:7D`

## Getting the Installable APK & ZIP

1. **In Google AI Studio:** Open **Settings** -> **Download APK** (large `.apk` and `.zip` binaries are excluded from AI Studio's code editor tree and GitHub push payload automatically by the platform, so `release/Jasper.apk` is built into the container output).
2. **On GitHub (Automated CI):** Whenever you push this repository to GitHub, the included workflow (`.github/workflows/build-apk.yml`) automatically compiles the signed APK, packages `Jasper.apk` and `Jasper-apk.zip`, uploads them to **GitHub Actions Artifacts**, and publishes them under **Releases**.
