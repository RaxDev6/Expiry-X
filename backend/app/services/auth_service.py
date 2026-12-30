"""Authentication, registration, refresh-token rotation, OTP verification, and profile service."""
from datetime import timedelta
import logging
import secrets
import smtplib
from email.message import EmailMessage

import httpx
import jwt
from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.firebase import verify_firebase_id_token
from app.core.realtime import EVENT_PROFILE_UPDATED, enqueue_sync_event
from app.core.exceptions import (
    AppException,
    ConflictException,
    ForbiddenException,
    NotFoundException,
    UnauthorizedException,
)
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    generate_otp_code,
    hash_password,
    hash_token,
    verify_password,
)
from app.models.enums import AccountStatus, TokenPurpose, UserRole, VerificationStatus
from app.models.system import ActivityLog
from app.models.user import (
    ConsumerProfile,
    RefreshToken,
    SellerProfile,
    SellerVerification,
    User,
    VerificationToken,
)
from app.schemas.auth import (
    AuthTokenResponse,
    FirebaseAuthRequest,
    GoogleAuthRequest,
    LoginRequest,
    ProfileUpdateRequest,
    RegisterRequest,
    ResetPasswordRequest,
    SelectRoleRequest,
    UserResponse,
    VerifyEmailRequest,
)
from app.utils.time import ensure_utc, utc_now

logger = logging.getLogger(__name__)


def _send_otp_email(email: str, subject: str, otp: str) -> None:
    if not settings.smtp_host:
        if settings.is_production:
            logger.warning(
                "SMTP_HOST is not configured in production; OTP email (%s) was not sent.",
                subject,
            )
            return
        logger.info("DEV OTP for %s (%s): %s", email, subject, otp)
        return
    try:
        msg = EmailMessage()
        msg["Subject"] = subject
        msg["From"] = settings.smtp_from_email
        msg["To"] = email
        msg.set_content(f"Your ExpiryX verification code is: {otp}\n\nThis code expires in 15 minutes.")
        with smtplib.SMTP(settings.smtp_host, settings.smtp_port, timeout=10) as smtp:
            smtp.starttls()
            if settings.smtp_username:
                smtp.login(settings.smtp_username, settings.smtp_password)
            smtp.send_message(msg)
    except Exception as exc:  # pragma: no cover
        logger.warning("Failed to send OTP email to %s: %s", email, exc)


def _issue_otp(db: Session, user: User, purpose: TokenPurpose) -> str:
    # Invalidate previous active tokens for same purpose
    db.execute(
        update(VerificationToken)
        .where(
            VerificationToken.user_id == user.id,
            VerificationToken.purpose == purpose,
            VerificationToken.consumed_at.is_(None),
        )
        .values(consumed_at=utc_now())
    )
    otp = generate_otp_code(6)
    token = VerificationToken(
        user_id=user.id,
        purpose=purpose,
        code_hash=hash_token(otp),
        expires_at=utc_now() + timedelta(minutes=15),
    )
    db.add(token)
    db.flush()
    return otp


def _issue_tokens(db: Session, user: User) -> tuple[str, str]:
    access_token = create_access_token(subject=user.id, role=user.role.value)
    refresh_token, jti, expires_at = create_refresh_token(subject=user.id, role=user.role.value)
    db.add(
        RefreshToken(
            user_id=user.id,
            jti=jti,
            token_hash=hash_token(refresh_token),
            expires_at=expires_at,
        )
    )
    return access_token, refresh_token


def register_user(db: Session, payload: RegisterRequest) -> AuthTokenResponse:
    if payload.role == UserRole.ADMIN:
        raise ForbiddenException("Public administrator registration is not permitted")

    email = payload.email.strip().lower()
    existing = db.scalar(select(User).where(User.email == email))
    if existing is not None:
        raise ConflictException("An account with this email already exists")

    if payload.role == UserRole.CONSUMER:
        if not payload.full_name or len(payload.full_name.strip()) < 2:
            raise AppException("Full name is required for consumer registration", status_code=422)
    elif payload.role == UserRole.SELLER:
        missing = [
            label
            for label, val in (
                ("business_name", payload.business_name),
                ("owner_name", payload.owner_name),
                ("phone", payload.phone),
                ("business_category", payload.business_category),
                ("business_address", payload.business_address),
            )
            if not val or not str(val).strip()
        ]
        if missing:
            raise AppException(
                f"Missing required seller fields: {', '.join(missing)}", status_code=422
            )

    user = User(
        email=email,
        phone=payload.phone.strip() if payload.phone else None,
        password_hash=hash_password(payload.password),
        role=payload.role,
        status=AccountStatus.ACTIVE,
        email_verified=False,
        timezone=payload.timezone or "UTC",
        last_login_at=utc_now(),
    )
    db.add(user)
    db.flush()

    if payload.role == UserRole.CONSUMER:
        db.add(
            ConsumerProfile(
                user_id=user.id,
                full_name=payload.full_name.strip(),
                avatar_url=payload.avatar_url,
                default_currency=settings.default_currency,
            )
        )
    elif payload.role == UserRole.SELLER:
        seller_profile = SellerProfile(
            user_id=user.id,
            business_name=payload.business_name.strip(),
            owner_name=payload.owner_name.strip(),
            business_category=payload.business_category.strip(),
            business_address=payload.business_address.strip(),
            verification_document_url=payload.verification_document_url,
            latitude=payload.latitude,
            longitude=payload.longitude,
            verification_status=VerificationStatus.PENDING,
            default_currency=settings.default_currency,
        )
        db.add(seller_profile)
        db.flush()
        db.add(
            SellerVerification(
                seller_profile_id=seller_profile.id,
                document_url=payload.verification_document_url,
                status=VerificationStatus.PENDING,
            )
        )

    otp = _issue_otp(db, user, TokenPurpose.EMAIL_VERIFICATION)
    access_token, refresh_token = _issue_tokens(db, user)
    db.add(
        ActivityLog(
            actor_user_id=user.id,
            action="user_registered",
            entity_type="user",
            entity_id=user.id,
        )
    )
    db.commit()
    db.refresh(user)

    _send_otp_email(user.email, "Verify your ExpiryX email", otp)

    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=UserResponse.model_validate(user),
        dev_verification_otp=otp if not settings.is_production and not settings.smtp_host else None,
    )


def _is_setup_complete(user: User) -> bool:
    if user.role == UserRole.ADMIN:
        return True
    if not user.role_selected:
        return False
    if user.role == UserRole.CONSUMER:
        return user.consumer_profile is not None
    if user.role == UserRole.SELLER:
        return user.seller_profile is not None
    return False


def _verify_google_id_token(id_token: str) -> dict[str, str | None]:
    # Primary path: verify Firebase ID token using Firebase Admin SDK
    try:
        fb_claims = verify_firebase_id_token(id_token)
        if fb_claims is not None:
            fb_email = (fb_claims.get("email") or "").strip().lower()
            fb_verified = bool(fb_claims.get("email_verified", False))
            if not fb_email:
                raise UnauthorizedException("Google account must provide an email address", code="EMAIL_REQUIRED")
            if not fb_verified:
                raise UnauthorizedException("Google account email is not verified", code="GOOGLE_EMAIL_UNVERIFIED")
            return {
                "firebase_uid": fb_claims["uid"],
                "sub": fb_claims["uid"],
                "email": fb_email,
                "name": (fb_claims.get("name") or "").strip() or None,
                "picture": (fb_claims.get("picture") or "").strip() or None,
            }
    except UnauthorizedException:
        raise
    except AppException as exc:
        if exc.code == "FIREBASE_NOT_CONFIGURED":
            logger.warning("Firebase Admin SDK not configured, attempting Google tokeninfo fallback")
        else:
            raise
    except ValueError as exc:
        raise UnauthorizedException("Invalid or expired Firebase ID token", code="INVALID_FIREBASE_TOKEN") from exc
    except Exception as exc:
        logger.warning("Firebase Admin verification failed, attempting Google tokeninfo fallback: %s", exc)

    # Fallback path for direct Google Sign-In ID tokens (Android Credential Manager / dev)
    try:
        resp = httpx.get(
            "https://oauth2.googleapis.com/tokeninfo",
            params={"id_token": id_token},
            timeout=10.0,
        )
    except httpx.HTTPError as exc:
        logger.warning("Google token verification request failed: %s", exc)
        raise UnauthorizedException("Unable to verify Google token right now", code="GOOGLE_VERIFY_FAILED") from exc

    if resp.status_code != 200:
        raise UnauthorizedException("Invalid or expired Google ID token", code="INVALID_GOOGLE_TOKEN")

    claims = resp.json()
    email = (claims.get("email") or "").strip().lower()
    sub = (claims.get("sub") or "").strip()
    email_verified = str(claims.get("email_verified", "")).lower() in ("true", "1")

    if not sub or not email:
        raise UnauthorizedException("Google token missing required identity claims", code="INVALID_GOOGLE_TOKEN")
    if not email_verified:
        raise UnauthorizedException("Google account email is not verified", code="GOOGLE_EMAIL_UNVERIFIED")

    allowed_audiences = [
        aud.strip() for aud in settings.google_client_id.split(",") if aud.strip()
    ]
    if allowed_audiences and claims.get("aud") not in allowed_audiences:
        raise UnauthorizedException("Google token audience mismatch", code="GOOGLE_AUDIENCE_MISMATCH")
    if settings.is_production and not allowed_audiences:
        raise UnauthorizedException("Google OAuth audience is not configured on the server", code="GOOGLE_NOT_CONFIGURED")

    return {
        "firebase_uid": None,
        "sub": sub,
        "email": email,
        "name": (claims.get("name") or "").strip() or None,
        "picture": (claims.get("picture") or "").strip() or None,
    }


def login_user(db: Session, payload: LoginRequest) -> AuthTokenResponse:
    email = payload.email.strip().lower()
    user = db.scalar(select(User).where(User.email == email))
    if user is None or not verify_password(payload.password, user.password_hash):
        raise UnauthorizedException("Invalid email or password", code="INVALID_CREDENTIALS")
    if user.status == AccountStatus.SUSPENDED:
        raise ForbiddenException("Your account has been suspended", code="ACCOUNT_SUSPENDED")
    if user.status == AccountStatus.DEACTIVATED:
        raise ForbiddenException("Your account has been deactivated", code="ACCOUNT_DEACTIVATED")

    user.last_login_at = utc_now()
    access_token, refresh_token = _issue_tokens(db, user)
    db.commit()
    db.refresh(user)

    user_response = UserResponse.model_validate(user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=user_response,
        needs_role_selection=not user_response.is_setup_complete,
    )


def google_sign_in(db: Session, payload: GoogleAuthRequest) -> AuthTokenResponse:
    from app.services import profile_service

    claims = _verify_google_id_token(payload.id_token)
    firebase_uid = claims.get("firebase_uid")
    google_sub = claims["sub"]
    email = claims["email"]
    name = claims["name"]
    picture = claims["picture"]

    user = None
    if firebase_uid:
        user = db.scalar(select(User).where(User.firebase_uid == firebase_uid))
    if user is None:
        user = db.scalar(select(User).where(User.google_sub == google_sub))
    if user is None:
        user = db.scalar(select(User).where(User.email == email))

    if user is not None:
        if user.status == AccountStatus.SUSPENDED:
            raise ForbiddenException("Your account has been suspended", code="ACCOUNT_SUSPENDED")
        if user.status == AccountStatus.DEACTIVATED:
            raise ForbiddenException("Your account has been deactivated", code="ACCOUNT_DEACTIVATED")

        if firebase_uid and user.firebase_uid and user.firebase_uid != firebase_uid:
            raise ConflictException(
                "This email is already linked to a different Google account",
                code="FIREBASE_UID_MISMATCH",
            )
        if firebase_uid and not user.firebase_uid:
            user.firebase_uid = firebase_uid
        if not user.google_sub:
            user.google_sub = google_sub
        if not user.email_verified:
            user.email_verified = True
        if not user.display_name and name:
            user.display_name = name[:120]
        if not user.avatar_url and picture:
            user.avatar_url = picture[:512]
        user.last_login_at = utc_now()
        if payload.timezone and user.timezone == "UTC":
            user.timezone = payload.timezone
    else:
        user = User(
            email=email,
            password_hash=hash_password(secrets.token_urlsafe(32)),
            role=UserRole.CONSUMER,
            status=AccountStatus.ACTIVE,
            email_verified=True,
            auth_provider="google",
            firebase_uid=firebase_uid,
            google_sub=google_sub,
            display_name=name[:120] if name else None,
            avatar_url=picture[:512] if picture else None,
            role_selected=False,
            timezone=payload.timezone or "UTC",
            last_login_at=utc_now(),
        )
        db.add(user)
        db.flush()
        db.add(
            ActivityLog(
                actor_user_id=user.id,
                action="user_google_registered",
                entity_type="user",
                entity_id=user.id,
            )
        )

    access_token, refresh_token = _issue_tokens(db, user)
    db.commit()
    db.refresh(user)

    profiles = profile_service.ensure_legacy_profile_synced(db, user)
    auth_state, active_profile_id = profile_service.compute_auth_state(user, profiles)
    from app.schemas.profiles import UserProfileResponse

    user_response = UserResponse.model_validate(user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=user_response,
        needs_role_selection=auth_state in ("role_not_selected", "registration_incomplete"),
        active_profile_id=active_profile_id,
        auth_state=auth_state,
        profiles=[UserProfileResponse.model_validate(p).model_dump() for p in profiles],
    )


def select_role(db: Session, user: User, payload: SelectRoleRequest) -> AuthTokenResponse:
    if payload.role == UserRole.ADMIN:
        raise ForbiddenException("Administrator role cannot be self-selected")

    already_complete = _is_setup_complete(user)
    if already_complete and user.role != payload.role:
        raise ConflictException("Role has already been selected for this account")

    user.role = payload.role
    user.role_selected = True
    fallback_name = (user.display_name or user.email.split("@")[0]).strip() or "ExpiryX User"

    if payload.role == UserRole.CONSUMER and user.consumer_profile is None:
        db.add(
            ConsumerProfile(
                user_id=user.id,
                full_name=fallback_name[:120],
                avatar_url=user.avatar_url,
                default_currency=settings.default_currency,
            )
        )
    elif payload.role == UserRole.SELLER and user.seller_profile is None:
        seller_profile = SellerProfile(
            user_id=user.id,
            business_name=fallback_name[:150],
            owner_name=fallback_name[:120],
            business_category="Grocery",
            business_address="Pending setup",
            logo_url=user.avatar_url,
            verification_status=VerificationStatus.PENDING,
            default_currency=settings.default_currency,
        )
        db.add(seller_profile)
        db.flush()
        db.add(
            SellerVerification(
                seller_profile_id=seller_profile.id,
                status=VerificationStatus.PENDING,
            )
        )

    db.add(
        ActivityLog(
            actor_user_id=user.id,
            action="user_role_selected",
            entity_type="user",
            entity_id=user.id,
        )
    )
    access_token, refresh_token = _issue_tokens(db, user)
    db.commit()
    db.refresh(user)

    user_response = UserResponse.model_validate(user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=user_response,
        needs_role_selection=not user_response.is_setup_complete,
    )


def authenticate_with_firebase(db: Session, payload: FirebaseAuthRequest) -> AuthTokenResponse:
    """Verify a Firebase ID token and create or retrieve the single ExpiryX account.

    Roles and Firebase UIDs are never accepted from clients.
    New accounts start with role_selected=False so clients show Consumer/Seller onboarding.
    """
    from app.services import profile_service
    from app.schemas.profiles import UserProfileResponse

    decoded = verify_firebase_id_token(payload.id_token)
    firebase_uid: str = decoded["uid"]
    raw_email = decoded.get("email")
    if not raw_email:
        raise UnauthorizedException("Google account must provide an email address", code="EMAIL_REQUIRED")
    email = str(raw_email).strip().lower()
    email_verified = bool(decoded.get("email_verified", False))
    display_name = (decoded.get("name") or email.split("@")[0]).strip()[:120]
    picture = (str(decoded["picture"]).strip()[:512]) if decoded.get("picture") else None
    sign_in_provider = (decoded.get("firebase") or {}).get("sign_in_provider") or "google"

    user = db.scalar(select(User).where(User.firebase_uid == firebase_uid))
    if user is None:
        existing_by_email = db.scalar(select(User).where(User.email == email))
        if existing_by_email is not None:
            if existing_by_email.firebase_uid and existing_by_email.firebase_uid != firebase_uid:
                raise ConflictException(
                    "This email is already linked to a different Google account",
                    code="FIREBASE_UID_MISMATCH",
                )
            if not email_verified:
                raise ForbiddenException(
                    "Verify your email address before linking your Google account",
                    code="EMAIL_NOT_VERIFIED",
                )
            user = existing_by_email
            user.firebase_uid = firebase_uid
            user.email_verified = True
            if user.auth_provider in ("password", "email"):
                user.auth_provider = sign_in_provider
            if not user.display_name and display_name:
                user.display_name = display_name
            if not user.avatar_url and picture:
                user.avatar_url = picture
            if user.consumer_profile and not user.consumer_profile.avatar_url and picture:
                user.consumer_profile.avatar_url = picture
        else:
            user = User(
                firebase_uid=firebase_uid,
                auth_provider=sign_in_provider,
                email=email,
                password_hash=hash_password(secrets.token_urlsafe(32)),
                role=UserRole.CONSUMER,
                role_selected=False,
                display_name=display_name or None,
                avatar_url=picture,
                status=AccountStatus.ACTIVE,
                email_verified=email_verified,
                timezone=(payload.timezone or "UTC").strip()[:64],
                last_login_at=utc_now(),
            )
            db.add(user)
            db.flush()
            db.add(
                ActivityLog(
                    actor_user_id=user.id,
                    action="user_registered_firebase",
                    entity_type="user",
                    entity_id=user.id,
                )
            )
    else:
        # Keep display metadata synced with verified Firebase identity
        if not user.display_name and display_name:
            user.display_name = display_name
        if picture and user.avatar_url != picture:
            user.avatar_url = picture

    if user.status == AccountStatus.SUSPENDED:
        raise ForbiddenException("Your account has been suspended", code="ACCOUNT_SUSPENDED")
    if user.status == AccountStatus.DEACTIVATED:
        raise ForbiddenException("Your account has been deactivated", code="ACCOUNT_DEACTIVATED")

    user.last_login_at = utc_now()
    access_token, refresh_token = _issue_tokens(db, user)
    enqueue_sync_event(
        db,
        event_type="profile.updated",
        entity_type="user",
        entity_id=user.id,
        scope="user",
        target_user_id=user.id,
        payload={"user_id": user.id, "role": user.role.value},
    )
    db.commit()
    db.refresh(user)

    profiles = profile_service.ensure_legacy_profile_synced(db, user)
    auth_state, active_profile_id = profile_service.compute_auth_state(user, profiles)
    user_response = UserResponse.model_validate(user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=user_response,
        needs_role_selection=auth_state in ("role_not_selected", "registration_incomplete"),
        active_profile_id=active_profile_id,
        auth_state=auth_state,
        profiles=[UserProfileResponse.model_validate(p).model_dump() for p in profiles],
    )


def refresh_user_tokens(db: Session, raw_refresh_token: str) -> AuthTokenResponse:
    try:
        payload = decode_token(raw_refresh_token, expected_type="refresh")
    except jwt.ExpiredSignatureError as exc:
        raise UnauthorizedException("Refresh token has expired", code="REFRESH_EXPIRED") from exc
    except jwt.InvalidTokenError as exc:
        raise UnauthorizedException("Invalid refresh token", code="INVALID_REFRESH") from exc

    jti = payload.get("jti")
    user_id = payload.get("sub")
    if not jti or not user_id:
        raise UnauthorizedException("Invalid refresh token payload")

    stored = db.scalar(select(RefreshToken).where(RefreshToken.jti == jti))
    token_hashed = hash_token(raw_refresh_token)
    if stored is None or stored.token_hash != token_hashed:
        raise UnauthorizedException("Refresh token not recognized")

    # Reuse detection: revoke all active sessions for this user
    if stored.revoked_at is not None:
        db.execute(
            update(RefreshToken)
            .where(RefreshToken.user_id == user_id, RefreshToken.revoked_at.is_(None))
            .values(revoked_at=utc_now())
        )
        db.commit()
        raise UnauthorizedException("Refresh token reuse detected. Please log in again.", code="TOKEN_REUSED")

    expires_at = ensure_utc(stored.expires_at)
    if expires_at is None or expires_at <= utc_now():
        raise UnauthorizedException("Refresh token has expired", code="REFRESH_EXPIRED")

    user = db.get(User, user_id)
    if user is None:
        raise UnauthorizedException("User not found")
    if user.status == AccountStatus.SUSPENDED:
        raise ForbiddenException("Account has been suspended")
    if user.status == AccountStatus.DEACTIVATED:
        raise ForbiddenException("Account has been deactivated")

    # Rotate token
    access_token = create_access_token(subject=user.id, role=user.role.value)
    new_refresh, new_jti, new_expires = create_refresh_token(subject=user.id, role=user.role.value)
    stored.revoked_at = utc_now()
    stored.replaced_by_jti = new_jti
    db.add(
        RefreshToken(
            user_id=user.id,
            jti=new_jti,
            token_hash=hash_token(new_refresh),
            expires_at=new_expires,
        )
    )
    db.commit()
    db.refresh(user)

    user_response = UserResponse.model_validate(user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=new_refresh,
        expires_in=settings.access_token_expire_minutes * 60,
        user=user_response,
        needs_role_selection=not user_response.is_setup_complete,
    )


def logout_user(db: Session, user: User, raw_refresh_token: str | None) -> None:
    if raw_refresh_token:
        token_hashed = hash_token(raw_refresh_token)
        stored = db.scalar(
            select(RefreshToken).where(
                RefreshToken.user_id == user.id,
                RefreshToken.token_hash == token_hashed,
                RefreshToken.revoked_at.is_(None),
            )
        )
        if stored:
            stored.revoked_at = utc_now()
    else:
        db.execute(
            update(RefreshToken)
            .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
            .values(revoked_at=utc_now())
        )
    db.commit()


def request_password_reset(db: Session, email_raw: str) -> str | None:
    email = email_raw.strip().lower()
    user = db.scalar(select(User).where(User.email == email))
    if user is None:
        # Avoid account enumeration
        return None
    otp = _issue_otp(db, user, TokenPurpose.PASSWORD_RESET)
    db.commit()
    _send_otp_email(user.email, "Reset your ExpiryX password", otp)
    return otp if not settings.is_production and not settings.smtp_host else None


def reset_password(db: Session, payload: ResetPasswordRequest) -> None:
    email = payload.email.strip().lower()
    user = db.scalar(select(User).where(User.email == email))
    if user is None:
        raise AppException("Invalid verification code or email", status_code=400)

    token = db.scalar(
        select(VerificationToken)
        .where(
            VerificationToken.user_id == user.id,
            VerificationToken.purpose == TokenPurpose.PASSWORD_RESET,
            VerificationToken.consumed_at.is_(None),
        )
        .order_by(VerificationToken.created_at.desc())
    )
    if (
        token is None
        or token.code_hash != hash_token(payload.otp_code.strip())
        or (ensure_utc(token.expires_at) is None or ensure_utc(token.expires_at) <= utc_now())
    ):
        raise AppException("Invalid or expired verification code", status_code=400)

    token.consumed_at = utc_now()
    user.password_hash = hash_password(payload.new_password)
    # Revoke all existing refresh tokens on password reset
    db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=utc_now())
    )
    db.add(
        ActivityLog(
            actor_user_id=user.id,
            action="password_reset",
            entity_type="user",
            entity_id=user.id,
        )
    )
    db.commit()


def verify_email(db: Session, payload: VerifyEmailRequest) -> UserResponse:
    email = payload.email.strip().lower()
    user = db.scalar(select(User).where(User.email == email))
    if user is None:
        raise AppException("Invalid verification code or email", status_code=400)

    token = db.scalar(
        select(VerificationToken)
        .where(
            VerificationToken.user_id == user.id,
            VerificationToken.purpose == TokenPurpose.EMAIL_VERIFICATION,
            VerificationToken.consumed_at.is_(None),
        )
        .order_by(VerificationToken.created_at.desc())
    )
    if (
        token is None
        or token.code_hash != hash_token(payload.otp_code.strip())
        or (ensure_utc(token.expires_at) is None or ensure_utc(token.expires_at) <= utc_now())
    ):
        raise AppException("Invalid or expired verification code", status_code=400)

    token.consumed_at = utc_now()
    user.email_verified = True
    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=user.id,
        scope="user",
        target_user_id=user.id,
        payload={
            "user_id": user.id,
            "role": user.role.value,
            "display_name": user.display_name,
        },
    )
    db.commit()
    db.refresh(user)
    return UserResponse.model_validate(user)


def resend_verification_otp(db: Session, email_raw: str) -> str | None:
    email = email_raw.strip().lower()
    user = db.scalar(select(User).where(User.email == email))
    if user is None or user.email_verified:
        return None
    otp = _issue_otp(db, user, TokenPurpose.EMAIL_VERIFICATION)
    db.commit()
    _send_otp_email(user.email, "Verify your ExpiryX email", otp)
    return otp if not settings.is_production and not settings.smtp_host else None


def update_profile(db: Session, user: User, payload: ProfileUpdateRequest) -> UserResponse:
    if payload.phone is not None:
        user.phone = payload.phone.strip() or None
    if payload.timezone is not None and payload.timezone.strip():
        user.timezone = payload.timezone.strip()

    if user.role == UserRole.CONSUMER and user.consumer_profile:
        cp = user.consumer_profile
        if payload.full_name is not None:
            cp.full_name = payload.full_name.strip()
        if payload.avatar_url is not None:
            cp.avatar_url = payload.avatar_url
    elif user.role == UserRole.SELLER and user.seller_profile:
        sp = user.seller_profile
        if payload.business_name is not None:
            sp.business_name = payload.business_name.strip()
        if payload.owner_name is not None:
            sp.owner_name = payload.owner_name.strip()
        if payload.business_category is not None:
            sp.business_category = payload.business_category.strip()
        if payload.business_address is not None:
            sp.business_address = payload.business_address.strip()
        if payload.logo_url is not None:
            sp.logo_url = payload.logo_url
        if payload.latitude is not None:
            sp.latitude = payload.latitude
        if payload.longitude is not None:
            sp.longitude = payload.longitude
        if payload.verification_document_url is not None:
            sp.verification_document_url = payload.verification_document_url
            sp.verification_status = VerificationStatus.PENDING
            db.add(
                SellerVerification(
                    seller_profile_id=sp.id,
                    document_url=payload.verification_document_url,
                    status=VerificationStatus.PENDING,
                )
            )
    elif user.role == UserRole.ADMIN and user.admin_profile:
        if payload.full_name is not None:
            user.admin_profile.full_name = payload.full_name.strip()

    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=user.id,
        scope="user",
        target_user_id=user.id,
        payload={
            "user_id": user.id,
            "role": user.role.value,
            "display_name": user.display_name,
        },
    )
    db.commit()
    db.refresh(user)
    return UserResponse.model_validate(user)


def update_fcm_token(db: Session, user: User, fcm_token: str) -> None:
    user.fcm_token = fcm_token.strip()
    db.commit()


def get_seller_public_profile(db: Session, seller_user_id: str) -> SellerProfile:
    sp = db.scalar(select(SellerProfile).where(SellerProfile.user_id == seller_user_id))
    if sp is None:
        raise NotFoundException("Seller not found")
    return sp
