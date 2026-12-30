# ExpiryX — API Documentation

- **Production Base URL:** `https://expiryx-api.onrender.com/api/v1/`
- **WebSocket Base URL:** `wss://expiryx-api.onrender.com/api/v1/`
- **Auth:** `Authorization: Bearer <access_token>` (HS256 JWT)

---

## System
| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health` | Service & DB liveness (`https://expiryx-api.onrender.com/health`) |
| `GET` | `/health/db` | PostgreSQL dialect, latency, table count, server version |

## Authentication & Profiles
- `POST /auth/register`, `POST /auth/login`, `POST /auth/google`, `POST /auth/firebase`, `POST /auth/role`
- `POST /auth/refresh`, `POST /auth/logout`, `GET /auth/me`, `PUT /auth/profile`, `PUT /auth/fcm-token`
- `POST /auth/verify-email`, `POST /auth/resend-otp`, `POST /auth/forgot-password`, `POST /auth/reset-password`
- `GET /auth/state`, `GET /profiles`, `POST /profiles`, `PUT /profiles/{id}`, `POST /profiles/{id}/switch`, `DELETE /profiles/{id}`

## Consumer
- `GET /consumer/dashboard`, `GET /consumer/analytics`, `GET /analytics`
- `GET /consumer/products`, `POST /consumer/products`, `GET /consumer/products/{id}`, `PUT /consumer/products/{id}`, `DELETE /consumer/products/{id}`
- `GET /consumer/products/check-duplicate`, `GET /consumer/barcode/{barcode}`
- `GET /consumer/favorites`, `POST /consumer/favorites/{dealId}`, `DELETE /consumer/favorites/{dealId}`
- `GET /consumer/recommendations`, `GET /consumer/preferences`, `PUT /consumer/preferences`, `GET /consumer/recently-viewed`

## Marketplace, Deals & Orders
- `GET /products/categories`, `GET /deals`, `GET /deals/{id}`, `POST /deals/report`
- `GET /marketplace/shops`, `GET /marketplace/shops/{sellerUserId}/deals`
- `POST /orders`, `GET /orders/consumer`, `GET /orders/seller`, `GET /orders/{id}`, `PUT /orders/{id}/status`

## Seller
- `GET /seller/dashboard`, `GET /seller/profile`, `PUT /seller/profile`, `GET /seller/analytics`, `GET /seller/expiry`, `GET /seller/activity`
- `GET/POST /seller/inventory`, `GET/PUT/DELETE /seller/inventory/{id}`, `POST /seller/inventory/bulk`, `POST /seller/inventory/import-csv`
- `GET/POST /seller/batches`, `PUT /seller/batches/{id}`, `POST /seller/batches/{id}/action`
- `GET/POST /seller/deals`, `PUT/DELETE /seller/deals/{id}`, `POST /seller/deals/cleanup-expired`
- `GET /seller/intelligence/dashboard`, `GET /seller/intelligence/recommendations`, `GET /seller/intelligence/batches/{batchId}/recommendation`

## Notifications, Uploads, Privacy & Admin
- `GET /notifications`, `GET /notifications/unread-count`, `PUT /notifications/{id}/read`, `POST /notifications/read-all`, `GET/PUT /notifications/preferences`, `POST /notifications/trigger-scan` (admin)
- `POST /uploads?category=products|avatars|documents|stores` (5 MB max, PNG/JPEG/WEBP/PDF)
- `GET /account/export`, `DELETE /account`, `GET /account/sessions`, `DELETE /account/sessions/{id}`, `POST /account/sessions/revoke-all`
- `GET /admin/stats`, `GET /admin/users`, `PUT /admin/users/{id}/status`, `PUT /admin/sellers/{id}/verification`, `GET/PUT /admin/reports`, `DELETE /admin/deals/{id}`, `GET/PUT /admin/config`

## WebSockets (`wss://expiryx-api.onrender.com/api/v1`)
- `GET /ws` (authenticated via `Authorization: Bearer` header or `Sec-WebSocket-Protocol: bearer, <jwt>`)
- `GET /ws/marketplace` (public read-only sanitized deal events)
- `GET /ws/consumer`, `GET /ws/seller` (role-restricted channels)
- Heartbeat: `{"event_type":"ping"}` ↔ `{"event_type":"pong"}`
