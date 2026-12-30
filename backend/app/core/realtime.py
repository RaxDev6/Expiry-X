"""Unified authenticated WebSocket hub, versioned event schemas, and transactional outbox dispatcher."""
import asyncio
from collections import OrderedDict, defaultdict
from dataclasses import dataclass, field
from datetime import datetime, timezone
import json
import logging
import threading
import time
from typing import Any
import uuid

from fastapi import WebSocket
from sqlalchemy import event as sa_event, select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.database import SessionLocal
from app.models.sync import SyncOutboxEvent
from app.utils.time import utc_now

logger = logging.getLogger(__name__)

# Versioned real-time event protocol
EVENT_SCHEMA_VERSION = 1

# Canonical Phase 9 domain event types
EVENT_INVENTORY_CREATED = "inventory.created"
EVENT_INVENTORY_UPDATED = "inventory.updated"
EVENT_INVENTORY_DELETED = "inventory.deleted"
EVENT_BATCH_CREATED = "batch.created"
EVENT_BATCH_UPDATED = "batch.updated"
EVENT_DEAL_CREATED = "deal.created"
EVENT_DEAL_UPDATED = "deal.updated"
EVENT_DEAL_DELETED = "deal.deleted"
EVENT_ORDER_CREATED = "order.created"
EVENT_ORDER_UPDATED = "order.updated"
EVENT_PRODUCT_EXPIRY_UPDATED = "product.expiry.updated"
EVENT_PROFILE_UPDATED = "profile.updated"
EVENT_NOTIFICATION_CREATED = "notification.created"

# Control event types
EVENT_CONNECTION_READY = "connection.ready"
EVENT_PING = "ping"
EVENT_PONG = "pong"
EVENT_ERROR = "error"

# Public marketplace channel may ONLY receive non-sensitive public deal events
PUBLIC_MARKETPLACE_EVENTS = frozenset(
    {
        EVENT_DEAL_CREATED,
        EVENT_DEAL_UPDATED,
        EVENT_DEAL_DELETED,
    }
)

# Role-restricted events (defense-in-depth authorization check on dispatch)
SELLER_ONLY_EVENTS = frozenset(
    {
        EVENT_INVENTORY_CREATED,
        EVENT_INVENTORY_UPDATED,
        EVENT_INVENTORY_DELETED,
        EVENT_BATCH_CREATED,
        EVENT_BATCH_UPDATED,
    }
)

# Sensitive keys that must never leave the backend over WebSocket
_SENSITIVE_KEYS = frozenset(
    {
        "password",
        "password_hash",
        "hashed_password",
        "access_token",
        "refresh_token",
        "id_token",
        "token",
        "fcm_token",
        "secret",
        "jwt_secret_key",
        "database_url",
        "database_url_unpooled",
        "api_key",
        "authorization",
        "cookie",
        "set_cookie",
        "verification_document_url",
        "purchase_price",
        "minimum_selling_price",
        "contact_email",
        "contact_phone",
        "phone",
    }
)

_PENDING_EVENTS_KEY = "_expiryx_pending_sync_events"


def sanitize_event_payload(data: Any) -> Any:
    """Recursively strip sensitive credentials, tokens, and private fields from event payloads."""
    if isinstance(data, dict):
        cleaned: dict[str, Any] = {}
        for key, value in data.items():
            if str(key).lower() in _SENSITIVE_KEYS:
                continue
            cleaned[key] = sanitize_event_payload(value)
        return cleaned
    if isinstance(data, list):
        return [sanitize_event_payload(item) for item in data]
    if isinstance(data, tuple):
        return [sanitize_event_payload(item) for item in data]
    return data


def build_event_envelope(
    *,
    event_type: str,
    entity_type: str,
    entity_id: str | None = None,
    scope: str = "user",
    payload: dict[str, Any] | None = None,
    event_id: str | None = None,
    sequence: int | None = None,
    timestamp: str | None = None,
) -> dict[str, Any]:
    """Build a consistent versioned JSON envelope for WebSocket delivery."""
    safe_payload = sanitize_event_payload(payload or {})
    ts = timestamp or datetime.now(timezone.utc).isoformat()
    eid = event_id or str(uuid.uuid4())
    envelope: dict[str, Any] = {
        "version": EVENT_SCHEMA_VERSION,
        "event_id": eid,
        "event_type": event_type,
        # Mirror under "event" for compatibility with existing clients/tests.
        "event": event_type,
        "entity_type": entity_type,
        "entity_id": entity_id,
        "scope": scope,
        "sequence": sequence if sequence is not None else 0,
        "timestamp": ts,
        "payload": safe_payload,
    }
    return envelope


def normalize_legacy_event_type(event_type: str) -> str:
    """Map legacy underscore event names to canonical Phase 9 dotted event names."""
    mapping = {
        "deal_created": EVENT_DEAL_CREATED,
        "deal_updated": EVENT_DEAL_UPDATED,
        "deal_stock_changed": EVENT_DEAL_UPDATED,
        "deal_deactivated": EVENT_DEAL_UPDATED,
        "deal_deleted": EVENT_DEAL_DELETED,
        "order_created": EVENT_ORDER_CREATED,
        "order_updated": EVENT_ORDER_UPDATED,
        "consumer_product_created": EVENT_PRODUCT_EXPIRY_UPDATED,
        "consumer_product_updated": EVENT_PRODUCT_EXPIRY_UPDATED,
        "consumer_product_deleted": EVENT_PRODUCT_EXPIRY_UPDATED,
        "consumer_product.created": EVENT_PRODUCT_EXPIRY_UPDATED,
        "consumer_product.updated": EVENT_PRODUCT_EXPIRY_UPDATED,
        "consumer_product.deleted": EVENT_PRODUCT_EXPIRY_UPDATED,
        "intelligence_refreshed": EVENT_BATCH_UPDATED,
    }
    return mapping.get(event_type, event_type)


@dataclass(eq=False)
class ConnectionRecord:
    websocket: WebSocket
    user_id: str | None
    role: str | None
    channel: str
    connection_id: str = field(default_factory=lambda: str(uuid.uuid4()))
    device_id: str | None = None
    connected_at: float = field(default_factory=time.monotonic)
    last_seen: float = field(default_factory=time.monotonic)
    token_exp: int | None = None
    subscribed_channels: set[str] = field(default_factory=set)


class RealtimeHub:
    """Thread-safe and event-loop-safe WebSocket connection manager with role isolation."""

    def __init__(self, max_recent_ids: int = 2000) -> None:
        self._lock = threading.RLock()
        self._user_connections: dict[str, set[ConnectionRecord]] = defaultdict(set)
        self._role_connections: dict[str, set[ConnectionRecord]] = defaultdict(set)
        self._marketplace_connections: set[ConnectionRecord] = set()
        self._all_authenticated: set[ConnectionRecord] = set()
        self._loop: asyncio.AbstractEventLoop | None = None
        self._sequence: int = 0
        self._max_recent_ids = max_recent_ids
        self._recently_dispatched_ids: OrderedDict[str, float] = OrderedDict()

    def bind_loop(self, loop: asyncio.AbstractEventLoop) -> None:
        with self._lock:
            self._loop = loop

    def _capture_loop(self) -> None:
        try:
            running = asyncio.get_running_loop()
            with self._lock:
                self._loop = running
        except RuntimeError:
            pass

    def _next_sequence(self) -> int:
        with self._lock:
            self._sequence += 1
            return self._sequence

    def _mark_dispatched(self, event_id: str) -> bool:
        """Return True if event_id has not been dispatched recently, recording it."""
        if not event_id:
            return True
        with self._lock:
            if event_id in self._recently_dispatched_ids:
                return False
            self._recently_dispatched_ids[event_id] = time.monotonic()
            while len(self._recently_dispatched_ids) > self._max_recent_ids:
                self._recently_dispatched_ids.popitem(last=False)
            return True

    def was_dispatched(self, event_id: str) -> bool:
        with self._lock:
            return event_id in self._recently_dispatched_ids

    def touch(self, record: ConnectionRecord) -> None:
        record.last_seen = time.monotonic()

    def stats(self) -> dict[str, int]:
        with self._lock:
            return {
                "authenticated_connections": len(self._all_authenticated),
                "unique_users": len(self._user_connections),
                "marketplace_connections": len(self._marketplace_connections),
            }

    async def connect_user(
        self,
        websocket: WebSocket,
        *,
        user_id: str,
        role: str,
        channel: str = "unified",
        device_id: str | None = None,
        token_exp: int | None = None,
        subprotocol: str | None = None,
    ) -> ConnectionRecord | None:
        """Accept and register an authenticated user WebSocket connection."""
        self._capture_loop()
        max_conns = max(1, settings.ws_max_connections_per_user)
        with self._lock:
            existing = self._user_connections.get(user_id)
            if existing and len(existing) >= max_conns:
                logger.warning(
                    "ws_connection_limit_reached user_id=%s max=%d",
                    user_id,
                    max_conns,
                )
                return None

        if subprotocol:
            await websocket.accept(subprotocol=subprotocol)
        else:
            await websocket.accept()
        default_subs = {"marketplace", "profile", "notifications"}
        if role == "consumer":
            default_subs.update({"consumer", "orders", "deals"})
        elif role == "seller":
            default_subs.update({"seller", "inventory", "batches", "deals", "orders"})
        elif role == "admin":
            default_subs.update({"admin", "marketplace", "orders", "deals"})

        record = ConnectionRecord(
            websocket=websocket,
            user_id=user_id,
            role=role,
            channel=channel,
            device_id=device_id,
            token_exp=token_exp,
            subscribed_channels=default_subs,
        )
        with self._lock:
            self._user_connections[user_id].add(record)
            self._role_connections[role].add(record)
            self._all_authenticated.add(record)
        logger.info(
            "ws_connected user_id=%s role=%s channel=%s conn_id=%s",
            user_id,
            role,
            channel,
            record.connection_id,
        )
        return record

    async def connect_marketplace(self, websocket: WebSocket) -> ConnectionRecord:
        """Accept and register a read-only public marketplace WebSocket connection."""
        self._capture_loop()
        await websocket.accept()
        record = ConnectionRecord(
            websocket=websocket,
            user_id=None,
            role=None,
            channel="marketplace",
            subscribed_channels={"marketplace", "deals"},
        )
        with self._lock:
            self._marketplace_connections.add(record)
        return record

    def disconnect_record(self, record: ConnectionRecord | None) -> None:
        if record is None:
            return
        with self._lock:
            if record.user_id is not None:
                bucket = self._user_connections.get(record.user_id)
                if bucket:
                    bucket.discard(record)
                    if not bucket:
                        self._user_connections.pop(record.user_id, None)
            if record.role is not None:
                role_bucket = self._role_connections.get(record.role)
                if role_bucket:
                    role_bucket.discard(record)
                    if not role_bucket:
                        self._role_connections.pop(record.role, None)
            self._all_authenticated.discard(record)
            self._marketplace_connections.discard(record)

    def _select_targets(
        self,
        *,
        event_type: str,
        scope: str,
        target_user_id: str | None = None,
        target_role: str | None = None,
    ) -> list[ConnectionRecord]:
        with self._lock:
            if scope == "user":
                if not target_user_id:
                    return []
                candidates = list(self._user_connections.get(target_user_id, set()))
                if target_role:
                    candidates = [c for c in candidates if c.role == target_role or c.role == "admin"]
                if event_type in SELLER_ONLY_EVENTS:
                    candidates = [c for c in candidates if c.role in ("seller", "admin")]
                return candidates

            if scope == "role":
                if not target_role:
                    return []
                return list(self._role_connections.get(target_role, set()))

            if scope == "marketplace":
                # Strict allowlist: never leak non-deal events onto marketplace stream.
                if event_type not in PUBLIC_MARKETPLACE_EVENTS:
                    logger.warning(
                        "ws_blocked_non_public_marketplace_event event_type=%s",
                        event_type,
                    )
                    return []
                seen: set[int] = set()
                targets: list[ConnectionRecord] = []
                for rec in self._marketplace_connections:
                    if id(rec) not in seen:
                        seen.add(id(rec))
                        targets.append(rec)
                for rec in self._all_authenticated:
                    if "marketplace" in rec.subscribed_channels or "deals" in rec.subscribed_channels:
                        if id(rec) not in seen:
                            seen.add(id(rec))
                            targets.append(rec)
                return targets

            if scope == "broadcast":
                # Authenticated-only broadcast; public marketplace still restricted to allowlist.
                if event_type in SELLER_ONLY_EVENTS:
                    return []
                targets = list(self._all_authenticated)
                if event_type in PUBLIC_MARKETPLACE_EVENTS:
                    targets.extend(self._marketplace_connections)
                return targets

            return []

    async def _send_to_records(self, targets: list[ConnectionRecord], message: str) -> None:
        dead: list[ConnectionRecord] = []
        for rec in targets:
            try:
                await rec.websocket.send_text(message)
            except Exception:
                dead.append(rec)
        for rec in dead:
            self.disconnect_record(rec)

    async def publish_event_async(
        self,
        *,
        event_type: str,
        entity_type: str,
        entity_id: str | None = None,
        scope: str = "user",
        target_user_id: str | None = None,
        target_role: str | None = None,
        payload: dict[str, Any] | None = None,
        event_id: str | None = None,
        timestamp: str | None = None,
        deduplicate: bool = True,
    ) -> bool:
        canonical_type = normalize_legacy_event_type(event_type)
        eid = event_id or str(uuid.uuid4())
        if deduplicate and not self._mark_dispatched(eid):
            return False

        targets = self._select_targets(
            event_type=canonical_type,
            scope=scope,
            target_user_id=target_user_id,
            target_role=target_role,
        )
        if not targets:
            return False

        envelope = build_event_envelope(
            event_type=canonical_type,
            entity_type=entity_type,
            entity_id=entity_id,
            scope=scope,
            payload=payload,
            event_id=eid,
            sequence=self._next_sequence(),
            timestamp=timestamp,
        )
        serialized = json.dumps(envelope, default=str)
        await self._send_to_records(targets, serialized)
        return True

    def schedule_publish(
        self,
        *,
        event_type: str,
        entity_type: str,
        entity_id: str | None = None,
        scope: str = "user",
        target_user_id: str | None = None,
        target_role: str | None = None,
        payload: dict[str, Any] | None = None,
        event_id: str | None = None,
        timestamp: str | None = None,
        deduplicate: bool = True,
    ) -> None:
        """Schedule event dispatch safely from sync or async code."""
        coro = self.publish_event_async(
            event_type=event_type,
            entity_type=entity_type,
            entity_id=entity_id,
            scope=scope,
            target_user_id=target_user_id,
            target_role=target_role,
            payload=payload,
            event_id=event_id,
            timestamp=timestamp,
            deduplicate=deduplicate,
        )
        try:
            loop = asyncio.get_running_loop()
            loop.create_task(coro)
            return
        except RuntimeError:
            pass

        with self._lock:
            target_loop = self._loop
        if target_loop is not None and target_loop.is_running():
            asyncio.run_coroutine_threadsafe(coro, target_loop)
        else:
            coro.close()

    async def publish_outbox_event(self, event: SyncOutboxEvent) -> bool:
        try:
            payload = json.loads(event.payload_json) if event.payload_json else {}
        except json.JSONDecodeError:
            payload = {}

        return await self.publish_event_async(
            event_type=event.event_type,
            entity_type=event.entity_type,
            entity_id=event.entity_id,
            scope=event.scope,
            target_user_id=event.target_user_id,
            target_role=event.target_role,
            payload=payload,
            event_id=event.id,
            timestamp=event.created_at.isoformat() if event.created_at else None,
            deduplicate=True,
        )

    # Compatibility helpers matching legacy websocket.py interface
    async def broadcast_marketplace_async(self, event_type: str, payload: dict[str, Any]) -> None:
        await self.publish_event_async(
            event_type=event_type,
            entity_type="deal",
            entity_id=str(payload.get("deal_id")) if payload.get("deal_id") else None,
            scope="marketplace",
            payload=payload,
        )

    async def broadcast_user_async(
        self, user_id: str, event_type: str, payload: dict[str, Any]
    ) -> None:
        entity_id = (
            payload.get("id")
            or payload.get("order_id")
            or payload.get("product_id")
            or payload.get("batch_id")
            or payload.get("inventory_id")
            or payload.get("notification_id")
        )
        await self.publish_event_async(
            event_type=event_type,
            entity_type=normalize_legacy_event_type(event_type).split(".")[0],
            entity_id=str(entity_id) if entity_id else None,
            scope="user",
            target_user_id=user_id,
            payload=payload,
        )

    def broadcast_marketplace(self, event_type: str, payload: dict[str, Any]) -> None:
        self.schedule_publish(
            event_type=event_type,
            entity_type="deal",
            entity_id=str(payload.get("deal_id")) if payload.get("deal_id") else None,
            scope="marketplace",
            payload=payload,
        )

    def broadcast_user(self, user_id: str, event_type: str, payload: dict[str, Any]) -> None:
        entity_id = (
            payload.get("id")
            or payload.get("order_id")
            or payload.get("product_id")
            or payload.get("batch_id")
            or payload.get("inventory_id")
            or payload.get("notification_id")
        )
        self.schedule_publish(
            event_type=event_type,
            entity_type=normalize_legacy_event_type(event_type).split(".")[0],
            entity_id=str(entity_id) if entity_id else None,
            scope="user",
            target_user_id=user_id,
            payload=payload,
        )

    def is_user_connected(self, user_id: str) -> bool:
        with self._lock:
            return bool(self._user_connections.get(user_id))


hub = RealtimeHub()


def enqueue_sync_event(
    db: Session,
    *,
    event_type: str,
    entity_type: str,
    entity_id: str | None = None,
    payload: dict[str, Any] | None = None,
    scope: str = "user",
    target_user_id: str | None = None,
    target_role: str | None = None,
) -> SyncOutboxEvent:
    """Persist a sanitized sync event in the current DB transaction and dispatch ONLY after commit."""
    canonical_type = normalize_legacy_event_type(event_type)
    safe_payload = sanitize_event_payload(payload or {})
    event_id = str(uuid.uuid4())
    created_at = utc_now()

    outbox_event = SyncOutboxEvent(
        id=event_id,
        event_type=canonical_type,
        entity_type=entity_type,
        entity_id=entity_id,
        scope=scope,
        target_user_id=target_user_id,
        target_role=target_role,
        payload_json=json.dumps(safe_payload, default=str),
        published=False,
        created_at=created_at,
    )
    db.add(outbox_event)

    pending: list[dict[str, Any]] = db.info.setdefault(_PENDING_EVENTS_KEY, [])
    pending.append(
        {
            "event_id": event_id,
            "event_type": canonical_type,
            "entity_type": entity_type,
            "entity_id": entity_id,
            "scope": scope,
            "target_user_id": target_user_id,
            "target_role": target_role,
            "payload": safe_payload,
            "timestamp": created_at.isoformat(),
        }
    )
    return outbox_event


@sa_event.listens_for(Session, "after_commit")
def _dispatch_events_after_commit(session: Session) -> None:
    pending = session.info.pop(_PENDING_EVENTS_KEY, None)
    if not pending:
        return
    for item in pending:
        hub.schedule_publish(
            event_id=item["event_id"],
            event_type=item["event_type"],
            entity_type=item["entity_type"],
            entity_id=item["entity_id"],
            scope=item["scope"],
            target_user_id=item["target_user_id"],
            target_role=item["target_role"],
            payload=item["payload"],
            timestamp=item["timestamp"],
            deduplicate=True,
        )


@sa_event.listens_for(Session, "after_rollback")
def _clear_events_after_rollback(session: Session) -> None:
    session.info.pop(_PENDING_EVENTS_KEY, None)


_dispatcher_task: asyncio.Task | None = None
_stop_event: asyncio.Event | None = None


async def _outbox_loop(stop_event: asyncio.Event, interval_seconds: float) -> None:
    while not stop_event.is_set():
        try:
            db = SessionLocal()
            try:
                pending = db.scalars(
                    select(SyncOutboxEvent)
                    .where(SyncOutboxEvent.published.is_(False))
                    .order_by(SyncOutboxEvent.created_at.asc())
                    .limit(100)
                ).all()
                if pending:
                    now = utc_now()
                    for ev in pending:
                        if not hub.was_dispatched(ev.id):
                            await hub.publish_outbox_event(ev)
                        ev.published = True
                        ev.published_at = now
                    db.commit()
            finally:
                db.close()
        except Exception as exc:  # pragma: no cover
            logger.warning("Outbox dispatch error: %s", exc)

        try:
            await asyncio.wait_for(stop_event.wait(), timeout=interval_seconds)
        except asyncio.TimeoutError:
            pass


def start_outbox_dispatcher() -> None:
    global _dispatcher_task, _stop_event
    if _dispatcher_task is not None and not _dispatcher_task.done():
        return
    hub.bind_loop(asyncio.get_running_loop())
    _stop_event = asyncio.Event()
    interval = max(0.25, float(settings.ws_outbox_poll_interval_seconds))
    _dispatcher_task = asyncio.create_task(_outbox_loop(_stop_event, interval))
    logger.info("Sync outbox dispatcher started (interval=%.2fs)", interval)


async def stop_outbox_dispatcher() -> None:
    global _dispatcher_task, _stop_event
    if _stop_event is not None:
        _stop_event.set()
    if _dispatcher_task is not None:
        try:
            await asyncio.wait_for(_dispatcher_task, timeout=3.0)
        except Exception:
            _dispatcher_task.cancel()
        _dispatcher_task = None
    logger.info("Sync outbox dispatcher stopped")
