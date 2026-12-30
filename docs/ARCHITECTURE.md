# ExpiryX Cross-Platform Architecture

ExpiryX is a unified monorepo consisting of three independently deployable layers sharing one authoritative **PostgreSQL** database and **FastAPI** backend:

- `backend/` — Python 3.12+, FastAPI, SQLAlchemy 2.0, Pydantic v2, Alembic, Firebase Admin SDK, transactional outbox + authenticated WebSockets.
- `android/` — Native Kotlin, Jetpack Compose, Material 3, MVVM, Retrofit/OkHttp, Room, Hilt, Coroutines, Firebase Auth + Android Credential Manager, WebSocket real-time sync (`StateFlow`/`SharedFlow`).
- `web/` — Next.js (App Router), TypeScript, React, Tailwind CSS, Firebase JS SDK, WebSocket real-time sync, Vercel-ready.

## Python-First Responsibility Split

- **Python (`backend/`) — Single Source of Truth:** All domain logic, expiry calculations, discount validation, RBAC, search/filtering, analytics, notification scheduling, AI/ML/image-processing hooks, and real-time event emission live here.
- **Kotlin (`android/`) — Native Platform Layer Only:** Handles Jetpack Compose UI, CameraX, ML Kit barcode scanning, Credential Manager Google Sign-In, permissions, notifications, WorkManager background sync, Room offline cache, and WebSocket transport.
- **Why not Chaquopy by default:** Because all business logic is centralized in the shared FastAPI backend (consumed identically by Web and Android), embedding a Python runtime inside the APK is unnecessary overhead that would significantly inflate APK size. Chaquopy should only be added if a genuine offline on-device Python/ML requirement emerges.
- **TypeScript/Next.js (`web/`) — Presentation Layer Only:** Consumes the exact same versioned REST APIs and WebSocket stream; never duplicates backend business logic.

## Unified Authentication Flow

1. User taps **Continue with Google** (Android Credential Manager or Web Firebase JS SDK).
2. Firebase issues a signed **Firebase ID token**.
3. Client sends the token to `POST /api/v1/auth/firebase`.
4. FastAPI verifies the token via Firebase Admin SDK (`check_revoked=True`).
5. Backend retrieves or creates a single `User` record keyed by `firebase_uid` (never trusts client-supplied roles; new Google accounts default to `consumer`).
6. Backend returns ExpiryX JWT **access token** and rotating **refresh token**.

## Real-Time Synchronization Architecture

- Every domain mutation writes a `SyncOutboxEvent` row inside the **same database transaction**.
- An asyncio background dispatcher polls unpublished outbox rows and publishes them through `RealtimeHub` to authorized connected WebSocket clients (`/api/v1/ws?token=<access_jwt>`).
- Private events are scoped by `target_user_id`; role events by `target_role`; public deal updates use `broadcast`.
- Both Android (`RealtimeSyncClient`) and Web (`realtimeSync`) implement exponential backoff reconnects, ping/pong keepalives, and event-ID deduplication.
- Reconnecting clients can catch up via `GET /api/v1/sync/events?since=<ISO_TIMESTAMP>`.
