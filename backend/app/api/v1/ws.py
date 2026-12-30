import jwt
from fastapi import APIRouter, Query, WebSocket, WebSocketDisconnect

from app.core.database import SessionLocal
from app.core.security import decode_token
from app.core.websocket import realtime_hub
from app.models.enums import AccountStatus, UserRole
from app.models.user import User

router = APIRouter(prefix="/ws", tags=["Realtime WebSockets"])


@router.websocket("/marketplace")
async def marketplace_ws(websocket: WebSocket) -> None:
    """Real-time feed for deal creation, stock changes, and deactivations."""
    await realtime_hub.connect_marketplace(websocket)
    try:
        await websocket.send_json({"event": "connected", "channel": "marketplace"})
        while True:
            msg = await websocket.receive_text()
            if msg.strip().lower() == "ping":
                await websocket.send_json({"event": "pong"})
    except WebSocketDisconnect:
        realtime_hub.disconnect_marketplace(websocket)
    except Exception:
        realtime_hub.disconnect_marketplace(websocket)


@router.websocket("/consumer")
async def consumer_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    """Authenticated consumer channel for real-time product, deal, and notification sync."""
    if not token:
        await websocket.close(code=4401)
        return
    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            await websocket.close(code=4401)
            return
    except jwt.InvalidTokenError:
        await websocket.close(code=4401)
        return

    db = SessionLocal()
    try:
        user = db.get(User, user_id)
        if (
            user is None
            or user.role != UserRole.CONSUMER
            or user.status in (AccountStatus.SUSPENDED, AccountStatus.DEACTIVATED)
        ):
            await websocket.close(code=4403)
            return
    finally:
        db.close()

    await realtime_hub.connect_user(user_id, websocket)
    try:
        await websocket.send_json({"event": "connected", "channel": "consumer"})
        while True:
            msg = await websocket.receive_text()
            if msg.strip().lower() == "ping":
                await websocket.send_json({"event": "pong"})
    except WebSocketDisconnect:
        realtime_hub.disconnect_user(user_id, websocket)
    except Exception:
        realtime_hub.disconnect_user(user_id, websocket)


@router.websocket("/seller")
async def seller_ws(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    """Authenticated seller channel for orders, alerts, and intelligence refreshes."""
    if not token:
        await websocket.close(code=4401)
        return
    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            await websocket.close(code=4401)
            return
    except jwt.InvalidTokenError:
        await websocket.close(code=4401)
        return

    db = SessionLocal()
    try:
        user = db.get(User, user_id)
        if (
            user is None
            or user.role != UserRole.SELLER
            or user.status in (AccountStatus.SUSPENDED, AccountStatus.DEACTIVATED)
        ):
            await websocket.close(code=4403)
            return
    finally:
        db.close()

    await realtime_hub.connect_user(user_id, websocket)
    try:
        await websocket.send_json({"event": "connected", "channel": "seller"})
        while True:
            msg = await websocket.receive_text()
            if msg.strip().lower() == "ping":
                await websocket.send_json({"event": "pong"})
    except WebSocketDisconnect:
        realtime_hub.disconnect_user(user_id, websocket)
    except Exception:
        realtime_hub.disconnect_user(user_id, websocket)
