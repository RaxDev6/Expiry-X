"""Firebase Cloud Messaging (FCM) push notification sender with status codes.

Disabled gracefully when FCM_CREDENTIALS_PATH is not configured.
"""
import logging

from app.core.firebase import ensure_firebase_initialized

logger = logging.getLogger(__name__)


def _ensure_fcm_initialized() -> bool:
    return ensure_firebase_initialized()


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
