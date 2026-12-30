# ExpiryX API Reference

Base prefix: `/api/v1` (interactive Swagger UI at `/docs`).

## Authentication
- `POST /api/v1/auth/firebase` — Verify Firebase ID token, create/retrieve unified user by `firebase_uid`, issue ExpiryX JWT access + refresh tokens. Never accepts client-supplied roles.
- `POST /api/v1/auth/google` — Legacy Google ID token verification endpoint.
- `POST /api/v1/auth/register` — Email/password registration.
- `POST /api/v1/auth/login` — Email/password login.
- `POST /api/v1/auth/refresh` — Rotate refresh token and issue new access token.
- `POST /api/v1/auth/logout` — Revoke refresh token(s).
- `GET /api/v1/auth/me` — Current authenticated user profile.

## Real-Time Sync
- `WS /api/v1/ws?token=<access_jwt>` — Authenticated WebSocket stream receiving outbox events (`event_id`, `event_type`, `entity_type`, `entity_id`, `timestamp`, `payload`). Supports `ping`/`pong`.
- `GET /api/v1/sync/events?since=<iso_timestamp>&limit=100` — Authorized catch-up events for clients reconnecting after offline periods.

## Domain Endpoints
- Consumer: `/consumer/dashboard`, `/consumer/products`, `/consumer/barcode/{barcode}`, `/consumer/analytics`, `/consumer/favorites`
- Seller: `/seller/dashboard`, `/seller/inventory`, `/seller/batches`, `/seller/expiry`, `/seller/deals`, `/seller/analytics`
- Deals & Orders: `/deals`, `/orders`
- Notifications: `/notifications`, `/notifications/read-all`, `/notifications/preferences`
- Admin: `/admin/stats`, `/admin/users`, `/admin/sellers/{id}/verification`, `/admin/reports`
