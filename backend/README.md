# ExpiryX Backend

Modular FastAPI backend for ExpiryX with SQLAlchemy 2.0, Alembic migrations, Argon2 password hashing, JWT refresh-token rotation, APScheduler expiry notifications, and optional FCM push integration.

## Local Setup

```powershell
cd backend
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
Copy-Item .env.example .env
```

Initialize schema & seed default categories and configuration:

```powershell
alembic upgrade head
python -m app.db.seed
```

To bootstrap an administrator account safely (no hardcoded password in code), set `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` in `.env` before running `python -m app.db.seed`.

Run the development server (bind to `0.0.0.0` so Android emulators/devices on the same LAN can connect):

```powershell
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

Interactive OpenAPI docs: `http://127.0.0.1:8000/docs`

## Running Tests

```powershell
pytest
```

## Production Deployment

1. Set `APP_ENV=production`, `DEBUG=false`, a strong random `JWT_SECRET_KEY`, and a PostgreSQL `DATABASE_URL`.
2. Deploy with Docker Compose (`docker compose up --build -d`) or a managed container host running:
   ```sh
   alembic upgrade head && uvicorn app.main:app --host 0.0.0.0 --port 8000
   ```
3. Configure HTTPS in front of the API (reverse proxy / cloud load balancer) and update `CORS_ORIGINS`.
