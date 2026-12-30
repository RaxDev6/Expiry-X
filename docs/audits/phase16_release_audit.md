# Phase 16 — Final Android Release Audit

**Date:** 2026-12-31  
**Status:** ⚠️ **Blocked on Signed APK/AAB Generation** (Release configuration verified; signing keystore & Gradle wrapper missing)

---

## 1. Release Configuration Verification

| Check | Status | Verified Value / File |
| :--- | :--- | :--- |
| Production API Base URL | ✅ Verified | `EXPIRYX_PROD_BASE_URL=https://expiryx-api.onrender.com/api/v1/` in [gradle.properties](../../gradle.properties) & [android/gradle.properties](../../android/gradle.properties) |
| Application ID | ✅ Verified | `com.expiryx` in [build.gradle.kts](../../android/app/build.gradle.kts) |
| Version | ✅ Verified | `versionCode = 1`, `versionName = "1.0.0"` |
| App Name & Icon | ✅ Verified | `ExpiryX` ([strings.xml](../../android/app/src/main/res/values/strings.xml)), `@drawable/ic_launcher_expiryx` ([AndroidManifest.xml](../../android/app/src/main/AndroidManifest.xml)) |
| Release Build Flags | ✅ Verified | `isMinifyEnabled = true`, `isShrinkResources = true`, `isDebuggable` false (default), `proguard-rules.pro` |
| ABI Splits | ✅ Verified | `arm64-v8a` + `isUniversalApk = true` |
| Firebase Config | ✅ Verified | `android/app/google-services.json` present locally (`.gitignore`d) |
| Network Security | ✅ Verified | `cleartextTrafficPermitted="false"` ([network_security_config.xml](../../android/app/src/main/res/xml/network_security_config.xml)) |
| Signing Keystore (`keystore.properties`) | ❌ Blocker | Neither `keystore.properties` nor any `.jks`/`.keystore` file exists in the repository; `gradlew.bat` is also absent. |

---

## 2. Build & Signing Status

- **Signed Universal APK**: *Blocked — awaiting `keystore.properties` & `.jks` keystore*
- **Signed ARM64 APK**: *Blocked — awaiting `keystore.properties` & `.jks` keystore*
- **Signed Release AAB**: *Blocked — awaiting `keystore.properties` & `.jks` keystore*

Per Phase 16 rules, **no unsigned release APK was generated**.

---

## 3. How to Unblock & Generate Signed Builds

1. Place your existing `.jks` keystore file locally (outside Git, or `.gitignore`d) and create `c:\projects\expiry x\keystore.properties` from [keystore.properties.example](../../android/keystore.properties.example) (never commit or paste passwords in chat).
2. Run Gradle (from Android Studio or system `gradle`) in `c:\projects\expiry x\`:
   ```powershell
   gradle assembleRelease bundleRelease
   ```
3. Verify APK signatures with `apksigner verify --verbose` and copy outputs from `android/app/build/outputs/` into a local `release/` folder.
