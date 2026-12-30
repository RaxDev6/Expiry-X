"""Optional Firebase Cloud Messaging (FCM) push notification sender.

Disabled gracefully when FCM_CREDENTIALS_PATH is not configured.
"""
import logging

from app.core.firebase import ensure_firebase_initialized

logger = logging.getLogger(__name__)


def _ensure_fcm_initialized() -> bool:
    return ensure_firebase_initialized()


def send_push_notification(
    fcm_token: str | None,
    title: str,
    body: str,
    data: dict[str, str] | None = None,
) -> bool:
    if not fcm_token:
        return False
    if not _ensure_fcm_initialized():
        return False
    try:
        from firebase_admin import messaging

        message = messaging.Message(
            notification=messaging.Notification(title=title, body=body),
            data=data or {},
            token=fcm_token,
        )
        messaging.send(message)
        return True
    except Exception as exc:  # pragma: no cover
        logger.warning("FCM push failed: %s", exc)
        return False
