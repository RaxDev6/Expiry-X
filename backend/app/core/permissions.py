from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
import jwt
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.exceptions import ForbiddenException, UnauthorizedException
from app.core.security import decode_token
from app.models.enums import AccountStatus, UserRole
from app.models.user import User

bearer_scheme = HTTPBearer(auto_error=False)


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
