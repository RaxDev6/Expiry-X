"""Lightweight centralized request latency, error, and background job monitoring."""
from collections import deque
from datetime import datetime, timezone
import threading
from typing import Any


class RuntimeMetrics:
    def __init__(self, max_samples: int = 500) -> None:
        self._lock = threading.Lock()
        self._total_requests = 0
        self._error_requests = 0
        self._slow_requests = 0
        self._latencies_ms: deque[float] = deque(maxlen=max_samples)
        self._recent_errors: deque[dict[str, str]] = deque(maxlen=50)
        self._job_status: dict[str, dict[str, Any]] = {}

    def record_request(self, path: str, method: str, status_code: int, duration_ms: float) -> None:
        with self._lock:
            self._total_requests += 1
            self._latencies_ms.append(duration_ms)
            if duration_ms >= 500.0:
                self._slow_requests += 1
            if status_code >= 500:
                self._error_requests += 1
                self._recent_errors.append(
                    {
                        "timestamp": datetime.now(timezone.utc).isoformat(),
                        "method": method,
                        "path": path,
                        "status_code": str(status_code),
                    }
                )

    def record_job(self, job_name: str, ok: bool, duration_ms: float, error: str | None = None) -> None:
        with self._lock:
            self._job_status[job_name] = {
                "last_run_at": datetime.now(timezone.utc).isoformat(),
                "ok": ok,
                "duration_ms": round(duration_ms, 2),
                "last_error": error[:200] if error else None,
            }

    def snapshot(self) -> dict[str, Any]:
        with self._lock:
            samples = sorted(self._latencies_ms)
            n = len(samples)
            p50 = round(samples[n // 2], 2) if n else 0.0
            p95 = round(samples[min(n - 1, int(n * 0.95))], 2) if n else 0.0
            avg = round(sum(samples) / n, 2) if n else 0.0
            return {
                "total_requests": self._total_requests,
                "server_errors_5xx": self._error_requests,
                "slow_requests_over_500ms": self._slow_requests,
                "latency_ms": {"avg": avg, "p50": p50, "p95": p95},
                "jobs": dict(self._job_status),
                "recent_5xx": list(self._recent_errors)[-10:],
            }


metrics = RuntimeMetrics()
