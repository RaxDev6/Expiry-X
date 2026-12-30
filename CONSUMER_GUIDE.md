# ExpiryX — Consumer Experience Guide

This phase completes the **Consumer-first** ExpiryX experience across **Backend (FastAPI + PostgreSQL)**, **Android (Jetpack Compose)**, and **Web (React + TypeScript + Vite)**. Seller UI development is deferred to the next phase while preserving all Seller-ready database models, role enums, and RBAC guards.

## Consumer Feature Coverage

| # | Feature | Backend | Android | Web |
|---|---|---|---|---|
| 1 | Consumer profile setup & edit | `POST /auth/role`, `PUT /auth/profile`, `GET /auth/me` | `RoleSelectionScreen`, `ProfileScreen` | `RoleSelectionPage`, `SettingsPage` |
| 2 | Consumer home dashboard | `GET /consumer/dashboard` | `ConsumerHomeScreen` | `DashboardPage` |
| 3 | My Products & management | `GET/POST/PUT/DELETE /consumer/products` | `MyProductsScreen` | `ProductsPage` |
| 4 | Product details & editing | `GET/PUT/DELETE /consumer/products/{id}` | `ProductDetailScreen`, `ProductFormScreen` | `ProductForm` |
| 5 | Camera barcode scanning | `GET /consumer/barcode/{barcode}` | `BarcodeScannerScreen` (CameraX + ML Kit) | `BarcodeModal` (`BarcodeDetector` + manual fallback) |
| 6 | Expiry calendar | `GET /consumer/calendar?year=&month=` | `ExpiryCalendarScreen` | `CalendarPage` |
| 7 | Expiry reminders & notifications | `GET/PUT /notifications*` | `NotificationsScreen`, `ProfileScreen` | `NotificationsPage`, `SettingsPage` |
| 8 | Near-expiry deal discovery | `GET /deals`, `GET /deals/{id}`, `POST /orders` | `DiscoverDealsScreen`, `DealDetailScreen` | `DiscoverPage` |
| 9 | Favorites & saved deals | `GET /consumer/favorites`, `POST /consumer/favorites/{id}` | `FavoritesScreen`, `ConsumerOrdersScreen` | `DiscoverPage` (Saved & Reservations tabs) |
| 10 | Consumer analytics | `GET /consumer/analytics` | `ConsumerAnalyticsScreen` | `AnalyticsPage` |
| 11 | Settings & account management | `PUT /auth/profile`, `PUT /notifications/preferences`, `POST /auth/logout` | `ProfileScreen` (profile, theme, push, reminder days, sign out) | `SettingsPage` (profile, theme, push, reminder days, sign out) |

## Real-Time Synchronization

- Endpoint: `WS /api/v1/ws/consumer?token=<access_token>` (`backend/app/api/v1/ws.py`)
- Broadcaster: `backend/app/core/realtime.py` emits `products_changed`, `favorites_changed`, and `profile_changed` events to all active Android and Web sockets for the same user.
- Android client: `ConsumerSyncManager` (`android/app/src/main/java/com/expiryx/data/remote/ConsumerSyncManager.kt`)
- Web client: `createSyncSocket` (`web/src/api.ts`)

## Local Setup (For Verification)

### Backend
```bash
cd backend
alembic upgrade head
uvicorn app.main:app --reload
```

### Web
```bash
cd web
cp .env.example .env
npm install
npm run dev
```

### Android
Open `android/` in Android Studio or build via Gradle as usual. Ensure `EXPIRYX_DEV_BASE_URL` points to your running FastAPI backend (`http://10.0.2.2:8000/api/v1/` on the Android emulator).

## Seller-Readiness Preserved
- `UserRole.SELLER` and `UserRole.ADMIN` remain intact in PostgreSQL enums and JWT claims.
- `SellerProfile`, `SellerVerification`, inventory, batch, and deal tables/routes remain untouched.
- No Seller UI screens were added or modified in this phase.
