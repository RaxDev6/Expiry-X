from fastapi import APIRouter, Query, WebSocket, WebSocketDisconnect
import jwt

from app.core.realtime import realtime_manager
from app.core.security import decode_token

router = APIRouter(prefix="/ws", tags=["Realtime Sync"])


@router.websocket("/consumer")
async def consumer_sync_socket(
    websocket: WebSocket,
    token: str = Query(..., min_length=10),
) -> None:
    try:
        payload = decode_token(token, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            await websocket.close(code=4401)
            return
    except jwt.InvalidTokenError:
        await websocket.close(code=4401)
        return

    await realtime_manager.connect(user_id, websocket)
    try:
        while True:
            # Keep connection alive; clients may send lightweight pings.
            msg = await websocket.receive_text()
            if msg == "ping":
                await websocket.send_text('{"event":"pong"}')
    except WebSocketDisconnect:
        realtime_manager.disconnect(user_id, websocket)
    except Exception:
        realtime_manager.disconnect(user_id, websocket)
