"""APScheduler background worker for expiry notifications, deal sweeps, and retries."""
import logging

from apscheduler.schedulers.background import BackgroundScheduler

from app.core.config import settings
from app.core.database import SessionLocal
from app.services.notification_service import (
    record_job_run,
    retry_failed_deliveries,
    run_expiry_notification_scan,
)
from app.utils.time import utc_now

logger = logging.getLogger(__name__)

_scheduler: BackgroundScheduler | None = None


def _run_scheduled_expiry_job() -> None:
    started_at = utc_now()
    db = SessionLocal()
    try:
        result = run_expiry_notification_scan(db)
        record_job_run(db, "expiry_notification_scan", "succeeded", started_at, summary=result)
        logger.info("Scheduled expiry scan complete: %s", result)
    except Exception as exc:  # pragma: no cover
        db.rollback()
        try:
            record_job_run(
                db,
                "expiry_notification_scan",
                "failed",
                started_at,
                error_message=str(exc),
            )
        except Exception:
            pass
        logger.exception("Scheduled expiry scan failed: %s", exc)
    finally:
        db.close()


def _run_retry_deliveries_job() -> None:
    started_at = utc_now()
    db = SessionLocal()
    try:
        result = retry_failed_deliveries(db)
        if result.get("processed", 0) > 0:
            record_job_run(db, "notification_retry_worker", "succeeded", started_at, summary=result)
            logger.info("Notification retry sweep complete: %s", result)
    except Exception as exc:  # pragma: no cover
        db.rollback()
        try:
            record_job_run(
                db,
                "notification_retry_worker",
                "failed",
                started_at,
                error_message=str(exc),
            )
        except Exception:
            pass
        logger.exception("Notification retry sweep failed: %s", exc)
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
    _scheduler.add_job(
        _run_retry_deliveries_job,
        trigger="interval",
        minutes=5,
        id="notification_retry_worker",
        replace_existing=True,
        max_instances=1,
        coalesce=True,
    )
    _scheduler.start()
    logger.info(
        "ExpiryX background scheduler started (expiry_interval=%d min, retry_interval=5 min)",
        settings.expiry_check_interval_minutes,
    )


def stop_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        _scheduler.shutdown(wait=False)
        _scheduler = None
        logger.info("ExpiryX background scheduler stopped")
