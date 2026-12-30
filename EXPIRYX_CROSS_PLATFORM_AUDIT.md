# EXPIRYX — Cross-Platform Feature Verification Audit

**Audit Date:** 2026-12-31  
**Scope:** Android (`android/`), Local Website (`web/src/`), Live Production Website (`https://expiryx-app.vercel.app`), Backend (`backend/`), Live Production API (`https://expiryx-api.onrender.com`), Neon PostgreSQL Models.  
**Mode:** **AUDIT ONLY** — No existing Android, website, backend, or database files were modified.

---

## Executive Summary

1. **Product Identity Drift Confirmed:**
   - The **original Android application** is clearly an **expiry tracking and batch inventory management platform** first, with deals/discounts as a supplementary waste-reduction module.
   - The **live production website** (`https://expiryx-app.vercel.app`) opens directly onto **`Smart Deals` ("Near-expiry offers synced from active inventory")** with only **`Discover`** and **`Shops`** navigation items on mobile and no visible sign of expiry tracking, barcode scanning, OCR, personal inventory, reminders, or seller batch management.
2. **Deployment Lag Between Local `web/src/` and Production:**
   - Local `web/src/App.tsx` (updated in Phase 8.1) now includes `consumer-home`, `consumer-products`, `consumer-calendar`, `seller-dashboard`, `seller-inventory`, `admin-dashboard`, and `notifications`, **but those views have not been deployed** to `https://expiryx-app.vercel.app`.
   - Even locally, the website still **defaults unauthenticated visitors to `Smart Deals`** instead of an ExpiryX login/overview experience.
3. **Critical Cross-Platform Synchronization Bug Discovered:**
   - There is a **real mismatch between `backend/app/core/realtime.py`, `backend/app/api/v1/ws.py`, Android `RealtimeSyncClient.kt`, and Web `web/src/App.tsx`** (detailed in Section 9). Live cross-device WebSocket sync cannot be considered working until these four files are aligned.
4. **Major Functional Gaps on Website:**
   - No **Google/Firebase Sign-In**, no **registration**, no **email OTP verification**, no **forgot/reset password**, and no **role onboarding**.
   - No **barcode scanning**, no **OCR / image expiry extraction**, and no **scan confirmation** — even though the backend already provides `/api/v1/recognition/ocr`, `/api/v1/recognition/parse-text`, and `/api/v1/recognition/barcode-lookup`.
   - No **consumer product edit/detail screen**, and no **seller inventory CRUD, batch management, expiry buckets, CSV bulk import, activity log, orders, business profile edit, or store logo upload**.
   - No **admin moderation actions** (seller approve/reject, user suspend/activate, report dismiss/remove deal).

---

## 1. Original Android Feature Inventory (Source of Truth)

Verified directly from `android/app/src/main/java/com/expiryx/`:

### Navigation & Entry Point (`ExpiryXNavigation.kt`)
- **Unauthenticated start destination:** `LoginScreen` (*"Track expiry dates before waste happens. Sign in securely with your Google account."*).
- **Consumer bottom tabs (5):** `Home` | `Products` | `Discover` | `Alerts` | `Profile`.
- **Seller bottom tabs (5):** `Dashboard` | `Inventory` | `Expiry` | `Deals` | `Profile`.
- **Admin:** `AdminDashboardScreen`.

### Implemented Android Features
- **Authentication & Multi-Profile:**
  - Google Sign-In via Android Credential Manager + Firebase Auth (`POST /auth/firebase` & `POST /auth/google`).
  - Email/password login fallback, Consumer/Seller registration (`RoleSelectionScreen`, `AccountOnboardingScreen`), OTP email verification, forgot/reset password.
  - Multi-profile selector & creation (`ProfileSelectorScreen`, `AddProfileScreen`).
- **Offline-First Camera Scanner (`scanner/` & `ui/scanner/`):**
  - CameraX live preview with tap-to-focus, pinch-to-zoom, torch, still `ImageCapture`, and gallery Photo Picker (`ExpiryXScannerScreen.kt`).
  - Bundled ML Kit Barcode Scanning (EAN-13, EAN-8, UPC, QR, DataMatrix, Code128/39, ITF) + GS1 expiry extraction (`BarcodeValidator.kt`).
  - Bundled ML Kit Text Recognition v2 with Indian date parser (`IndianDateParser.kt`), strict `MFG`/`PKD` vs `EXP`/`USE BY`/`BEST BEFORE` separation (`LabelTextExtractor.kt`, `ExpiryDateExtractor.kt`).
  - `DuplicateScanGuard.kt` + `ScanConfirmationScreen.kt` with confidence badges, unlabeled-date tap chips, raw OCR viewer, M3 date picker, duplicate warning banner, and barcode catalog lookup.
- **Consumer:**
  - `ConsumerHomeScreen`: Greeting, `Tracked` / `Expiring soon` / `Expired` KPIs, upcoming reminders list, recently added products, FAB add, barcode scan, analytics shortcut.
  - `MyProductsScreen`: Search, category FilterChips, list/grid view toggle, add/scan shortcuts.
  - `ProductFormScreen`: Create & edit (name, brand, category, purchase date, expiry date, quantity, unit, storage location, estimated value, barcode, notes).
  - `ProductDetailScreen`: Full metadata, image, edit, delete, mark as consumed, mark as expired/discarded.
  - `ConsumerAnalyticsScreen`: 30d/90d/all-time filters, waste-reduction progress bar, money saved, estimated wastage, category & monthly trend bar charts.
  - `DiscoverDealsScreen` (secondary 3rd tab): Deals, For You, Nearby Shops, location dialog, preferences, favorites, pickup reservations (`Order`).
- **Seller:**
  - `SellerDashboardScreen`: Verification badge, Products/Total qty/Expiring batches/Expired/Active deals/Low stock/Inventory value/Unread alerts, quick actions (`Scan`, `CSV`, `Log`), recently added inventory, recent activity.
  - `SellerInventoryScreen` + `AddInventoryScreen` + `EditInventoryScreen` + `InventoryDetailScreen` + `AddBatchScreen`.
  - Batch actions: `sold`, `damaged`, `removed_expired`, `restock` (multiple independent batches per item, never overwriting older batch expiry dates).
  - `ExpiryManagementScreen`: Buckets (`Expired`, `Expiring today`, `Within 3 days`, `Within 7 days`, `Within 30 days`) with remove expired / damaged / create deal actions.
  - `BulkImportScreen`: CSV file import (`/seller/inventory/import-csv`) + multi-row manual quick entry (`/seller/inventory/bulk`).
  - `SellerActivityScreen`: Stock movement audit history.
  - `SellerIntelligenceScreen`: At-risk value, potential recovery, smart discount recommendations, near-expiry/expired reports, offer performance, waste stats, stock movement.
  - `SellerDealsScreen` + `CreateDealScreen`: Status filters, enable/disable, delete, cleanup expired deals.
  - `SellerOrdersScreen`: View/update pickup reservations.
  - `SellerProfileScreen`: Business details edit, shop logo upload (`/uploads?category=stores`), links to bulk import, activity log, notifications, appearance, sign out.
- **Notifications & Offline Caching:**
  - `NotificationsScreen`: List, mark read, mark all read.
  - `NotificationPreference` toggles in `ProfileScreen` & `SellerProfileScreen`.
  - Room local database (`ExpiryXDatabase.kt` v2): `cached_consumer_products`, `cached_deals`, `cached_notifications`, `cached_inventory`.
  - WorkManager (`ExpirySyncWorker.kt`) for background notification polling and local OS notifications with deep links.
- **Admin:**
  - `AdminDashboardScreen`: Stats, accounts list, seller Approve/Reject, user Suspend/Activate, listing report Dismiss/Remove deal.
- **Privacy & Account Management:**
  - Data export (`GET /account/export`), active session list, revoke all sessions, delete account permanently (`DELETE /account`).

---

## 2. Website Feature Inventory

### A. Live Production Website (`https://expiryx-app.vercel.app`) — *Verified via Browser*
- **Framework deployed:** Vite React SPA (`/assets/index-pMJYUbBD.js`, `/assets/index-ZirXDFIN.css`), HTTP `200`.
- **Backend URL called:** `https://expiryx-api.onrender.com/api/v1` (confirmed HTTP `200` on `/products/categories`, `/deals`, and `/marketplace/shops`).
- **Console / HTTP errors:** None observed.
- **Current live UI:**
  - Opens directly to `<h1>Smart Deals</h1>` (*"Near-expiry offers synced from active inventory"*).
  - Unauthenticated navigation shows only **Smart Deals** & **Nearby Shops** (desktop sidebar) / **Discover** & **Shops** (mobile bottom bar).
  - Categories (`Food`, `Beverages`, `Medicines`, `Cosmetics`, `Personal care`, `Household`, `Other`) load dynamically from live API.
  - Active deals (`GET /api/v1/deals`) and participating shops (`GET /api/v1/marketplace/shops?radius_km=10`) returned empty lists (0 records currently in prod DB).
  - **Sign in modal:** Email + Password only (`"Sign in with email"` / `"Cancel"`). **No Google Sign-In, no Register, no Forgot Password.**
  - Sync badge displays `"Live sync"` (green dot) on desktop.
  - Theme toggle (`Switch to light mode`) works cleanly.
- **Not verified end-to-end on live site:** Authenticated consumer/seller/admin flows were not executed on production to keep the audit strictly read-only.

### B. Local Website Source (`web/src/`) — *Phase 8.1*
- Single clean **Vite + React 18 + TypeScript** app (`web/src/App.tsx`, `api.ts`, `types.ts`, `styles.css`, `productImages.ts`, `components/Icons.tsx`, `components/ErrorBoundary.tsx`). Redundant Next.js files were removed in Phase 8.1.
- **Android-matched design tokens** (`#134E4A` / `#5EC2B2`, `#F6F7F6` / `#0F1312`, Compose typography, M3 shapes, flat `elevation: 0` cards).
- **Views present locally (not yet deployed):** `consumer-home`, `consumer-products` (list/add/filter/consume/delete only — no edit form), `consumer-calendar`, `deals`, `shops`, `for-you`, `saved`, `seller-dashboard` (read-only), `seller-inventory` (read-only list/search), `seller-intel`, `seller-deals`, `admin-dashboard` (read-only), `notifications`, `analytics`, `privacy`.
- **Missing locally:** Google/Firebase Sign-In, registration, password reset, OTP verify, barcode scanner, OCR image upload, product detail/edit screen, seller inventory CRUD, batch CRUD, expiry buckets, CSV import, activity log, seller orders, seller profile edit, admin moderation actions.

---

## 3. Backend Feature Inventory (`https://expiryx-api.onrender.com`)

### Live Production Verification (Read-Only)
- `GET /health` -> `200 OK`: `{"status":"ok","database":"connected","service":"ExpiryX API","environment":"production"}`
- `GET /api/v1/products/categories` -> `200 OK` (7 categories returned)
- `GET /api/v1/deals` -> `200 OK` (0 active deals)
- `GET /openapi.json` -> `404 Not Found` (correctly disabled when `APP_ENV=production` per `backend/app/main.py`).

### Registered FastAPI Routers (`backend/app/api/v1/router.py`)
1. `auth.py` (`/auth/*`) — register, login, google, firebase, role, refresh, logout, me, profile, verify-email, resend-otp, forgot-password, reset-password, fcm-token.
2. `profiles.py` (`/auth/state`, `/profiles/*`) — multi-profile CRUD & switch.
3. `consumers.py` (`/consumer/*`) — profile, dashboard, products CRUD, check-duplicate, barcode lookup, analytics, favorites.
4. `sellers.py` (`/seller/*`, `/sellers/*`) — profile, dashboard, expiry buckets, analytics, barcode lookup, activity log, participating shops.
5. `inventory.py` (`/seller/inventory/*`) — CRUD, CSV template, bulk create, CSV import.
6. `batches.py` (`/seller/batches/*`) — list, create, update, action (`sold`, `damaged`, `removed_expired`, `restock`).
7. `deals.py` (`/deals/*`, `/seller/deals/*`) — discover, detail, report, seller CRUD, cleanup-expired.
8. `marketplace.py` (`/marketplace/*`, `/consumer/*`) — nearby shops, shop deals, recommendations, preferences, recently viewed.
9. `intelligence.py` (`/intelligence/*`, `/seller/intelligence/*`, `/admin/intelligence/*`) — shelf-life policies, dashboard, recommendations, near-expiry/expired reports, offer performance, waste stats, stock movement.
10. `orders.py` (`/orders/*`) — create, consumer list, seller list, detail, status update.
11. `notifications.py` (`/notifications/*`) — list, unread-count, mark read, read-all, preferences.
12. `analytics.py` (`/analytics`) — role-dispatched analytics.
13. `privacy.py` (`/account/*`, `/admin/diagnostics`) — export, delete, sessions, revoke, diagnostics.
14. `admin.py` (`/admin/*`) — stats, users, status, seller verification, categories, reports, remove deal, app config.
15. `products.py` (`/products/categories`) — active categories.
16. `uploads.py` (`/uploads`) — validated image/doc uploads (`products`, `avatars`, `documents`, `stores`).
17. `recognition.py` (`/recognition/*`) — **server-side OCR (`POST /ocr`), text parsing (`POST /parse-text`), unified barcode lookup (`POST /barcode-lookup`)** (added locally; check if deployed to Render).
18. `ws.py` (`/ws/*`) — **see Section 9 for critical mismatch**.

---

## 4. Database Schema Mapping (Neon PostgreSQL)

Verified from `backend/app/models/*.py`:

| Domain | Tables | Key Relationships & Purpose |
| :--- | :--- | :--- |
| **Users & Auth** | `users`, `user_profiles`, `consumer_profiles`, `seller_profiles`, `seller_businesses`, `admin_profiles`, `seller_verifications`, `refresh_tokens`, `verification_tokens` | Single `User` identity (`firebase_uid`/`google_sub`) owns multiple `UserProfile`s (Consumer/Seller). Rotating `RefreshToken`s. |
| **Catalog** | `product_categories`, `products`, `shelf_life_policies` | Canonical products (unique barcode) reusable across consumer & seller lookups; per-category expiry risk/discount rules. |
| **Consumer** | `consumer_products`, `notification_preferences`, `consumer_preferences`, `recently_viewed_deals`, `favorites`, `saved_products`, `user_preferences` | Household tracked items (`expiry_date`, `quantity`, `barcode`, `storage_location`, `outcome`). |
| **Seller** | `inventory`, `inventory_batches`, `inventory_activity_logs`, `deals`, `orders` | Multi-batch inventory (`batch_number`, `manufacturing_date`, `expiry_date`, `quantity`, `stock_status`). Deals linked to specific batches. |
| **Unified Expiry** | `expiry_records` | Normalized expiry tracking record linked to `consumer_product_id` or `inventory_batch_id`. |
| **Realtime Sync** | `sync_outbox_events` | Transactional outbox persisted on DB write and dispatched after commit. |
| **System & Audit** | `notifications`, `product_reports`, `activity_logs`, `app_configs`, `audit_logs` | Deduplicated alerts (`dedupe_key`), moderation reports, immutable audit trail. |

---

## 5. Android vs. Website Feature Comparison Matrix

| # | Feature | Android | Website (Local `web/src/` / Live Prod) | Backend/API | DB | Cross-Platform Sync | Status | Required Correction |
| :- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Email/Password Login | Full | Local & Live: Modal | Full | `users` | Token-based | **Fully implemented** | Add inline errors & loading spinner. |
| 2 | Firebase Google Sign-In | Full (Credential Mgr) | **Missing** (`firebase` not installed) | Full (`/auth/firebase`) | `users.firebase_uid` | Shared account | **Missing** (Web) | Install `firebase` JS SDK, add `VITE_FIREBASE_*`, wire Google button. |
| 3 | User Registration & Role Select | Full (`RoleSelection`, `AccountOnboarding`) | **Missing** | Full (`/auth/register`, `/auth/role`) | `users`, profiles | Shared account | **Missing** (Web) | Add Register + Role Selection flow to Web auth. |
| 4 | Email OTP & Forgot Password | Full | **Missing** | Full | `verification_tokens` | N/A | **Missing** (Web) | Add Reset Password / Verify Email views. |
| 5 | Multi-Profile Switch / Create | Full | Local & Live: Modal | Full (`/profiles`) | `user_profiles` | Shared account | **Fully implemented** | Keep parity; fix live deploy. |
| 6 | Consumer Dashboard | Full (`ConsumerHomeScreen`) | Local: Implemented / **Live: Missing** | Full (`/consumer/dashboard`) | `consumer_products` | REST works; WS mismatched | **Partially implemented** | Deploy local view + make default post-login home. |
| 7 | Barcode Scanning | Full (CameraX + ML Kit + GS1) | **Missing** | Full (`/recognition/barcode-lookup`, `/consumer/barcode/{code}`) | `products`, history | Shared lookup | **Missing** (Web) | Add web barcode input + optional camera/image scan (e.g., `BarcodeDetector` / ZXing). |
| 8 | OCR & Expiry-Date Extraction | Full (ML Kit v2 + Indian dates) | **Missing** | Full (`/recognition/ocr`, `/recognition/parse-text`) | `products` | Backend-ready | **Missing** (Web) | Add image upload calling `POST /api/v1/recognition/ocr` with confirmation form. |
| 9 | Consumer Product Inventory List | Full (Search, Category chips, Grid/List) | Local: Search + Status chips / **Live: Missing** | Full (`/consumer/products`) | `consumer_products` | REST only | **Partially implemented** | Add category chips & grid/list toggle; deploy. |
| 10 | Consumer Product Create | Full (`ProductFormScreen`) | Local: Basic modal (name, exp, qty, storage) / **Live: Missing** | Full | `consumer_products` | REST only | **Partially implemented** | Add brand, category, purchase date, unit, barcode, value, notes. |
| 11 | Consumer Product Edit / Detail | Full (`ProductDetailScreen`) | **Missing** (can only consume/delete) | Full (`PUT /consumer/products/{id}`) | `consumer_products` | REST only | **Missing** (Web) | Add Product Detail & Edit modal/view on Web. |
| 12 | Expiry Calendar | **Missing on Android** (uses list/reminders) | Local: Implemented / **Live: Missing** | Full (client-side over `/consumer/products`) | `consumer_products` | REST only | **Partially implemented** | Deploy Web calendar; optionally add to Android later. |
| 13 | Expiry Reminders / Notifications | Full + Room + WorkManager push | Local: In-app list + prefs / **Live: Missing** | Full (`/notifications/*`) | `notifications`, `notification_preferences` | REST works; WS broken | **Partially implemented** | Deploy Web alerts + fix WebSocket push. |
| 14 | Consumer Analytics | Full (bar charts, ranges) | Local: Implemented / **Live: Missing** | Full (`/consumer/analytics`) | `consumer_products`, `orders` | REST only | **Partially implemented** | Deploy. |
| 15 | Seller Dashboard | Full + quick actions | Local: Read-only KPIs / **Live: Missing** | Full (`/seller/dashboard`) | `inventory`, `inventory_batches` | REST only | **Partially implemented** | Add quick actions (`Add Inventory`, `Import CSV`, `Expiry`). |
| 16 | Seller Inventory CRUD | Full (Add, Edit, Delete, Search, Filter) | Local: Read-only list / **Live: Missing** | Full (`/seller/inventory/*`) | `inventory` | REST only | **Partially implemented** | Add Create, Edit, Delete inventory forms on Web. |
| 17 | Seller Batch Management | Full (`AddBatchScreen`, actions) | **Missing** | Full (`/seller/batches/*`) | `inventory_batches` | REST only | **Missing** (Web) | Add Inventory Detail + Add Batch + Sell/Damage/Remove Expired/Restock actions. |
| 18 | Seller Expiry Monitoring Buckets | Full (`ExpiryManagementScreen`) | **Missing** | Full (`/seller/expiry`) | `inventory_batches` | REST only | **Missing** (Web) | Add Expiry buckets tab matching Android. |
| 19 | Seller CSV Bulk Import | Full (`BulkImportScreen`) | **Missing** | Full (`/seller/inventory/import-csv`, `/bulk`) | `inventory`, `inventory_batches` | REST only | **Missing** (Web) | Add CSV upload + template download on Web. |
| 20 | Seller Activity Log | Full (`SellerActivityScreen`) | **Missing** | Full (`/seller/activity`) | `inventory_activity_logs` | REST only | **Missing** (Web) | Add stock movement history view on Web. |
| 21 | Seller Profile & Logo Upload | Full (`SellerProfileScreen`) | **Missing** | Full (`/seller/profile`, `/uploads`) | `seller_profiles`, `seller_businesses` | REST only | **Missing** (Web) | Add business profile editor & logo upload. |
| 22 | Seller Intelligence & Recommendations | Full (`SellerIntelligenceScreen`) | Local & Live (post-login): Implemented | Full (`/seller/intelligence/*`) | `inventory_batches`, `deals` | REST only | **Fully implemented** | Keep secondary to core inventory/expiry. |
| 23 | Seller Deals CRUD | Full (`SellerDealsScreen`, `CreateDealScreen`) | Local: List + Enable/Disable / Missing Delete & Cleanup | Full (`/seller/deals/*`) | `deals` | REST only | **Partially implemented** | Add Delete & Cleanup expired deals. |
| 24 | Consumer Deals & Nearby Shops | Full (3rd tab) | Local & Live (1st default tab!) | Full (`/deals`, `/marketplace/*`) | `deals`, `seller_profiles` | REST only | **Fully implemented** | **Demote from default homepage** to supporting tab. |
| 25 | Consumer Orders / Reservations | Full (`ConsumerOrdersScreen`, `SellerOrdersScreen`) | Create only (no list/history) | Full (`/orders/*`) | `orders` | REST only | **Partially implemented** | Add Orders list & seller status update UI. |
| 26 | Admin Dashboard & Moderation | Full (verify, suspend, reports) | Local: Read-only stats/tables / **Live: Missing** | Full (`/admin/*`) | All | REST only | **Partially implemented** | Add Approve/Reject, Suspend/Activate, Dismiss/Remove actions. |
| 27 | Privacy / Export / Delete / Sessions | Full | Local & Live: Implemented | Full (`/account/*`) | `users`, `refresh_tokens` | Shared account | **Fully implemented** | Keep parity. |
| 28 | Real-Time WebSocket Sync | Connects to `/ws` (Bearer header) | Connects to `/ws/marketplace`, `/ws/consumer`, `/ws/seller` | `ws.py` mismatches `realtime.py` | `sync_outbox_events` | **Broken / Mismatched** | **Broken** | Unify `ws.py` + `RealtimeSyncClient.kt` + `web/src/App.tsx` (see Section 9). |
| 29 | Offline Caching | Room DB v2 (4 tables) | Not applicable (web online-first) | N/A | N/A | N/A | **Not applicable** | Optional PWA cache later. |

---

## 6. Missing Website Functionality (Summary)
1. **Auth:** Firebase Google Sign-In, registration, role onboarding, OTP verification, forgot/reset password.
2. **Core Expiry Scanning:** Barcode lookup/scanning, image OCR upload (`POST /api/v1/recognition/ocr`), expiry date confirmation screen.
3. **Consumer Inventory Depth:** Product detail & edit form, category filter chips, grid/list toggle, orders history.
4. **Seller Core Operations:** Add/Edit/Delete inventory, Add/Edit/Action batches, Expiry buckets view, CSV bulk import, stock movement activity log, seller orders management, business profile editing & logo upload, deal delete/cleanup.
5. **Admin Actions:** Approve/reject sellers, suspend/activate users, dismiss reports / remove deals.
6. **Production Deployment:** Phase 8.1 local `web/src/` changes are not yet deployed to Vercel.

---

## 7. Missing Android Functionality (Summary)
1. **Expiry Calendar view** (exists locally in `web/src/` only; Android uses list + upcoming reminders).
2. **`android/gradle.properties`:** `FIREBASE_WEB_CLIENT_ID=` is blank (required for Google Credential Manager release sign-in).
3. **`android/app/build.gradle.kts`:** Fallback `prodBaseUrl` is `https://api.expiryx.app/api/v1/` (overridden by `gradle.properties` to `https://expiryx-api.onrender.com/api/v1/`, so fallback should be updated only when approved).

---

## 8. Broken or Incomplete Features

1. **WebSocket Hub / Router Mismatch (HIGH):**
   - `backend/app/core/realtime.py` exports `hub` (`RealtimeHub`) with:
     - `async def connect_user(websocket, *, user_id, role, ...)` -> returns `ConnectionRecord`
     - `def disconnect_record(record)`
     - **No** `disconnect_marketplace` or `disconnect_user` methods exist.
   - `backend/app/api/v1/ws.py` calls:
     - `realtime_hub.connect_user(user_id, websocket)` (wrong arg order/names)
     - `realtime_hub.disconnect_marketplace(websocket)` (does not exist)
     - `realtime_hub.disconnect_user(user_id, websocket)` (does not exist)
   - `ws.py` also lacks a `/ws` endpoint, which **Android** `RealtimeSyncClient.kt` expects (`"$wsBase/ws"` with `Authorization: Bearer <token>`).
   - **Web** `web/src/App.tsx` checks for underscore event names (`deal_created`, `order_created`, `intelligence_refreshed`), while `realtime.py` normalizes and emits dotted event names (`deal.created`, `order.created`, `batch.updated`).
2. **Untested Live Workflows:** Because this was a read-only audit, authenticated end-to-end CRUD and real-time push between Android and Web were **not** executed against production data.

---

## 9. Cross-Platform Synchronization Assessment

- **REST API Persistence:** **Verified by architecture** — Both Android (`https://expiryx-api.onrender.com/api/v1/`) and Web (`https://expiryx-api.onrender.com/api/v1`) share the exact same FastAPI backend and Neon PostgreSQL database. Any product/inventory/batch/deal/notification saved via REST on one platform will appear on the other upon refresh/fetch.
- **Live Real-Time Push (WebSocket):** **BROKEN by code mismatch** (see Section 8). Fixing `ws.py` + event names in `web/src/App.tsx` will enable reliable live sync on both platforms without changing the database schema.
- **Status of Local Uncommitted Recognition Routes:** `backend/app/api/v1/recognition.py` and Android `RecognitionRepository.kt` are currently untracked/modified locally in git — verify deployment to Render before relying on `/api/v1/recognition/*` from the website.

---

## 10. Product Identity & Scope Assessment

| Dimension | Android App | Live Website (`expiryx-app.vercel.app`) | Drift Verdict |
| :--- | :--- | :--- | :--- |
| **First screen** | Login: *"Track expiry dates before waste happens."* | `Smart Deals`: *"Near-expiry offers synced from active inventory"* | **HIGH DRIFT** — Looks like a discount marketplace. |
| **Primary Nav** | Consumer: Home, Products, Discover, Alerts, Profile. Seller: Dashboard, Inventory, Expiry, Deals, Profile. | Unauth: Discover, Shops. (Local adds Home, Products, Calendar, Dashboard, Inventory.) | **HIGH DRIFT (Live) / MEDIUM (Local)** |
| **Main CTA** | Add product / Scan barcode / Sign in with Google | Search near-expiry deals / Sign in | **HIGH DRIFT** |
| **Core Workflow** | Scan → Extract dates → Track → Alert → Manage batches → (Optional) discount | Browse deals → Reserve | **HIGH DRIFT** |

**Conclusion:** The live website has drifted into presenting ExpiryX as a **discount deals marketplace** instead of a **smart product expiry tracking and inventory management platform**. Deals must remain a **supporting waste-reduction module** (3rd tab for consumers, 4th tab for sellers).

---

## 11. Evidence

- **Live Website Screenshot (verified by host):**  
  `C:/Users/shreyas/.gemini/antigravity/brain/f2574e53-93f8-4485-ab1a-27669df66ecf/browser_evidence/63b914e0-9929-4f82-87c1-506d9e188e17/final_step_14.png`
- **Live Backend Probe:**
  - `GET https://expiryx-api.onrender.com/health` → `200 OK`, `database: "connected"`, `environment: "production"`
  - `GET https://expiryx-api.onrender.com/api/v1/products/categories` → `200 OK` (7 categories)
  - `GET https://expiryx-api.onrender.com/api/v1/deals` → `200 OK` (`total: 0`)
- **Live Website Network Requests Observed:**
  - `GET https://expiryx-api.onrender.com/api/v1/products/categories` → `200 OK`
  - `GET https://expiryx-api.onrender.com/api/v1/deals?sort_by=discount` → `200 OK`
  - `GET https://expiryx-api.onrender.com/api/v1/marketplace/shops?radius_km=10` → `200 OK`

---

## 12. Verified Facts vs. Assumptions / Untested

- **Verified Facts:** All Android screens/models/APIs read from source; all local Vite files read from source; all backend routers/models read from source; live website visually inspected in browser; live `/health`, `/categories`, `/deals`, `/shops` verified HTTP `200`.
- **Untested (Read-Only Restriction):** Authenticated consumer/seller/admin login on production, live CRUD round-trip between Android device and website, live WebSocket frames on Render, Render deployment status of untracked `recognition.py`.

---

## 13. Prioritized Implementation Roadmap (Awaiting Approval)

### P0 — Critical Fixes & Product Identity
1. **Fix WebSocket sync mismatch:** Align `backend/app/api/v1/ws.py` with `RealtimeHub` in `backend/app/core/realtime.py`, add unified `/ws` endpoint for Android Bearer auth, and update `web/src/App.tsx` to listen for canonical dotted event names (`deal.created`, `deal.updated`, `order.created`, `product.expiry.updated`, `inventory.*`, `batch.*`, `notification.created`).
2. **Restore ExpiryX homepage identity on Web:** Make unauthenticated landing/entry centered on **Expiry Tracking & Inventory Management** (matching Android `LoginScreen`/`OnboardingScreen`) with **Sign in / Create Account** and subtle secondary link to Browse Near-Expiry Deals.
3. **Add complete Web Auth:** Firebase Google Sign-In, email registration, role selection (`Consumer` / `Seller`), OTP email verification, and forgot/reset password.

### P1 — Core Feature Parity (Consumer & Seller)
4. **Consumer product detail & edit form** on Web (full fields matching Android `ProductFormScreen` & `ProductDetailScreen`).
5. **Web OCR & Barcode scanning flow:** Image upload/capture calling `POST /api/v1/recognition/ocr` + barcode input calling `POST /api/v1/recognition/barcode-lookup` + scan confirmation form (ensuring `recognition.py` is deployed on Render).
6. **Seller core inventory & batch operations on Web:** Create/Edit/Delete inventory, Inventory Detail with Batches list, Add Batch, Batch actions (`sold`, `damaged`, `removed_expired`, `restock`), Expiry Management buckets (`Expired`, `Today`, `3d`, `7d`, `30d`).
7. **Seller CSV Bulk Import & Activity Log** on Web.

### P2 — Operational Completeness
8. **Orders history & status updates** for both Consumer and Seller on Web.
9. **Seller business profile edit & store logo upload** on Web.
10. **Admin moderation actions** (Approve/Reject seller, Suspend/Activate user, Dismiss/Remove reported deal) on Web.
11. **Deploy updated `web/` to Vercel** and verify `FIREBASE_WEB_CLIENT_ID` on Android.

---

**STOP:** No code, backend, database, or deployment changes have been made. Please review and approve which priorities you want implemented next.
