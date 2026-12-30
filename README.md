# ExpiryX

**ExpiryX** is a full-stack expiry-tracking and near-expiry marketplace platform connecting **Consumers**, **Sellers**, and **Administrators** across **Android (Jetpack Compose)** and **Web (React + Vite)**, powered by **FastAPI**, **Neon PostgreSQL**, and **Firebase**.

---

## Live Production Stack
- **Web App (Vercel):** https://expiryx-app.vercel.app
- **Backend API (Render):** https://expiryx-api.onrender.com/api/v1/
- **Real-Time WebSockets:** `wss://expiryx-api.onrender.com/api/v1/ws` & `/ws/marketplace`
- **Database:** Neon PostgreSQL 18 (`alembic` schema `0007_merge_heads_and_sync_schema`)
- **Auth & Push:** Firebase Authentication & Firebase Cloud Messaging (FCM)

---

## Core Capabilities
- **Consumers:** Pantry/expiry tracking, barcode & OCR label scanning (Android ML Kit + CameraX), configurable reminders & daily digest, nearby near-expiry deal discovery, favorites, reservations/orders, and savings/waste analytics.
- **Sellers:** Batch-level inventory management, automated shelf-life policy & markdown recommendations, near-expiry deal publishing with overselling protection, order fulfillment, and sales/recovery analytics.
- **Admins:** Platform metrics, seller verification workflow, user moderation, category/policy management, and report resolution.
- **Cross-Platform Sync:** Transactional outbox + authenticated WebSockets (`connection.ready`, `ping`/`pong`, role-isolated domain events).

---

## Documentation
- [INSTALLATION.md](INSTALLATION.md) — Local setup for Backend, Web, and Android
- [USER_GUIDE.md](USER_GUIDE.md) — Consumer, Seller, and Admin workflows
- [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) — Render, Neon, Vercel, Firebase, and Android production setup
- [API_DOCUMENTATION.md](API_DOCUMENTATION.md) — REST & WebSocket API reference
- [RELEASE_NOTES.md](RELEASE_NOTES.md) — Release notes and verification status
- [EXPIRYX_MASTER_PROGRESS.md](EXPIRYX_MASTER_PROGRESS.md) — Phases 11–17 audit & progress tracker
