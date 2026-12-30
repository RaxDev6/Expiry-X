# ExpiryX Deployment Guide

> **Important:** Vercel hosts the Next.js frontend (`web/`). The FastAPI backend (`backend/`) and managed PostgreSQL database must be deployed separately.

## 1. Backend (FastAPI + PostgreSQL)
1. Provision a managed PostgreSQL instance.
2. Deploy `backend/` using the provided `backend/Dockerfile` or `docker-compose.yml`.
3. Set environment variables (see `backend/.env.example`):
   - `APP_ENV=production`
   - `DEBUG=false`
   - `DATABASE_URL=postgresql+psycopg://...`
   - `JWT_SECRET_KEY=<64-char random secret>`
   - `CORS_ORIGINS=https://your-vercel-domain.vercel.app`
   - `FIREBASE_CREDENTIALS_PATH=/path/to/service-account.json`
   - `FIREBASE_PROJECT_ID=your-firebase-project-id`
4. Run migrations:
   ```bash
   alembic upgrade head
   ```

## 2. Web (Vercel)
1. Import the repository in Vercel and set **Root Directory** to `web`.
2. Configure environment variables (see `web/.env.example`):
   - `NEXT_PUBLIC_API_BASE_URL=https://your-api-domain/api/v1`
   - `NEXT_PUBLIC_FIREBASE_API_KEY`
   - `NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN`
   - `NEXT_PUBLIC_FIREBASE_PROJECT_ID`
   - `NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET`
   - `NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID`
   - `NEXT_PUBLIC_FIREBASE_APP_ID`
3. Add your Vercel domain to **Firebase Console → Authentication → Settings → Authorized domains** (domain only, no `https://`).
4. Deploy.
