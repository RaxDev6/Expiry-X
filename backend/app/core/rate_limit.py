from collections import defaultdict, deque
import threading
import time

from fastapi import Request

from app.core.config import settings
from app.core.exceptions import RateLimitException


class SlidingWindowRateLimiter:
    """Bounded in-memory sliding-window limiter with periodic eviction."""

    def __init__(self, max_requests: int, window_seconds: int, max_keys: int = 10_000) -> None:
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self.max_keys = max_keys
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()
        self._last_gc = 0.0

    def _evict_stale(self, now: float, cutoff: float) -> None:
        if now - self._last_gc < 30.0 and len(self._hits) < self.max_keys:
            return
        self._last_gc = now
        stale = [k for k, dq in self._hits.items() if not dq or dq[-1] < cutoff]
        for k in stale:
            self._hits.pop(k, None)
        if len(self._hits) > self.max_keys:
            overflow = len(self._hits) - self.max_keys
            for k in list(self._hits.keys())[:overflow]:
                self._hits.pop(k, None)

    def check(self, key: str) -> None:
        now = time.monotonic()
        cutoff = now - self.window_seconds
        with self._lock:
            self._evict_stale(now, cutoff)
            bucket = self._hits[key]
            while bucket and bucket[0] < cutoff:
                bucket.popleft()
            if len(bucket) >= self.max_requests:
                raise RateLimitException()
            bucket.append(now)

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()


auth_rate_limiter = SlidingWindowRateLimiter(
    max_requests=settings.rate_limit_auth_requests,
    window_seconds=settings.rate_limit_window_seconds,
)

upload_rate_limiter = SlidingWindowRateLimiter(
    max_requests=20,
    window_seconds=60,
)

api_write_rate_limiter = SlidingWindowRateLimiter(
    max_requests=120,
    window_seconds=60,
)


def _client_ip(request: Request) -> str:
    forwarded = request.headers.get("X-Forwarded-For")
    if forwarded:
        return forwarded.split(",")[0].strip()
    return request.client.host if request.client else "unknown"


def rate_limit_auth(request: Request) -> None:
    auth_rate_limiter.check(f"{_client_ip(request)}:{request.url.path}")


def rate_limit_upload(request: Request) -> None:
    upload_rate_limiter.check(f"{_client_ip(request)}:upload")
