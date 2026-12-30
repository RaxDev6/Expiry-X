"""Lightweight per-user WebSocket broadcaster for real-time Android/Web sync."""
import asyncio
import json
import logging
from collections import defaultdict
from typing import Any

from fastapi import WebSocket

logger = logging.getLogger(__name__)


class RealtimeManager:
    def __init__(self) -> None:
        self._connections: dict[str, set[WebSocket]] = defaultdict(set)
        self._loop: asyncio.AbstractEventLoop | None = None

    def set_loop(self, loop: asyncio.AbstractEventLoop) -> None:
        self._loop = loop

    async def connect(self, user_id: str, websocket: WebSocket) -> None:
        await websocket.accept()
        self._loop = asyncio.get_running_loop()
        self._connections[user_id].add(websocket)

    def disconnect(self, user_id: str, websocket: WebSocket) -> None:
        conns = self._connections.get(user_id)
        if not conns:
            return
        conns.discard(websocket)
        if not conns:
            self._connections.pop(user_id, None)

    async def _send_to_user(self, user_id: str, message: str) -> None:
        conns = list(self._connections.get(user_id, ()))
        if not conns:
            return
        dead: list[WebSocket] = []
        for ws in conns:
            try:
                await ws.send_text(message)
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.disconnect(user_id, ws)

    def notify_user(self, user_id: str, event: str, entity_id: str | None = None) -> None:
        """Thread-safe fire-and-forget broadcast callable from sync route handlers."""
        if not self._connections.get(user_id):
            return
        payload: dict[str, Any] = {"event": event}
        if entity_id is not None:
            payload["entity_id"] = entity_id
        message = json.dumps(payload)

        loop = self._loop
        if loop is None or not loop.is_running():
            return
        try:
            running = asyncio.get_running_loop()
            if running is loop:
                loop.create_task(self._send_to_user(user_id, message))
                return
        except RuntimeError:
            pass
        try:
            asyncio.run_coroutine_threadsafe(self._send_to_user(user_id, message), loop)
        except Exception as exc:  # pragma: no cover
            logger.debug("Realtime broadcast failed for user %s: %s", user_id, exc)


realtime_manager = RealtimeManager()
