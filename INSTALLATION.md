# ExpiryX — Installation Guide

## Prerequisites
- **Python 3.12+** (Backend)
- **Node.js 20+ & npm** (Web frontend)
- **Android Studio / JDK 17 / Android SDK 35** (Android app)
- **Firebase project** with `google-services.json` (Android) and Admin SDK JSON (Backend)

---

## 1. Backend (`backend/`)
```powershell
cd "c:\projects\expiry x\backend"
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
Copy-Item .env.example .env
# Edit backend/.env with DATABASE_URL, JWT_SECRET_KEY, FIREBASE_PROJECT_ID, FIREBASE_CREDENTIALS_PATH
alembic upgrade head
python -m app.db.seed
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

Run tests:
```powershell
.\.venv\Scripts\python.exe -m pytest -q
```

---

## 2. Web Frontend (`web/`)
```powershell
cd "c:\projects\expiry x\web"
npm install
Copy-Item .env.example .env
# Set VITE_API_BASE_URL=http://127.0.0.1:8000/api/v1 (or https://expiryx-api.onrender.com/api/v1)
npm run dev
```

Production build:
```powershell
npm run build
```

---

## 3. Android App (`android/`)
1. Place `google-services.json` in `android/app/google-services.json` (never commit).
2. Configure `EXPIRYX_DEV_BASE_URL` / `EXPIRYX_PROD_BASE_URL` in `gradle.properties`.
3. For signed release builds, copy `android/keystore.properties.example` to `keystore.properties` (repo root) and supply your local `.jks` path and passwords.
4. Open the root folder in Android Studio or run `gradle assembleDebug` / `gradle assembleRelease`.
