# ExpiryX — Cross-Platform Feature Parity Report

**Branch:** `fix/restore-expiryx-product-direction`  
**Date:** 2026-12-31

| Feature | Android | Website (`web/src/`) | Backend / API | Cross-Platform Sync | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Product Identity / Entry | Login: *"Track expiry dates before waste happens."* | `LandingView`: *"Track expiry dates before waste happens."* | Shared | Same brand & positioning | **Aligned** |
| Email/Password Login | Yes | Yes | `POST /auth/login` | Shared JWT accounts | **Aligned** |
| Registration & Role Select | Yes | Yes (Consumer & Seller) | `POST /auth/register` | Shared `users` + profiles | **Aligned** |
| Email OTP & Forgot Password | Yes | Yes | `/auth/verify-email`, `/forgot-password`, `/reset-password` | Shared tokens | **Aligned** |
| Firebase Google Sign-In | Yes (Credential Manager) | **Pending** (`firebase` SDK not in `web/package.json`) | `POST /auth/firebase` | Backend ready | **Partial** |
| Multi-Profile Switch / Create | Yes | Yes | `/profiles/*` | Shared `user_profiles` | **Aligned** |
| Consumer Dashboard | Yes | Yes (`consumer-home`) | `GET /consumer/dashboard` | Shared DB + WS events | **Aligned** |
| Barcode Lookup | Yes (CameraX + ML Kit + GS1) | Yes (input + `POST /recognition/barcode-lookup`) | `/recognition/barcode-lookup` | Shared catalog & duplicate check | **Aligned (manual input)** |
| Label OCR & Date Extraction | Yes (on-device ML Kit v2) | Yes (photo upload/capture → `POST /recognition/ocr`) | `/recognition/ocr` | Backend-dependent (verify Render) | **Partial** |
| My Products List & Filters | Search, category chips, list/grid | Search, status chips, refresh | `GET /consumer/products` | Shared DB + WS events | **Aligned** |
| Consumer Product Create / Edit / Delete | Yes | Yes (create modal, scan confirm, edit modal, consume, delete) | `/consumer/products/*` | Shared DB + WS events | **Aligned** |
| Expiry Calendar | Not on Android | Yes (`consumer-calendar`) | Derived from `/consumer/products` | Shared DB | **Web ahead** |
| Notifications & Preferences | Yes + Room + WorkManager push | Yes (in-app list, unread badge, prefs) | `/notifications/*` | Shared DB + WS events | **Aligned (in-app)** |
| Consumer Analytics | Yes | Yes | `GET /consumer/analytics` | Shared DB | **Aligned** |
| Seller Dashboard | Yes | Yes (`seller-dashboard`) | `GET /seller/dashboard` | Shared DB + WS events | **Aligned** |
| Seller Inventory CRUD | Yes | Yes (list, search, create, delete, detail modal) | `/seller/inventory/*` | Shared DB + WS events | **Aligned** |
| Seller Batch Management | Yes | Yes (list, create, sell 1, remove expired, offer discount) | `/seller/batches/*` | Shared DB + WS events | **Aligned** |
| Seller Expiry Buckets | Yes | Yes (`seller-expiry`: expired, today, 3d, 7d, 30d) | `GET /seller/expiry` | Shared DB + WS events | **Aligned** |
| Seller CSV Bulk Import | Yes | Yes (`seller-import` + template link) | `/seller/inventory/import-csv` | Shared DB | **Aligned** |
| Seller Activity Log | Yes | Yes (`seller-activity`) | `GET /seller/activity` | Shared DB | **Aligned** |
| Seller Profile Editor | Yes (+ logo upload) | Yes (fields edit; logo upload pending) | `/seller/profile` | Shared DB | **Partial** |
| Seller Intelligence | Yes | Yes (`seller-intel`) | `/seller/intelligence/*` | Shared DB | **Aligned** |
| Deals & Nearby Shops | Secondary tab | Secondary tab (expired blocked) | `/deals`, `/marketplace/*` | Shared DB + WS events | **Aligned** |
| Admin Dashboard & Moderation | Yes | Yes (stats, approve/reject, suspend/activate, reports) | `/admin/*` | Shared DB | **Aligned** |
| Privacy / Export / Sessions / Delete | Yes | Yes | `/account/*` | Shared DB | **Aligned** |
| Real-Time WebSocket Sync | `/ws` Bearer header | `/ws` subprotocol `bearer` (`realtime.ts`) | `ws.py` aligned with `RealtimeHub` | Code-aligned (needs live test) | **Ready to test** |
