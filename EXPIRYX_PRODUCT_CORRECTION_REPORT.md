# ExpiryX — Product Correction Report

**Branch:** `fix/restore-expiryx-product-direction` (`master` preserved, not merged, not deployed)  
**Date:** 2026-12-31

## 1. What Was Corrected

### A. Restored Original Product Identity on Website (`web/src/`)
- **Homepage / Unauthenticated Entry:** Replaced the default `Smart Deals` marketplace landing view with [LandingView.tsx](file:///c:/projects/expiry%20x/web/src/components/LandingView.tsx) mirroring Android's `OnboardingScreen` / `LoginScreen`: *"Track expiry dates before waste happens."*
- **Primary Calls to Action:** `Create account` and `Sign in`, plus core capability cards (`Barcode & OCR scanning`, `Expiry tracking & calendar`, `Automated reminders`, `Batch inventory management`) and the existing Android APK download card. Deals are demoted to a subtle secondary link (`Browse near-expiry deals (secondary)`).
- **Consumer Navigation Priority:**
  - Desktop/Sidebar: `Home`, `Scan Product`, `My Products`, `Expiry Calendar`, `Alerts`, `Analytics`, then secondary `Near-Expiry Deals`, `Nearby Shops`, `Saved`, `Profile & Settings`.
  - Mobile Bottom Bar: `Home`, `Products`, `Scan`, `Alerts`, `Profile`.
- **Seller Navigation Priority:**
  - Desktop/Sidebar: `Dashboard`, `Inventory`, `Expiry Monitor`, `Scan Product`, `CSV Import`, `Activity Log`, then secondary `Deals (Optional)`, `Intelligence`, `Analytics`, `Alerts`, `Profile & Settings`.
  - Mobile Bottom Bar: `Dashboard`, `Inventory`, `Expiry`, `Scan`, `Profile`.
- **Expired-Item Safety Guard:** `handleCreateDealFromBatch()` explicitly blocks expired batches (`expiry_status === "expired"` or `days_until_expiry < 0`) from being opened as discount listings, matching Android and backend validation.

### B. Restored Missing Core Expiry-Management & Operational Workflows
- **Web Authentication Modal** ([App.tsx](file:///c:/projects/expiry%20x/web/src/App.tsx)): Added `Create account` (Consumer or Seller role), `Verify email` (OTP), and `Forgot password` / `Reset password` alongside email/password sign-in.
- **Product Scanning & OCR** ([ScanProductView.tsx](file:///c:/projects/expiry%20x/web/src/components/ScanProductView.tsx)): Added barcode lookup (`POST /api/v1/recognition/barcode-lookup`) and label photo upload/camera capture (`POST /api/v1/recognition/ocr`) with confidence pills, warnings, unlabeled-date chips, raw OCR viewer, and editable confirmation form for both Consumer and Seller modes.
- **Consumer Product Editing:** Added `Edit product` modal on `My Products` updating `name`, `brand`, `expiry_date`, `quantity`, `unit`, `storage_location`, `barcode`, and `notes` via `PUT /api/v1/consumer/products/{id}`.
- **Seller Core Operations** ([SellerOperationsView.tsx](file:///c:/projects/expiry%20x/web/src/components/SellerOperationsView.tsx)):
  - Add inventory item modal (`POST /api/v1/seller/inventory`) & delete inventory item (`DELETE /api/v1/seller/inventory/{id}`).
  - Inventory detail & batch manager modal (`InventoryDetailModal`): view expiry-ordered batches, add new batch (`POST /api/v1/seller/batches`) without overwriting older batches, `Sell 1`, `Remove expired`, and `Offer discount` (eligible batches only).
  - Expiry Monitoring Buckets (`SellerExpiryBucketsView`): `Expired — Do not sell`, `Expiring today`, `Within 3 days`, `Within 7 days`, `Within 30 days`.
  - CSV Bulk Import (`SellerBulkImportView`): upload CSV (`POST /api/v1/seller/inventory/import-csv`) + template download link.
  - Stock Movement Activity Log (`SellerActivityView`).
  - Seller Business Profile Editor (`SellerProfileEditor`) inside `Profile & Settings`.
- **Admin Moderation Actions:** Added `Approve` / `Reject` pending sellers, `Suspend` / `Activate` users, and `Dismiss` / `Remove deal` listing reports in `Admin Dashboard`.

### C. Minimal Necessary Backend Fix (WebSocket Sync Alignment)
- Updated [ws.py](file:///c:/projects/expiry%20x/backend/app/api/v1/ws.py) to match `RealtimeHub` in [realtime.py](file:///c:/projects/expiry%20x/backend/app/core/realtime.py):
  - Added unified `/api/v1/ws` endpoint supporting **Authorization Bearer header** (Android), **`Sec-WebSocket-Protocol: bearer, <token>`** (Web `realtime.ts`), and query `?token=` fallback.
  - Kept `/ws/marketplace`, `/ws/consumer`, and `/ws/seller` working with proper `connect_user(...)` and `disconnect_record(...)` signatures and `connection.ready` / `pong` frames.
- No database schema changes, no migrations, no destructive operations, and no existing REST endpoints removed.

## 2. Preserved Functionality
- Existing Android application (`android/`): untouched.
- Existing backend REST APIs and Neon PostgreSQL schema: untouched.
- Existing authentication, JWT refresh, multi-profile switching, privacy export/delete/sessions, theme modes (`system`/`light`/`dark`), Android-matched design tokens, `AndroidDownloadButton`, deals/shops/favorites/reservations, and `SellerIntelligence` analytics: all preserved.

## 3. Files Changed / Added on Feature Branch
- Modified: `backend/app/api/v1/ws.py`
- Modified: `web/src/types.ts`, `web/src/api.ts`, `web/src/styles.css`, `web/src/components/Icons.tsx`, `web/src/App.tsx`
- Added: `web/src/components/LandingView.tsx`, `web/src/components/ScanProductView.tsx`, `web/src/components/SellerOperationsView.tsx`
- Reports added: `EXPIRYX_PRODUCT_CORRECTION_REPORT.md`, `EXPIRYX_FEATURE_PARITY_REPORT.md`, `EXPIRYX_MISSING_FEATURES.md`

## 4. Verification Status
- **Performed (Static):** Brace-balance check passed across all 15 files under `web/src/` (`api.ts`, `App.tsx`, `githubRelease.ts`, `main.tsx`, `productImages.ts`, `realtime.ts`, `styles.css`, `types.ts`, `vite-env.d.ts`, `AndroidDownloadButton.tsx`, `ErrorBoundary.tsx`, `Icons.tsx`, `LandingView.tsx`, `ScanProductView.tsx`, `SellerOperationsView.tsx`). Git branch verified as `fix/restore-expiryx-product-direction`.
- **Not Executed (per development rule — code changes only, no builds/tests/deploys):**
  - `npm install`, `tsc`, and `vite build` inside `web/` (note `web/node_modules` is not installed).
  - `pytest` / live authenticated backend WebSocket tests.
  - Android build / APK generation.
  - Vercel or Render deployment.
