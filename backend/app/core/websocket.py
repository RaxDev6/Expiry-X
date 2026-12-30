"""Thread-safe WebSocket connection manager for real-time marketplace and seller sync."""
import asyncio
from datetime import datetime, timezone
import json
import logging
from typing import Any

from fastapi import WebSocket

logger = logging.getLogger(__name__)


class RealtimeHub:
    def __init__(self) -> None:
        self._marketplace_clients: set[WebSocket] = set()
        self._user_clients: dict[str, set[WebSocket]] = {}
        self._loop: asyncio.AbstractEventLoop | None = None

    def bind_loop(self, loop: asyncio.AbstractEventLoop) -> None:
        self._loop = loop

    async def connect_marketplace(self, ws: WebSocket) -> None:
        await ws.accept()
        self._marketplace_clients.add(ws)
        if self._loop is None:
            try:
                self._loop = asyncio.get_running_loop()
            except RuntimeError:
                pass

    def disconnect_marketplace(self, ws: WebSocket) -> None:
        self._marketplace_clients.discard(ws)

    async def connect_user(self, user_id: str, ws: WebSocket) -> None:
        await ws.accept()
        self._user_clients.setdefault(user_id, set()).add(ws)
        if self._loop is None:
            try:
                self._loop = asyncio.get_running_loop()
            except RuntimeError:
                pass

    def disconnect_user(self, user_id: str, ws: WebSocket) -> None:
        clients = self._user_clients.get(user_id)
        if clients:
            clients.discard(ws)
            if not clients:
                self._user_clients.pop(user_id, None)

    async def _send_to_set(self, clients: set[WebSocket], message: str) -> list[WebSocket]:
        dead: list[WebSocket] = []
        for ws in list(clients):
            try:
                await ws.send_text(message)
            except Exception:
                dead.append(ws)
        return dead

    async def broadcast_marketplace_async(self, event_type: str, payload: dict[str, Any]) -> None:
        if not self._marketplace_clients:
            return
        envelope = json.dumps(
            {
                "event": event_type,
                "timestamp": datetime.now(timezone.utc).isoformat(),
                "data": payload,
            },
            default=str,
        )
        dead = await self._send_to_set(self._marketplace_clients, envelope)
        for ws in dead:
            self._marketplace_clients.discard(ws)

    async def broadcast_user_async(
        self, user_id: str, event_type: str, payload: dict[str, Any]
    ) -> None:
        clients = self._user_clients.get(user_id)
        if not clients:
            return
        envelope = json.dumps(
            {
                "event": event_type,
                "timestamp": datetime.now(timezone.utc).isoformat(),
                "data": payload,
            },
            default=str,
        )
        dead = await self._send_to_set(clients, envelope)
        for ws in dead:
            clients.discard(ws)

    def broadcast_marketplace(self, event_type: str, payload: dict[str, Any]) -> None:
        """Schedule a marketplace broadcast safely from sync or async FastAPI handlers."""
        if not self._marketplace_clients:
            return
        try:
            loop = asyncio.get_running_loop()
            loop.create_task(self.broadcast_marketplace_async(event_type, payload))
            return
        except RuntimeError:
            pass
        if self._loop and self._loop.is_running():
            asyncio.run_coroutine_threadsafe(
                self.broadcast_marketplace_async(event_type, payload),
                self._loop,
            )

    def broadcast_user(self, user_id: str, event_type: str, payload: dict[str, Any]) -> None:
        """Schedule a user-scoped broadcast safely from sync or async FastAPI handlers."""
        if not self._user_clients.get(user_id):
            return
        try:
            loop = asyncio.get_running_loop()
            loop.create_task(self.broadcast_user_async(user_id, event_type, payload))
            return
        except RuntimeError:
            pass
        if self._loop and self._loop.is_running():
            asyncio.run_coroutine_threadsafe(
                self.broadcast_user_async(user_id, event_type, payload),
                self._loop,
            )


realtime_hub = RealtimeHub()
