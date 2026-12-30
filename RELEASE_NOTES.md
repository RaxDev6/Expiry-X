# ExpiryX — Release Notes (v1.0.0)

**Date:** 2026-12-31

## Highlights
- **Live Cloud Deployment:** Vite web app on Vercel (`https://expiryx-app.vercel.app`), FastAPI backend on Render (`https://expiryx-api.onrender.com`), and Neon PostgreSQL 18.
- **Real-Time Sync (Phase 9):** Authenticated WebSockets (`wss://`) with transactional outbox, heartbeat, sequence/event deduplication, and role isolation.
- **Notifications & Analytics (Phase 10):** Timezone-aware expiry reminders, daily digest, FCM push integration, and consumer/seller/admin analytics.
- **Production Hardening (Phases 11–15):**
  - Fixed `seed.py` missing `db.flush()` so fresh databases always seed `shelf_life_policies`.
  - Added production `JWT_SECRET_KEY` validation, disabled `/docs` & `/redoc` in production, and suppressed plaintext OTP logging when SMTP is unconfigured.
  - Added `selectinload` query optimization in `notification_service.py` and removed unused legacy `firebase_auth.py` and `RealtimeSocketClient.kt`.
  - Configured Android `EXPIRYX_PROD_BASE_URL=https://expiryx-api.onrender.com/api/v1/`.

## Known Limitations / Pending Actions
- **Signed Android APK/AAB (Phase 16):** Blocked awaiting local `keystore.properties` and `.jks` signing keystore (and `gradlew.bat`/Gradle).
- **Physical Device Testing (Phase 13):** Vivo V19 (Android 11, API 30) manual checklist prepared; device was not attached via `adb`.
- **Render Free Tier:** Instance sleeps when idle (~50s wake latency) and `./uploads` is ephemeral.
