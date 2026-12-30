"""Optional Firebase Cloud Messaging (FCM) push notification sender.

Disabled gracefully when FCM_CREDENTIALS_PATH is not configured.
"""
import logging
from pathlib import Path

from app.core.config import settings

logger = logging.getLogger(__name__)

_fcm_initialized = False
_fcm_available = False


def _ensure_fcm_initialized() -> bool:
    global _fcm_initialized, _fcm_available
    if _fcm_initialized:
        return _fcm_available
    _fcm_initialized = True
    creds_path = settings.fcm_credentials_path.strip()
    if not creds_path:
        _fcm_available = False
        return False
    path = Path(creds_path)
    if not path.exists():
        logger.warning("FCM credentials file not found at %s; push disabled", creds_path)
        _fcm_available = False
        return False
    try:
        import firebase_admin
        from firebase_admin import credentials

        if not firebase_admin._apps:
            cred = credentials.Certificate(str(path))
            firebase_admin.initialize_app(cred)
        _fcm_available = True
    except Exception as exc:  # pragma: no cover - optional runtime dep
        logger.exception("Failed to initialize Firebase Admin SDK: %s", exc)
        _fcm_available = False
    return _fcm_available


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
