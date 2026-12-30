# Phase 13 — Android Device Testing (Vivo V19, Android 11 / API 30)

**Target Device:** Vivo V19 | Android 11 (API 30) | 8 GB RAM  
**Status:** ⚠️ **Not Executed on Physical Device** (`adb devices -l` returned 0 attached devices; release APK builds are deferred to Phase 16).

---

## 1. Android 11 (API 30) Compatibility Audit (Static)

| Area | Status | Notes |
| :--- | :--- | :--- |
| SDK & ABI | ✅ Compatible | `minSdk = 26`, `targetSdk = 35`; `arm64-v8a` + universal split configured (matches Vivo V19 Snapdragon 712 `arm64-v8a`). |
| Notifications (API 30) | ✅ Compatible | `POST_NOTIFICATIONS` gated behind `Build.VERSION.SDK_INT >= TIRAMISU`; `NotificationChannel` `expiryx_expiry_alerts` created in `ExpiryXApplication.onCreate()`. |
| Deep Links & `PendingIntent` | ✅ Compatible | `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT` and `onNewIntent()` single-top handling in `MainActivity.kt`. |
| Lifecycle & WebSockets | ✅ Compatible | `ON_START` / `ON_STOP` observer in `MainActivity.kt` cleanly starts/stops `RealtimeSyncClient`. |
| Location Permissions | ✅ Compatible | `LocationHelper.kt` checks `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` and cancels `CancellationTokenSource` on coroutine cancellation. |
| Network Security | ✅ Compatible | `cleartextTrafficPermitted="false"` in `res/xml/network_security_config.xml`; HTTPS + WSS enforced for `https://expiryx-api.onrender.com/api/v1/`. |

---

## 2. Vivo V19 Manual Device Test Checklist (Run After Phase 16 APK)

Connect Vivo V19 via USB (**Settings → System management / About phone → Software version** × 7 → **Developer options → USB debugging**), verify with `adb devices`, and install the signed ARM64 APK from Phase 16:

1. **Fresh installation**: Uninstall any prior build, install signed `arm64-v8a` APK (`adb install`), launch cold start.
2. **First-time onboarding**: Verify splash screen, onboarding, and role selection screen.
3. **Consumer registration/login**: Register/login with email & Google Sign-In; confirm `200`/`201` against `expiryx-api.onrender.com`.
4. **Seller registration/login**: Register/login as Seller; verify business profile fields and pending verification state.
5. **Session persistence**: Force-close app from Recents, reopen; verify user remains authenticated via DataStore + refresh token.
6. **Marketplace browsing**: Browse deals, filter categories, search, view deal detail & nearby shops.
7. **Product creation & management**: Add consumer product, edit quantity/expiry, mark consumed/discarded, delete.
8. **Product image uploads**: Upload product/store image (`POST /uploads`); confirm image renders via Coil.
9. **Expiry tracking**: Run camera barcode/OCR scanner (`CAMERA` permission grant + denial handling) and verify expiry badge colors.
10. **Notifications & deep links**: Trigger/receive notification, tap from Android 11 shade, verify `MainActivity` opens target screen.
11. **WebSocket connectivity**: Verify live sync indicator connects (`wss://expiryx-api.onrender.com/api/v1/ws`) and updates UI on changes.
12. **Navigation & back handling**: Navigate across tabs and detail screens; verify hardware/gesture Back returns predictably without exiting prematurely.
13. **Internet disconnection & reconnection**: Toggle Airplane mode off/on; verify offline banner/error recovery and WebSocket auto-reconnect.
14. **App backgrounding & restoration**: Press Home for 30s, return to app; verify WebSocket reconnects via `ON_START` without crash.
15. **Permission handling**: Test Camera and Location grant, deny, and "Only this time" (Android 11 one-time permission).
16. **Screen rotation & responsiveness**: Rotate to landscape on forms/lists; verify state survives configuration change.
17. **Memory & crashes**: Monitor `adb logcat -s ExpiryX CrashReporter AndroidRuntime:E` for 5 minutes of navigation; confirm zero uncaught exceptions.
