"""Firebase Admin SDK initialization and ID token verification."""
import logging
import os
from typing import Any

from app.core.config import settings

logger = logging.getLogger(__name__)

_firebase_initialized = False
_firebase_available = False


def _ensure_firebase_app() -> bool:
    global _firebase_initialized, _firebase_available
    if _firebase_initialized:
        return _firebase_available
    _firebase_initialized = True
    try:
        import firebase_admin
        from firebase_admin import credentials

        if firebase_admin._apps:
            _firebase_available = True
            return True

        cred_path = (
            settings.firebase_credentials_path
            or settings.fcm_credentials_path
            or os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "")
        ).strip()

        if cred_path and os.path.isfile(cred_path):
            cred = credentials.Certificate(cred_path)
            options = {"projectId": settings.firebase_project_id} if settings.firebase_project_id else None
            firebase_admin.initialize_app(cred, options=options)
            _firebase_available = True
            logger.info("Firebase Admin SDK initialized from service account certificate.")
            return True

        if settings.firebase_project_id:
            firebase_admin.initialize_app(options={"projectId": settings.firebase_project_id})
            _firebase_available = True
            logger.info("Firebase Admin SDK initialized with project ID %s.", settings.firebase_project_id)
            return True

        logger.warning(
            "Firebase Admin SDK credentials not configured (set FIREBASE_CREDENTIALS_PATH or FIREBASE_PROJECT_ID)."
        )
        return False
    except Exception as exc:
        logger.warning("Firebase Admin SDK unavailable: %s", exc)
        return False


def verify_firebase_id_token(id_token: str) -> dict[str, Any] | None:
    """Verify a Firebase ID token using Firebase Admin SDK.

    Returns decoded claims with normalized keys (uid, email, name, picture, email_verified)
    or None if Firebase Admin SDK is not configured.
    Raises ValueError if the token is invalid/expired.
    """
    if not _ensure_firebase_app():
        return None
    from firebase_admin import auth as fb_auth

    decoded = fb_auth.verify_id_token(id_token, check_revoked=False)
    uid = (decoded.get("uid") or decoded.get("sub") or "").strip()
    email = (decoded.get("email") or "").strip().lower()
    if not uid or not email:
        raise ValueError("Firebase token missing uid or email")
    return {
        "uid": uid,
        "email": email,
        "name": (decoded.get("name") or "").strip() or None,
        "picture": (decoded.get("picture") or "").strip() or None,
        "email_verified": bool(decoded.get("email_verified", False)),
    }
