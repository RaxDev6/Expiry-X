from typing import Any

from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
import jwt
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.exceptions import ForbiddenException, UnauthorizedException
from app.core.firebase import verify_firebase_id_token
from app.core.security import decode_token
from app.models.enums import AccountStatus, UserRole
from app.models.user import User

bearer_scheme = HTTPBearer(auto_error=False)


def verify_firebase_token(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
) -> dict[str, Any]:
    """Verify a Bearer Firebase ID token and return its decoded claims."""
    if credentials is None or not credentials.credentials:
        raise UnauthorizedException("Missing Firebase bearer token", code="MISSING_FIREBASE_TOKEN")
    return verify_firebase_id_token(credentials.credentials)


def get_firebase_user(
    claims: dict[str, Any] = Depends(verify_firebase_token),
    db: Session = Depends(get_db),
) -> User:
    """Resolve an active ExpiryX User from a verified Firebase ID token."""
    firebase_uid = claims.get("uid")
    if not firebase_uid:
        raise UnauthorizedException("Firebase token missing UID", code="INVALID_FIREBASE_TOKEN")

    user = db.scalar(select(User).where(User.firebase_uid == firebase_uid))
    if user is None:
        raise UnauthorizedException(
            "User account not linked yet. Authenticate via POST /api/v1/auth/firebase first.",
            code="USER_NOT_SYNCED",
        )
    if user.status == AccountStatus.SUSPENDED:
        raise ForbiddenException("Account has been suspended", code="ACCOUNT_SUSPENDED")
    if user.status == AccountStatus.DEACTIVATED:
        raise ForbiddenException("Account has been deactivated", code="ACCOUNT_DEACTIVATED")
    return user


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    db: Session = Depends(get_db),
) -> User:
    if credentials is None or not credentials.credentials:
        raise UnauthorizedException("Missing bearer token")
    try:
        payload = decode_token(credentials.credentials, expected_type="access")
    except jwt.ExpiredSignatureError as exc:
        raise UnauthorizedException("Access token has expired", code="TOKEN_EXPIRED") from exc
    except jwt.InvalidTokenError as exc:
        raise UnauthorizedException("Invalid access token", code="INVALID_TOKEN") from exc

    user_id = payload.get("sub")
    if not user_id:
        raise UnauthorizedException("Invalid token payload", code="INVALID_TOKEN")

    user = db.get(User, user_id)
    if user is None:
        raise UnauthorizedException("User account no longer exists", code="INVALID_TOKEN")
    if user.status == AccountStatus.SUSPENDED:
        raise ForbiddenException("Account has been suspended", code="ACCOUNT_SUSPENDED")
    if user.status == AccountStatus.DEACTIVATED:
        raise ForbiddenException("Account has been deactivated", code="ACCOUNT_DEACTIVATED")
    return user


def get_optional_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    db: Session = Depends(get_db),
) -> User | None:
    if credentials is None or not credentials.credentials:
        return None
    try:
        payload = decode_token(credentials.credentials, expected_type="access")
        user_id = payload.get("sub")
        if not user_id:
            return None
        user = db.get(User, user_id)
        if user and user.status in (AccountStatus.ACTIVE, AccountStatus.PENDING_VERIFICATION):
            return user
    except jwt.InvalidTokenError:
        return None
    return None


def require_consumer(user: User = Depends(get_current_user)) -> User:
    if user.role != UserRole.CONSUMER:
        raise ForbiddenException("Consumer access required")
    return user


def require_seller(user: User = Depends(get_current_user)) -> User:
    if user.role != UserRole.SELLER:
        raise ForbiddenException("Seller access required")
    return user


def require_admin(user: User = Depends(get_current_user)) -> User:
    if user.role != UserRole.ADMIN:
        raise ForbiddenException("Administrator access required")
    return user
