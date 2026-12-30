"""Authenticated WebSocket stream and REST catch-up endpoint for real-time sync."""
from datetime import datetime
import json

from fastapi import APIRouter, Depends, Query, WebSocket, WebSocketDisconnect, status
import jwt
from sqlalchemy import and_, or_, select
from sqlalchemy.orm import Session

from app.core.database import SessionLocal, get_db
from app.core.permissions import get_current_user
from app.core.realtime import hub
from app.core.security import decode_token
from app.models.enums import AccountStatus
from app.models.sync import SyncOutboxEvent
from app.models.user import User

router = APIRouter(tags=["Realtime Sync"])


@router.websocket("/ws")
async def websocket_sync_endpoint(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    if not token:
        await websocket.close(code=status.WS_1008_POLICY_VIOLATION, reason="Missing token")
        return

    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            await websocket.close(code=status.WS_1008_POLICY_VIOLATION, reason="Invalid token")
            return
    except jwt.InvalidTokenError:
        await websocket.close(code=status.WS_1008_POLICY_VIOLATION, reason="Invalid or expired token")
        return

    db = SessionLocal()
    try:
        user = db.get(User, user_id)
        if user is None or user.status not in (AccountStatus.ACTIVE, AccountStatus.PENDING_VERIFICATION):
            await websocket.close(code=status.WS_1008_POLICY_VIOLATION, reason="Account unavailable")
            return
        role = user.role.value
    finally:
        db.close()

    await hub.connect(websocket, user_id=user_id, role=role)
    try:
        await websocket.send_json({
            "event_type": "connection.ready",
            "user_id": user_id,
            "role": role,
        })
        while True:
            msg = await websocket.receive_text()
            if msg == "ping":
                await websocket.send_json({"event_type": "pong"})
    except WebSocketDisconnect:
        pass
    finally:
        await hub.disconnect(websocket, user_id=user_id, role=role)


@router.get("/sync/events")
def get_sync_events_since(
    since: datetime | None = Query(default=None, description="ISO-8601 UTC timestamp"),
    limit: int = Query(default=100, ge=1, le=200),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> dict:
    """Catch-up endpoint for reconnecting offline clients (authorized events only)."""
    auth_filter = or_(
        and_(SyncOutboxEvent.scope == "user", SyncOutboxEvent.target_user_id == user.id),
        and_(SyncOutboxEvent.scope == "role", SyncOutboxEvent.target_role == user.role.value),
        SyncOutboxEvent.scope == "broadcast",
    )
    stmt = select(SyncOutboxEvent).where(auth_filter)
    if since is not None:
        stmt = stmt.where(SyncOutboxEvent.created_at > since)
    stmt = stmt.order_by(SyncOutboxEvent.created_at.asc()).limit(limit)
    rows = db.scalars(stmt).all()

    return {
        "events": [
            {
                "event_id": ev.id,
                "event_type": ev.event_type,
                "entity_type": ev.entity_type,
                "entity_id": ev.entity_id,
                "scope": ev.scope,
                "timestamp": ev.created_at.isoformat(),
                "payload": json.loads(ev.payload_json) if ev.payload_json else {},
            }
            for ev in rows
        ]
    }
