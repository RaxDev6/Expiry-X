"""Firebase Cloud Messaging (FCM) push notification sender with status codes.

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


def send_push_with_status(
    fcm_token: str | None,
    title: str,
    body: str,
    data: dict[str, str] | None = None,
) -> tuple[bool, str | None, str | None]:
    """Send an FCM push and return (delivered, error_code, error_message).

    `error_code == "INVALID_TOKEN"` signals the caller to deactivate the token.
    """
    if not fcm_token:
        return False, "MISSING_TOKEN", "No device token provided"
    if not _ensure_fcm_initialized():
        return False, "FCM_DISABLED", "Firebase Admin SDK is not configured"
    try:
        from firebase_admin import messaging

        # Never include private user details (email/phone/address) in push payloads
        safe_data = {str(k): str(v) for k, v in (data or {}).items()}
        message = messaging.Message(
            notification=messaging.Notification(title=title[:160], body=body[:500]),
            data=safe_data,
            token=fcm_token,
        )
        messaging.send(message)
        return True, None, None
    except Exception as exc:  # pragma: no cover
        exc_name = type(exc).__name__
        err_text = str(exc)
        if (
            "Unregistered" in exc_name
            or "UNREGISTERED" in err_text
            or "SenderIdMismatch" in exc_name
            or "registration-token-not-registered" in err_text.lower()
            or "invalid registration token" in err_text.lower()
        ):
            logger.info("Deactivating invalid FCM token (%s)", exc_name)
            return False, "INVALID_TOKEN", err_text
        logger.warning("FCM push failed (%s): %s", exc_name, err_text)
        return False, exc_name, err_text


def send_push_notification(
    fcm_token: str | None,
    title: str,
    body: str,
    data: dict[str, str] | None = None,
) -> bool:
    delivered, _, _ = send_push_with_status(fcm_token, title, body, data)
    return delivered
