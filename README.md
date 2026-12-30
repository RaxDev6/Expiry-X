# ExpiryX

Full-stack expiry-date management ecosystem for consumers, sellers, and platform administrators.

- **Backend (`backend/`)**: Python 3.12+, FastAPI, Pydantic v2, SQLAlchemy 2.0, Alembic migrations, Argon2id password hashing, JWT access + rotating refresh tokens, APScheduler expiry notification worker, optional Firebase Cloud Messaging (FCM), SQLite (dev) / PostgreSQL (prod).
- **Android (`android/`)**: Native Kotlin, Jetpack Compose, Material 3, MVVM, Coroutines/Flow, Retrofit/OkHttp with automatic token refresh, Room offline cache, Hilt DI, Navigation Compose, CameraX + ML Kit barcode scanning, WorkManager periodic sync.

---

## Architecture Overview

- **Role isolation**: Dedicated Consumer, Seller, and Administrator experiences enforced at both the FastAPI dependency layer (`require_consumer`, `require_seller`, `require_admin`) and Android navigation graph.
- **Batch-based seller inventory**: Each `Inventory` item supports multiple `InventoryBatch` rows with independent manufacturing/expiry dates, quantities, purchase prices, and selling prices. Adding a new batch never overwrites existing batches.
- **Authoritative backend calculations**: Expiry status (`fresh`, `expiring_soon`, `expiring_today`, `expired`), remaining shelf life, discounted prices, order totals, and automatic deal deactivation are computed and validated server-side.
- **Duplicate-free notifications**: `Notification.dedupe_key` enforces uniqueness across reminder intervals (`7, 3, 1, 0` days by default) and expired alerts.

---

## 1. Backend Setup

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

- OpenAPI / Swagger UI: `http://127.0.0.1:8000/docs`
- Health check: `http://127.0.0.1:8000/health`
- To create an administrator account, set `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` in `backend/.env` before running `python -m app.db.seed`. Public admin registration is blocked.

### Run Backend Tests

```powershell
cd backend
pytest
```

### Deploy Backend to Production

```powershell
cd backend
docker compose up --build -d
```

Set strong production secrets (`JWT_SECRET_KEY`, `POSTGRES_PASSWORD`, `CORS_ORIGINS`, `APP_ENV=production`, `DEBUG=false`) and serve behind HTTPS.

---

## 2. Android Setup & Networking

Open `android/` in Android Studio (AGP 8.7.3, Kotlin 2.0.21, compileSdk 35, minSdk 26).

### API Base URL Configuration

Configured in `android/gradle.properties` (injected into `BuildConfig.API_BASE_URL`):

- **Android Emulator** (default): `EXPIRYX_DEV_BASE_URL=http://10.0.2.2:8000/api/v1/`
- **Physical device on same Wi-Fi**: Replace `10.0.2.2` with your host machine's LAN IP (e.g. `http://192.168.1.42:8000/api/v1/`). Cleartext HTTP is permitted **only** in the `debug` build variant (`src/debug/res/xml/network_security_config.xml`).
- **Production release**: Set `EXPIRYX_PROD_BASE_URL=https://your-deployed-domain/api/v1/` (HTTPS enforced).

### Build APKs & Run Unit Tests

```powershell
cd android
# Unit tests
.\gradlew.bat testDebugUnitTest

# Debug APK (outputs to app/build/outputs/apk/debug/)
.\gradlew.bat assembleDebug

# Release APK (copy keystore.properties.example -> keystore.properties first)
.\gradlew.bat assembleRelease
```

> Never commit `keystore.properties`, `.jks`/`.keystore` files, `.env`, or `google-services.json`.

---

## Current Status & Known Limitations

- **Code implemented, builds/tests not executed in this workspace**: Gradle sync, APK compilation, and `pytest` runs were intentionally left to the user to execute in their local Android Studio / Python environment.
- **Image upload UI**: The backend provides a validated `/api/v1/uploads` endpoint (JPEG/PNG/WEBP/PDF with magic-byte checks and size limit), while the Android forms currently focus on structured text/barcode entry without an image picker modal.
- **Location-based discovery**: Backend Haversine distance sorting (`lat`, `lon`, `sort_by=distance`) is ready and optional location permissions are declared in the manifest; wiring `FusedLocationProviderClient` into `DiscoverDealsScreen` is the next incremental enhancement.
- **Gradle Wrapper JAR**: Open `android/` in Android Studio (or run `gradle wrapper`) to generate `gradlew` / `gradle-wrapper.jar` locally before running CLI Gradle builds.
