"""Authenticated real-time WebSocket endpoints with role isolation and heartbeat."""
import asyncio
from datetime import datetime, timezone
import json
import logging
import time
from typing import Any

import jwt
from fastapi import APIRouter, Query, WebSocket, WebSocketDisconnect
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.database import get_db
from app.core.exceptions import AppException
from app.core.firebase import verify_firebase_id_token
from app.core.realtime import (
    EVENT_CONNECTION_READY,
    EVENT_ERROR,
    EVENT_PING,
    EVENT_PONG,
    EVENT_SCHEMA_VERSION,
    ConnectionRecord,
    hub,
)
from app.core.security import decode_token
from app.models.enums import AccountStatus, UserRole
from app.models.user import User

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/ws", tags=["Realtime WebSockets"])


def _extract_token(websocket: WebSocket, query_token: str | None) -> tuple[str | None, str | None]:
    """Extract auth token from Authorization header, Sec-WebSocket-Protocol, or query param."""
    auth_header = websocket.headers.get("authorization")
    if auth_header and auth_header.lower().startswith("bearer "):
        tok = auth_header[7:].strip()
        if tok:
            return tok, None

    proto_header = websocket.headers.get("sec-websocket-protocol")
    if proto_header:
        parts = [p.strip() for p in proto_header.split(",") if p.strip()]
        if len(parts) >= 2 and parts[0].lower() == "bearer":
            return parts[1], "bearer"

    if query_token and query_token.strip():
        return query_token.strip(), None

    return None, None


def _open_ws_db(websocket: WebSocket) -> tuple[Any, Session]:
    """Resolve DB session honoring FastAPI dependency overrides for testing."""
    dep = websocket.app.dependency_overrides.get(get_db, get_db)
    gen = dep()
    return gen, next(gen)


def _close_ws_db(gen: Any) -> None:
    try:
        next(gen)
    except StopIteration:
        pass
    except Exception:
        pass


def _authenticate_token(
    websocket: WebSocket,
    token: str | None,
    allowed_roles: set[UserRole] | None = None,
) -> tuple[str, str, int | None] | tuple[None, None, int]:
    """Validate backend JWT or Firebase ID token and verify account/role authorization.

    Returns (user_id, role_value, token_exp) on success, or (None, None, ws_close_code) on failure.
    """
    if not token:
        return None, None, 4401

    user_id: str | None = None
    token_role: str | None = None
    token_exp: int | None = None
    firebase_uid: str | None = None
    firebase_email: str | None = None

    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        token_role = payload.get("role")
        raw_exp = payload.get("exp")
        token_exp = int(raw_exp) if raw_exp is not None else None
        if not user_id:
            return None, None, 4401
    except jwt.InvalidTokenError:
        # Fallback: accept verified Firebase ID tokens when configured.
        try:
            claims = verify_firebase_id_token(token)
        except (AppException, ValueError):
            return None, None, 4401
        if not claims:
            return None, None, 4401
        firebase_uid = (claims.get("uid") or "").strip() or None
        firebase_email = (claims.get("email") or "").strip().lower() or None

    gen, db = _open_ws_db(websocket)
    try:
        user: User | None = None
        if user_id:
            user = db.get(User, user_id)
        elif firebase_uid:
            user = db.scalar(select(User).where(User.firebase_uid == firebase_uid))
            if user is None and firebase_email:
                user = db.scalar(select(User).where(User.email == firebase_email))

        if user is None:
            return None, None, 4401
        if user.status in (AccountStatus.SUSPENDED, AccountStatus.DEACTIVATED):
            return None, None, 4403
        # Reject JWT if its claimed role no longer matches the persisted user role.
        if token_role is not None and user.role.value != token_role:
            return None, None, 4403
        if allowed_roles is not None and user.role not in allowed_roles:
            return None, None, 4403
        return user.id, user.role.value, token_exp
    finally:
        _close_ws_db(gen)


def _allowed_channels_for_role(role: str | None) -> set[str]:
    if role == UserRole.SELLER.value:
        return {"marketplace", "deals", "seller", "inventory", "batches", "orders", "profile", "notifications"}
    if role == UserRole.CONSUMER.value:
        return {"marketplace", "deals", "consumer", "orders", "profile", "notifications"}
    if role == UserRole.ADMIN.value:
        return {"marketplace", "deals", "admin", "orders", "profile", "notifications"}
    return {"marketplace", "deals"}


async def _send_welcome(record: ConnectionRecord, channel: str) -> None:
    payload = {
        "version": EVENT_SCHEMA_VERSION,
        "event": EVENT_CONNECTION_READY,
        "event_type": EVENT_CONNECTION_READY,
        "channel": channel,
        "connection_id": record.connection_id,
        "role": record.role,
        "user_id": record.user_id,
        "heartbeat_interval_seconds": settings.ws_heartbeat_interval_seconds,
        "timestamp": datetime.now(timezone.utc).isoformat(),
    }
    await record.websocket.send_json(payload)


async def _handle_client_message(record: ConnectionRecord, raw: str) -> None:
    hub.touch(record)
    stripped = raw.strip()
    if not stripped:
        return
    lower = stripped.lower()
    if lower == "ping":
        await record.websocket.send_json(
            {
                "version": EVENT_SCHEMA_VERSION,
                "event": EVENT_PONG,
                "event_type": EVENT_PONG,
                "timestamp": datetime.now(timezone.utc).isoformat(),
            }
        )
        return
    if lower == "pong":
        return

    try:
        data = json.loads(stripped)
    except json.JSONDecodeError:
        return
    if not isinstance(data, dict):
        return

    msg_type = str(data.get("event_type") or data.get("type") or data.get("event") or "").lower()
    if msg_type == EVENT_PING:
        await record.websocket.send_json(
            {
                "version": EVENT_SCHEMA_VERSION,
                "event": EVENT_PONG,
                "event_type": EVENT_PONG,
                "timestamp": datetime.now(timezone.utc).isoformat(),
            }
        )
    elif msg_type == EVENT_PONG:
        return
    elif msg_type == "subscribe":
        requested = data.get("channels")
        if isinstance(requested, list):
            allowed = _allowed_channels_for_role(record.role)
            accepted: list[str] = []
            denied: list[str] = []
            for ch in requested:
                ch_name = str(ch).strip().lower()
                if ch_name in allowed:
                    accepted.append(ch_name)
                else:
                    denied.append(ch_name)
            if denied:
                await record.websocket.send_json(
                    {
                        "version": EVENT_SCHEMA_VERSION,
                        "event": EVENT_ERROR,
                        "event_type": EVENT_ERROR,
                        "code": "FORBIDDEN_CHANNEL",
                        "message": "One or more requested channels are not permitted for your role",
                        "denied": denied,
                        "timestamp": datetime.now(timezone.utc).isoformat(),
                    }
                )
            elif accepted:
                record.subscribed_channels = set(accepted)
                await record.websocket.send_json(
                    {
                        "version": EVENT_SCHEMA_VERSION,
                        "event": "subscribed",
                        "event_type": "subscribed",
                        "channels": sorted(record.subscribed_channels),
                        "timestamp": datetime.now(timezone.utc).isoformat(),
                    }
                )


async def _run_connection_loop(record: ConnectionRecord) -> None:
    heartbeat_interval = max(1, int(settings.ws_heartbeat_interval_seconds))
    heartbeat_timeout = max(heartbeat_interval * 2, int(settings.ws_heartbeat_timeout_seconds))
    try:
        while True:
            # Close connection if JWT has expired during a long-lived session.
            if record.token_exp is not None and int(time.time()) >= record.token_exp:
                await record.websocket.close(code=4401)
                return
            try:
                msg = await asyncio.wait_for(
                    record.websocket.receive_text(),
                    timeout=heartbeat_interval,
                )
                await _handle_client_message(record, msg)
            except asyncio.TimeoutError:
                idle_seconds = time.monotonic() - record.last_seen
                if idle_seconds > heartbeat_timeout:
                    logger.info("ws_heartbeat_timeout conn_id=%s", record.connection_id)
                    await record.websocket.close(code=1001)
                    return
                await record.websocket.send_json(
                    {
                        "version": EVENT_SCHEMA_VERSION,
                        "event": EVENT_PING,
                        "event_type": EVENT_PING,
                        "timestamp": datetime.now(timezone.utc).isoformat(),
                    }
                )
    except WebSocketDisconnect:
        pass
    except Exception as exc:
        logger.debug("ws_connection_error conn_id=%s err=%s", record.connection_id, exc)
    finally:
        hub.disconnect_record(record)


@router.websocket("")
async def unified_sync_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
    device_id: str | None = Query(default=None),
) -> None:
    """Unified authenticated WebSocket channel for consumer, seller, and admin sync."""
    raw_token, subproto = _extract_token(websocket, token)
    user_id, role, token_exp = _authenticate_token(websocket, raw_token)
    if user_id is None or role is None:
        await websocket.close(code=token_exp)  # token_exp carries close code on auth failure
        return

    record = await hub.connect_user(
        websocket,
        user_id=user_id,
        role=role,
        channel="unified",
        device_id=(device_id or "").strip()[:80] or None,
        token_exp=token_exp,
        subprotocol=subproto,
    )
    if record is None:
        await websocket.close(code=4429)
        return

    try:
        await _send_welcome(record, "unified")
    except Exception:
        hub.disconnect_record(record)
        return
    await _run_connection_loop(record)


@router.websocket("/marketplace")
async def marketplace_ws(websocket: WebSocket) -> None:
    """Public read-only real-time feed for sanitized deal creation, updates, and deletions."""
    record = await hub.connect_marketplace(websocket)
    try:
        await _send_welcome(record, "marketplace")
    except Exception:
        hub.disconnect_record(record)
        return
    await _run_connection_loop(record)


@router.websocket("/consumer")
async def consumer_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
    device_id: str | None = Query(default=None),
) -> None:
    """Authenticated consumer channel for real-time product, deal, order, and notification sync."""
    raw_token, subproto = _extract_token(websocket, token)
    user_id, role, token_exp = _authenticate_token(
        websocket,
        raw_token,
        allowed_roles={UserRole.CONSUMER},
    )
    if user_id is None or role is None:
        await websocket.close(code=token_exp)
        return

    record = await hub.connect_user(
        websocket,
        user_id=user_id,
        role=role,
        channel="consumer",
        device_id=(device_id or "").strip()[:80] or None,
        token_exp=token_exp,
        subprotocol=subproto,
    )
    if record is None:
        await websocket.close(code=4429)
        return

    try:
        await _send_welcome(record, "consumer")
    except Exception:
        hub.disconnect_record(record)
        return
    await _run_connection_loop(record)


@router.websocket("/seller")
async def seller_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
    device_id: str | None = Query(default=None),
) -> None:
    """Authenticated seller channel for inventory, batches, deals, orders, and alerts."""
    raw_token, subproto = _extract_token(websocket, token)
    user_id, role, token_exp = _authenticate_token(
        websocket,
        raw_token,
        allowed_roles={UserRole.SELLER},
    )
    if user_id is None or role is None:
        await websocket.close(code=token_exp)
        return

    record = await hub.connect_user(
        websocket,
        user_id=user_id,
        role=role,
        channel="seller",
        device_id=(device_id or "").strip()[:80] or None,
        token_exp=token_exp,
        subprotocol=subproto,
    )
    if record is None:
        await websocket.close(code=4429)
        return

    try:
        await _send_welcome(record, "seller")
    except Exception:
        hub.disconnect_record(record)
        return
    await _run_connection_loop(record)
