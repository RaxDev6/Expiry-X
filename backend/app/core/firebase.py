"""Firebase Admin SDK initialization and ID token verification."""
import logging
import os
from pathlib import Path
from typing import Any

from app.core.config import settings
from app.core.exceptions import AppException, UnauthorizedException

logger = logging.getLogger(__name__)

_firebase_initialized = False
_firebase_available = False


def ensure_firebase_initialized() -> bool:
    """Initialize Firebase Admin SDK once using explicit credentials or ADC."""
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

        creds_path = (
            settings.firebase_credentials_path.strip()
            or settings.fcm_credentials_path.strip()
            or os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
        )
        if creds_path:
            path = Path(creds_path)
            if not path.exists():
                logger.error("Firebase credentials file not found at %s", creds_path)
                _firebase_available = False
                return False
            cred = credentials.Certificate(str(path))
            options = (
                {"projectId": settings.firebase_project_id.strip()}
                if settings.firebase_project_id.strip()
                else None
            )
            firebase_admin.initialize_app(cred, options=options)
            _firebase_available = True
            return True

        if settings.firebase_project_id.strip():
            firebase_admin.initialize_app(options={"projectId": settings.firebase_project_id.strip()})
            _firebase_available = True
            return True

        logger.warning(
            "Firebase Admin SDK not configured. Set FIREBASE_CREDENTIALS_PATH "
            "or FIREBASE_PROJECT_ID in backend/.env."
        )
        _firebase_available = False
        return False
    except Exception as exc:  # pragma: no cover
        logger.exception("Failed to initialize Firebase Admin SDK: %s", exc)
        _firebase_available = False
        return False


def verify_firebase_id_token(id_token: str) -> dict[str, Any]:
    """Verify a Firebase ID token and check revocation status. Never mocks auth."""
    if not id_token or not id_token.strip():
        raise UnauthorizedException("Missing Firebase ID token", code="INVALID_FIREBASE_TOKEN")

    if not ensure_firebase_initialized():
        raise AppException(
            "Firebase authentication is not configured on the server. "
            "Set FIREBASE_CREDENTIALS_PATH in backend/.env.",
            status_code=503,
            code="FIREBASE_NOT_CONFIGURED",
        )

    from firebase_admin import auth as firebase_auth

    try:
        decoded = firebase_auth.verify_id_token(id_token.strip(), check_revoked=True)
    except firebase_auth.ExpiredIdTokenError as exc:
        raise UnauthorizedException("Firebase ID token has expired", code="FIREBASE_TOKEN_EXPIRED") from exc
    except firebase_auth.RevokedIdTokenError as exc:
        raise UnauthorizedException("Firebase session has been revoked", code="FIREBASE_TOKEN_REVOKED") from exc
    except firebase_auth.UserDisabledError as exc:
        raise UnauthorizedException("Firebase user account is disabled", code="FIREBASE_USER_DISABLED") from exc
    except firebase_auth.InvalidIdTokenError as exc:
        raise UnauthorizedException("Invalid Firebase ID token", code="INVALID_FIREBASE_TOKEN") from exc
    except Exception as exc:  # pragma: no cover
        logger.warning("Firebase token verification error: %s", exc)
        raise UnauthorizedException("Could not verify Firebase ID token", code="INVALID_FIREBASE_TOKEN") from exc

    if not decoded.get("uid"):
        raise UnauthorizedException("Firebase token missing UID", code="INVALID_FIREBASE_TOKEN")
    return decoded
