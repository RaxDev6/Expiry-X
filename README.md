<div align="center">

<img src="./docs/images/expiryx-hero.jpg" alt="ExpiryX — Cross-Platform Expiry Management" width="100%" />

# ExpiryX

**Smart expiry-date tracking, batch inventory management, and near-expiry deal discovery — synchronized in real time across Web and Android.**

![Python](https://img.shields.io/badge/Backend-FastAPI%20%7C%20Python%203.12+-0f766e?style=flat-square&logo=python&logoColor=white)
![Next.js](https://img.shields.io/badge/Web-Next.js%20%7C%20TypeScript-111827?style=flat-square&logo=nextdotjs&logoColor=white)
![Android](https://img.shields.io/badge/Android-Kotlin%20%7C%20Jetpack%20Compose-14b8a6?style=flat-square&logo=android&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/Database-PostgreSQL-336791?style=flat-square&logo=postgresql&logoColor=white)
![Firebase](https://img.shields.io/badge/Auth-Firebase%20Google%20Sign--In-f59e0b?style=flat-square&logo=firebase&logoColor=white)

[Architecture](docs/ARCHITECTURE.md) · [API Reference](docs/API.md) · [Deployment](docs/DEPLOYMENT.md) · [Android Build](docs/ANDROID_BUILD.md)

</div>

---

## Overview

ExpiryX is a **Python-first**, unified cross-platform ecosystem built for three distinct roles:

| Role | Experience |
| :--- | :--- |
| **Consumer** | Track household groceries & medicines, scan barcodes, browse an expiry calendar, receive duplicate-free reminders, and save near-expiry deals. |
| **Seller** | Manage batch-based inventory with independent expiry dates, track low/expired stock, publish discounted listings, and monitor analytics. |
| **Administrator** | Oversee platform stats, verify seller businesses, moderate reported listings, and manage user accounts. |

---

## Architecture

One **FastAPI + PostgreSQL** backend serves as the single source of truth for both clients, with **transactional outbox + authenticated WebSockets** delivering real-time updates across devices.

```
ExpiryX/
├── backend/    # FastAPI, SQLAlchemy 2.0, PostgreSQL, Alembic, Firebase Admin SDK, WebSockets
├── web/        # Next.js (App Router), TypeScript, Tailwind CSS, Firebase JS SDK (Vercel-ready)
├── android/    # Native Kotlin, Jetpack Compose, Material 3, Room, Hilt, Credential Manager
└── docs/       # ARCHITECTURE.md, API.md, DEPLOYMENT.md, ANDROID_BUILD.md
```

### Unified Authentication & Real-Time Sync

1. **Google Sign-In:** Native **Android Credential Manager** or **Firebase JS SDK** issues a signed Firebase ID token.
2. **Backend Verification:** `POST /api/v1/auth/firebase` verifies the token via **Firebase Admin SDK** (`check_revoked=True`), prevents duplicate accounts by `firebase_uid`, enforces roles server-side, and returns ExpiryX JWT access + rotating refresh tokens.
3. **Live Sync:** Every database write emits a `SyncOutboxEvent` inside the same transaction and pushes to authorized connected WebSocket clients (`/api/v1/ws?token=<access_jwt>`). Offline clients catch up via `GET /api/v1/sync/events`.

---

## Quick Start

### 1. Backend (FastAPI + PostgreSQL)

```powershell
cd backend
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
Copy-Item .env.example .env
alembic upgrade head
python -m app.db.seed
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

- Swagger UI: `http://127.0.0.1:8000/docs`
- Health Check: `http://127.0.0.1:8000/health`

### 2. Web (Next.js)

```powershell
cd web
Copy-Item .env.example .env.local
npm install
npm run dev
```

Fill in `NEXT_PUBLIC_API_BASE_URL` and your `NEXT_PUBLIC_FIREBASE_*` keys inside `web/.env.local`. Ready to deploy on **Vercel** with Root Directory set to `web`.

### 3. Android (Kotlin + Jetpack Compose)

Open the project root (`C:\projects\expiry x`) or `android/` directly in **Android Studio**, place `google-services.json` inside `android/app/`, and set `FIREBASE_WEB_CLIENT_ID` in `android/gradle.properties`.

```powershell
cd android
gradle assembleDebug --no-daemon --stacktrace     # Auto-signed debug APKs
gradle assembleRelease --no-daemon --stacktrace   # Release APKs (arm64-v8a & universal)
```

---

## Documentation

- **[Architecture](docs/ARCHITECTURE.md)** — Python-first responsibility split, auth flow, and transactional outbox sync.
- **[API Reference](docs/API.md)** — REST endpoints, WebSocket protocol, and catch-up sync contract.
- **[Deployment Guide](docs/DEPLOYMENT.md)** — Deploying FastAPI + PostgreSQL and Next.js on Vercel.
- **[Android Build Guide](docs/ANDROID_BUILD.md)** — Building `arm64-v8a` and `universal` APKs locally and via GitHub Actions.

---

<div align="center">
  <sub>Built with Python, FastAPI, Next.js, Kotlin, Jetpack Compose, and Firebase.</sub>
</div>
