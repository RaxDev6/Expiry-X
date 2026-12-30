"""APScheduler background worker for expiry notifications and deal sweeps."""
import logging
import time

from apscheduler.schedulers.background import BackgroundScheduler

from app.core.config import settings
from app.core.database import SessionLocal
from app.core.monitoring import metrics
from app.services.notification_service import run_expiry_notification_scan

logger = logging.getLogger(__name__)

_scheduler: BackgroundScheduler | None = None


def _run_scheduled_expiry_job() -> None:
    started = time.perf_counter()
    db = SessionLocal()
    try:
        result = run_expiry_notification_scan(db)
        duration_ms = (time.perf_counter() - started) * 1000
        metrics.record_job("expiry_notification_scan", ok=True, duration_ms=duration_ms)
        logger.info("Scheduled expiry scan complete (%.1f ms): %s", duration_ms, result)
    except Exception as exc:  # pragma: no cover
        duration_ms = (time.perf_counter() - started) * 1000
        metrics.record_job("expiry_notification_scan", ok=False, duration_ms=duration_ms, error=str(exc))
        logger.exception("Scheduled expiry scan failed: %s", exc)
    finally:
        db.close()


def start_scheduler() -> None:
    global _scheduler
    if not settings.scheduler_enabled:
        logger.info("Background scheduler disabled by configuration")
        return
    if _scheduler is not None and _scheduler.running:
        return
    _scheduler = BackgroundScheduler(timezone="UTC")
    _scheduler.add_job(
        _run_scheduled_expiry_job,
        trigger="interval",
        minutes=max(1, settings.expiry_check_interval_minutes),
        id="expiry_notification_scan",
        replace_existing=True,
        max_instances=1,
        coalesce=True,
    )
    _scheduler.start()
    logger.info(
        "ExpiryX background scheduler started (interval=%d min)",
        settings.expiry_check_interval_minutes,
    )


def stop_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        _scheduler.shutdown(wait=False)
        _scheduler = None
        logger.info("ExpiryX background scheduler stopped")
