# Phase 14 — Bug Fixing & Performance Optimization Report

**Date:** 2026-12-31

---

## 1. Android Optimizations & Cleanup
- **Removed unused legacy `RealtimeSocketClient.kt`** (0 call sites; used `?token=` query string). All real-time sync uses [RealtimeSyncClient.kt](../../android/app/src/main/java/com/expiryx/core/RealtimeSyncClient.kt) with `Authorization: Bearer` header, deduplication, and `ON_START`/`ON_STOP` lifecycle awareness.
- **Recomposition & scrolling**: Verified `LazyColumn` lists across `ConsumerScreens.kt`, `DiscoverScreens.kt`, `AdminDashboardScreen.kt`, and `ProfileSelectorScreen.kt` use stable `key = { it.id }` lambdas.

## 2. Website (`web/`) Optimizations & Design Parity
- **Bundle size**: `tsc && vite build` produces a lean 241.50 kB JS bundle (`68.44 kB` gzipped) and 26.86 kB CSS (`4.92 kB` gzipped) in `777ms`.
- **Image loading**: Verified `<img loading="lazy" decoding="async">` across product/deal cards in [App.tsx](../../web/src/App.tsx).
- **Design parity**: Preserved ExpiryX `#134E4A` teal palette, card spacing, status pills, and responsive layout without redesigning.

## 3. Backend Optimizations & Cleanup
- **Eliminated N+1 queries** in [notification_service.py](../../backend/app/services/notification_service.py): added `selectinload(InventoryBatch.inventory)` and `selectinload(Deal.batch)` in `run_expiry_notification_scan`.
- **Removed unused duplicate `backend/app/core/firebase_auth.py`**: All Firebase token verification now routes through [firebase.py](../../backend/app/core/firebase.py).
- **Connection pooling**: Verified [database.py](../../backend/app/core/database.py) uses `pool_pre_ping=True`, `pool_size=5`, `max_overflow=10`, `pool_recycle=300` for Neon PostgreSQL.
- **Composite indexes**: Verified Phase 7 composite indexes (`0004_phase7_performance_indexes.py`) exist on `orders`, `inventory_activity_logs`, `consumer_products`, `deals`, and `refresh_tokens`.

## 4. Verification Results
- Backend `pytest -q`: **58 passed, 0 failed** (24.71s).
- Web `npm.cmd run build` (`tsc && vite build`): **Passed** (777ms).
