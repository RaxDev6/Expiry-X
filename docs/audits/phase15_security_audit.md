# Phase 15 — Security & Production Readiness Audit

**Date:** 2026-12-31

---

## 1. Security Controls Verified

| Control | Status | Implementation / Evidence |
| :--- | :--- | :--- |
| Password hashing | ✅ Secure | `argon2-cffi` `PasswordHasher` in [security.py](../../backend/app/core/security.py). |
| JWT & refresh rotation | ✅ Secure | HS256 short-lived access tokens (`30m`), SHA-256 hashed refresh tokens with reuse detection & family revocation in [auth_service.py](../../backend/app/services/auth_service.py). Production guard rejects default/short `JWT_SECRET_KEY` in [config.py](../../backend/app/core/config.py). |
| RBAC & role isolation | ✅ Secure | `require_consumer`, `require_seller`, `require_admin` in [permissions.py](../../backend/app/core/permissions.py); live production test confirmed `401` unauth and `403` cross-role block. |
| SQL injection prevention | ✅ Secure | SQLAlchemy 2.0 ORM & bound parameters across all services (`select()`, `update()`). |
| Input & upload validation | ✅ Secure | Pydantic v2 schemas + [uploads.py](../../backend/app/utils/uploads.py) checks MIME allowlist, 5 MB limit, and magic-byte signatures (`200` PNG, `400` `text/plain` verified live). |
| Rate limiting | ✅ Active | Sliding-window in-memory limiter (`rate_limit_auth`, `rate_limit_upload`, `api_write_rate_limiter`) in [rate_limit.py](../../backend/app/core/rate_limit.py). |
| CORS & security headers | ✅ Secure | Explicit `CORS_ORIGINS=https://expiryx-app.vercel.app` (no `*` in prod), `HSTS`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy` in [main.py](../../backend/app/main.py). |
| OpenAPI docs in production | ✅ Disabled | `/docs`, `/redoc`, and `/openapi.json` return `404` when `APP_ENV=production` (verified live). |
| WebSocket authorization | ✅ Secure | JWT + Firebase ID token (`check_revoked=True`) verified in [ws.py](../../backend/app/api/v1/ws.py); role-based channel isolation; `4401` / `4403` / `4429` close codes. |
| Firebase & secrets hygiene | ✅ Secure | Admin SDK JSON mounted via Render Secret File (`/etc/secrets/firebase-adminsdk.json`); `.env*`, `google-services.json`, keystores, and `*.db*` excluded in `.gitignore` and verified absent from Git. |
| Android network security | ✅ Secure | `cleartextTrafficPermitted="false"` in release [network_security_config.xml](../../android/app/src/main/res/xml/network_security_config.xml); `HttpLoggingInterceptor.Level.NONE` in release [AppModules.kt](../../android/app/src/main/java/com/expiryx/di/AppModules.kt). |

---

## 2. Live Infrastructure Verification (Non-Destructive)

| Target | Check | Result |
| :--- | :--- | :--- |
| Vercel (`https://expiryx-app.vercel.app`) | `GET /` | ✅ `200` |
| Render (`https://expiryx-api.onrender.com`) | `GET /health`, `GET /health/db` | ✅ `200` (`postgresql 18.7`, `32` tables) |
| Render CORS preflight | `OPTIONS` with `Origin: https://expiryx-app.vercel.app` | ✅ `200`, `Access-Control-Allow-Origin: https://expiryx-app.vercel.app` |
| WebSocket (`wss://expiryx-api.onrender.com/api/v1/ws/marketplace`) | Connect + ping/pong | ✅ `connection.ready` → `pong` |

---

## 3. Documented Risks & Free-Tier Limitations (Accepted / Future Hardening)

1. **Ephemeral `/uploads` on Render Free**: Uploaded files on local container disk are lost on restart/redeploy; `/uploads/documents/` is served via `StaticFiles` without per-request auth (mitigated by `Cache-Control: private, no-store` and `Content-Disposition: attachment`). Move to private S3/R2 signed URLs if seller KYC documents scale.
2. **In-memory rate limiter**: Sufficient for `--workers 1`; trusts first IP in `X-Forwarded-For`.
3. **Render Free cold start**: Instance sleeps when idle (~50s wake latency).
4. **SMTP not configured**: Production OTP email sending is disabled (`SMTP_HOST` empty) and plaintext OTP logging is suppressed.
