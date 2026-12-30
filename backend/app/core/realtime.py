"""Authenticated WebSocket hub and transactional outbox event dispatcher."""
import asyncio
from collections import defaultdict
import json
import logging
from typing import Any

from fastapi import WebSocket
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.database import SessionLocal
from app.models.sync import SyncOutboxEvent
from app.utils.time import utc_now

logger = logging.getLogger(__name__)


class RealtimeHub:
    """In-memory WebSocket connection registry partitioned by user_id and role."""

    def __init__(self) -> None:
        self._user_sockets: dict[str, set[WebSocket]] = defaultdict(set)
        self._role_sockets: dict[str, set[WebSocket]] = defaultdict(set)
        self._all_sockets: set[WebSocket] = set()
        self._lock = asyncio.Lock()

    async def connect(self, websocket: WebSocket, user_id: str, role: str) -> None:
        await websocket.accept()
        async with self._lock:
            self._user_sockets[user_id].add(websocket)
            self._role_sockets[role].add(websocket)
            self._all_sockets.add(websocket)
        logger.info("ws_connected user_id=%s role=%s", user_id, role)

    async def disconnect(self, websocket: WebSocket, user_id: str, role: str) -> None:
        async with self._lock:
            self._user_sockets[user_id].discard(websocket)
            if not self._user_sockets[user_id]:
                self._user_sockets.pop(user_id, None)
            self._role_sockets[role].discard(websocket)
            if not self._role_sockets[role]:
                self._role_sockets.pop(role, None)
            self._all_sockets.discard(websocket)

    async def _send_to(self, targets: list[WebSocket], message: dict[str, Any]) -> None:
        dead: list[WebSocket] = []
        for ws in targets:
            try:
                await ws.send_json(message)
            except Exception:
                dead.append(ws)
        if dead:
            async with self._lock:
                for ws in dead:
                    self._all_sockets.discard(ws)
                    for bucket in list(self._user_sockets.values()):
                        bucket.discard(ws)
                    for bucket in list(self._role_sockets.values()):
                        bucket.discard(ws)

    async def publish_outbox_event(self, event: SyncOutboxEvent) -> None:
        try:
            payload = json.loads(event.payload_json) if event.payload_json else {}
        except json.JSONDecodeError:
            payload = {}

        message = {
            "event_id": event.id,
            "event_type": event.event_type,
            "entity_type": event.entity_type,
            "entity_id": event.entity_id,
            "scope": event.scope,
            "timestamp": event.created_at.isoformat(),
            "payload": payload,
        }

        async with self._lock:
            if event.scope == "user" and event.target_user_id:
                targets = list(self._user_sockets.get(event.target_user_id, set()))
            elif event.scope == "role" and event.target_role:
                targets = list(self._role_sockets.get(event.target_role, set()))
            elif event.scope == "broadcast":
                targets = list(self._all_sockets)
            else:
                targets = []

        if targets:
            await self._send_to(targets, message)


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
    """Record a sync event in the same database transaction as the domain write."""
    event = SyncOutboxEvent(
        event_type=event_type,
        entity_type=entity_type,
        entity_id=entity_id,
        scope=scope,
        target_user_id=target_user_id,
        target_role=target_role,
        payload_json=json.dumps(payload or {}, default=str),
    )
    db.add(event)
    return event


_dispatcher_task: asyncio.Task | None = None
_stop_event: asyncio.Event | None = None


async def _outbox_loop(stop_event: asyncio.Event, interval_seconds: float = 0.5) -> None:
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
    _stop_event = asyncio.Event()
    _dispatcher_task = asyncio.create_task(_outbox_loop(_stop_event))
    logger.info("Sync outbox dispatcher started")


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
