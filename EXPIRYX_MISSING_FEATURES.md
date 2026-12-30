# ExpiryX — Remaining Missing & Incomplete Features

**Branch:** `fix/restore-expiryx-product-direction`  
**Date:** 2026-12-31

## Remaining Web Gaps (Lower Priority / Requires External Config)
1. **Firebase Google Sign-In on Web:** Requires installing `firebase` in `web/package.json` and configuring `VITE_FIREBASE_*` environment variables in Vercel and local `.env.local`. Backend helper (`api.firebaseSignIn`) and `GoogleGLogo` icon are already present.
2. **In-Browser Live Camera Barcode Scanner:** Web currently supports barcode text entry/lookup and packaging photo capture/upload (`<input type="file" capture="environment">`) for server OCR. Continuous live-video barcode decoding would require adding a library (e.g., `@zxing/browser`) or using the browser `BarcodeDetector` API where supported.
3. **Consumer & Seller Orders History UI:** Backend endpoints (`GET /orders/consumer`, `GET /orders/seller`, `PUT /orders/{id}/status`) and API client helpers (`api.getConsumerOrders`, `api.getSellerOrders`, `api.updateOrderStatus`) are wired, but dedicated Orders history tabs/modals were not added yet.
4. **Seller Inventory Edit Modal & Logo Upload:** Adding, deleting, batching, and CSV import are implemented; editing an existing inventory item's metadata (`PUT /seller/inventory/{id}`) and uploading a store logo (`POST /uploads?category=stores`) still need UI forms.
5. **Seller Deals Delete & Cleanup Buttons:** `api.deleteSellerDeal` and `api.cleanupExpiredDeals` are wired in `api.ts`, awaiting buttons in the `seller-deals` view.
6. **Consumer Product Grid/List Toggle & Category Chips:** `My Products` currently has search + expiry status FilterChips (`All`, `Fresh`, `Expiring soon`, `Today`, `Expired`). Category chips and a grid/list toggle can be added to match Android.
7. **Web Push Notifications & Offline Cache:** Web currently supports in-app alerts via REST + WebSocket (no Service Worker/Web Push or IndexedDB offline cache).

## Remaining Android / Backend / Deployment Items
1. **Deploy Feature Branch After Approval:**
   - Render (`expiryx-api.onrender.com`): deploy updated `backend/app/api/v1/ws.py` and verify `backend/app/api/v1/recognition.py` (OCR/barcode routes) is deployed and has OCR dependencies available.
   - Vercel (`expiryx-app.vercel.app`): deploy updated `web/` build (`npm install && npm run build`).
2. **Android `FIREBASE_WEB_CLIENT_ID`:** Currently blank in `android/gradle.properties`; required for Google Credential Manager sign-in on release APKs.
3. **Android Expiry Calendar (Optional):** Exists on Web (`consumer-calendar`), not currently on Android.
4. **End-to-End Runtime Testing:** Run `npm install && npm run build` in `web/`, start backend, and execute live authenticated cross-platform sync tests (Android add product → Web appears; Web edit expiry → Android updates; Seller batch update → Android updates; WebSocket push delivery).
