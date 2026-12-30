# ExpiryX Backend — Complete Setup Guide (Windows)

Python **FastAPI** backend with **SQLAlchemy 2.0**, **PostgreSQL** (production) / **SQLite** (local dev), **Alembic** migrations, **Firebase Admin SDK** authentication, **Multi-Profile** support, **APScheduler** expiry reminders, and authenticated **WebSockets** for real-time Android & website sync.

---

## 1. Windows Local Setup (PowerShell)

```powershell
# 1. Navigate to backend
cd backend

# 2. Create and activate virtual environment
python -m venv .venv
.venv\Scripts\Activate.ps1

# 3. Install dependencies
pip install -r requirements.txt

# 4. Create your local .env from template
Copy-Item .env.example .env
```

Open `backend/.env` and configure:
- `DATABASE_URL` — Leave as `sqlite:///./expiryx_dev.db` for quick local dev, or set your PostgreSQL URL (`postgresql+psycopg://user:password@localhost:5432/expiryx`).
- `JWT_SECRET_KEY` — Generate a strong random secret:
  ```powershell
  python -c "import secrets; print(secrets.token_hex(32))"
  ```
- `FIREBASE_PROJECT_ID` — Your Firebase Project ID (from Firebase Console → Project settings).
- `FIREBASE_CREDENTIALS_PATH` — Absolute path to your downloaded Firebase service account JSON file (**never commit this file!**).
- `GOOGLE_CLIENT_ID` — Optional Web OAuth client ID (from Firebase Console → Authentication → Google).
- `CORS_ORIGINS` — Comma-separated allowed origins (e.g. `http://localhost:3000,http://127.0.0.1:8000,http://10.0.2.2:8000`).

---

## 2. Run Database Migrations & Seed

```powershell
alembic upgrade head
python -m app.db.seed
```

To create an admin account safely (never hardcoded), set `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` in `.env` before running `python -m app.db.seed`.

---

## 3. Start the API Server

```powershell
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

- Health check (verifies DB connectivity): `http://127.0.0.1:8000/health`
- Interactive Swagger docs: `http://127.0.0.1:8000/docs`
- WebSockets:
  - `ws://127.0.0.1:8000/api/v1/ws/marketplace`
  - `ws://127.0.0.1:8000/api/v1/ws/consumer?token=<ACCESS_TOKEN>`
  - `ws://127.0.0.1:8000/api/v1/ws/seller?token=<ACCESS_TOKEN>`

---

## 4. Run Automated Tests

```powershell
pytest
```

---

## 5. Production Notes (PostgreSQL + Docker Compose)

```powershell
docker compose up --build -d
```

- Always set `APP_ENV=production`, `DEBUG=false`, a strong `JWT_SECRET_KEY`, explicit `CORS_ORIGINS` (never `*`), and a PostgreSQL `DATABASE_URL`.
- Never commit `.env`, `*-firebase-adminsdk-*.json`, or service account credentials.
