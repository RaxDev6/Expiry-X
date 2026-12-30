import json
import jwt
from fastapi import APIRouter, Query, WebSocket, WebSocketDisconnect

from app.core.database import SessionLocal
from app.core.realtime import ConnectionRecord, hub as realtime_hub
from app.core.security import decode_token
from app.models.enums import AccountStatus, UserRole
from app.models.user import User

router = APIRouter(prefix="/ws", tags=["Realtime WebSockets"])


def _extract_token(websocket: WebSocket, query_token: str | None) -> tuple[str | None, str | None]:
    """Return (jwt_token, negotiated_subprotocol)."""
    if query_token and query_token.strip():
        return query_token.strip(), None
    auth_header = websocket.headers.get("authorization") or websocket.headers.get("Authorization")
    if auth_header and auth_header.lower().startswith("bearer "):
        return auth_header[7:].strip() or None, None
    proto_header = websocket.headers.get("sec-websocket-protocol") or ""
    if proto_header:
        parts = [p.strip() for p in proto_header.split(",") if p.strip()]
        if len(parts) >= 2 and parts[0].lower() == "bearer":
            return parts[1], parts[0]
    return None, None


def _authenticate_user(
    token: str | None,
    allowed_roles: tuple[UserRole, ...] | None = None,
) -> tuple[str | None, str | None, int | None, int | None]:
    """Validate JWT and return (user_id, role_value, exp, close_code_on_error)."""
    if not token:
        return None, None, None, 4401
    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            return None, None, None, 4401
        exp = payload.get("exp")
    except jwt.InvalidTokenError:
        return None, None, None, 4401

    db = SessionLocal()
    try:
        user = db.get(User, user_id)
        if user is None or user.status in (AccountStatus.SUSPENDED, AccountStatus.DEACTIVATED):
            return None, None, None, 4403
        if allowed_roles is not None and user.role not in allowed_roles:
            return None, None, None, 4403
        return user.id, user.role.value, int(exp) if isinstance(exp, (int, float)) else None, None
    finally:
        db.close()


async def _run_user_socket(
    websocket: WebSocket,
    *,
    channel: str,
    query_token: str | None,
    allowed_roles: tuple[UserRole, ...] | None = None,
) -> None:
    token, subprotocol = _extract_token(websocket, query_token)
    user_id, role_value, exp, close_code = _authenticate_user(token, allowed_roles=allowed_roles)
    if close_code is not None or user_id is None or role_value is None:
        await websocket.close(code=close_code or 4401)
        return

    record: ConnectionRecord | None = await realtime_hub.connect_user(
        websocket,
        user_id=user_id,
        role=role_value,
        channel=channel,
        token_exp=exp,
        subprotocol=subprotocol,
    )
    if record is None:
        await websocket.close(code=4429)
        return

    try:
        await websocket.send_json(
            {
                "version": 1,
                "event_type": "connection.ready",
                "event": "connection.ready",
                "channel": channel,
                "role": role_value,
            }
        )
        while True:
            raw = await websocket.receive_text()
            realtime_hub.touch(record)
            text = raw.strip()
            if text.lower() == "ping":
                await websocket.send_json({"event_type": "pong", "event": "pong"})
                continue
            try:
                msg = json.loads(text)
                if isinstance(msg, dict) and (msg.get("event_type") == "ping" or msg.get("event") == "ping"):
                    await websocket.send_json({"event_type": "pong", "event": "pong"})
            except json.JSONDecodeError:
                pass
    except WebSocketDisconnect:
        pass
    except Exception:
        pass
    finally:
        realtime_hub.disconnect_record(record)


@router.websocket("")
async def unified_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    """Unified authenticated WebSocket channel (used by Android Bearer header & Web clients)."""
    await _run_user_socket(websocket, channel="unified", query_token=token, allowed_roles=None)


@router.websocket("/marketplace")
async def marketplace_ws(websocket: WebSocket) -> None:
    """Read-only public marketplace feed for non-sensitive deal events."""
    record: ConnectionRecord = await realtime_hub.connect_marketplace(websocket)
    try:
        await websocket.send_json(
            {
                "version": 1,
                "event_type": "connection.ready",
                "event": "connected",
                "channel": "marketplace",
            }
        )
        while True:
            msg = await websocket.receive_text()
            realtime_hub.touch(record)
            if msg.strip().lower() == "ping":
                await websocket.send_json({"event_type": "pong", "event": "pong"})
    except WebSocketDisconnect:
        pass
    except Exception:
        pass
    finally:
        realtime_hub.disconnect_record(record)


@router.websocket("/consumer")
async def consumer_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    """Authenticated consumer channel for real-time product, deal, and notification sync."""
    await _run_user_socket(
        websocket,
        channel="consumer",
        query_token=token,
        allowed_roles=(UserRole.CONSUMER,),
    )


@router.websocket("/seller")
async def seller_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    """Authenticated seller channel for inventory, batch, order, and alert sync."""
    await _run_user_socket(
        websocket,
        channel="seller",
        query_token=token,
        allowed_roles=(UserRole.SELLER,),
    )
