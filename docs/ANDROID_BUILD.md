# ExpiryX Android Build Guide

## Prerequisites
- JDK 17
- Android Studio (AGP 8.7.3, Kotlin 2.0.21, compileSdk 35, minSdk 26)
- Firebase Android config at `android/app/google-services.json` (package `com.expiryx`, with SHA-1 and SHA-256 registered in Firebase Console)
- `FIREBASE_WEB_CLIENT_ID` set in `android/gradle.properties`

## APK Variants (ABI Splits)
Configured in `android/app/build.gradle.kts`:
- **ARM64 (`arm64-v8a`)**: `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`
- **Universal**: `android/app/build/outputs/apk/release/app-universal-release.apk`

## Reproducible Build Commands

```bash
cd android

# Debug APKs (auto-signed with debug keystore)
gradle assembleDebug --no-daemon --stacktrace

# Release APKs (requires keystore.properties; never commit keystores!)
gradle assembleRelease --no-daemon --stacktrace
```

For production releases in GitHub Actions (`.github/workflows/android-release.yml`), configure:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_STORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`
