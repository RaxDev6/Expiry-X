"""Backward-compatible shim exporting the unified RealtimeHub from app.core.realtime."""
from app.core.realtime import RealtimeHub, hub as realtime_hub

__all__ = ["RealtimeHub", "realtime_hub"]
