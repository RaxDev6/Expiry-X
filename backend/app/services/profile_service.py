"""Multi-profile management and ownership-enforced profile switching service."""
from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.exceptions import AppException, ForbiddenException, NotFoundException
from app.core.realtime import EVENT_PROFILE_UPDATED, enqueue_sync_event
from app.core.security import create_access_token, create_refresh_token, hash_token
from app.models.enums import UserRole, VerificationStatus
from app.models.user import (
    ConsumerProfile,
    RefreshToken,
    SellerProfile,
    SellerVerification,
    User,
    UserProfile,
)
from app.schemas.auth import AuthTokenResponse, UserResponse
from app.schemas.profiles import (
    ProfileCreateRequest,
    ProfileUpdateMultiRequest,
    UserProfileResponse,
)


def _sync_legacy_role_profile(db: Session, user: User, profile: UserProfile) -> None:
    """Keep legacy ConsumerProfile/SellerProfile synced with the selected profile."""
    if profile.role == UserRole.CONSUMER:
        if user.consumer_profile is None:
            db.add(
                ConsumerProfile(
                    user_id=user.id,
                    full_name=profile.profile_name[:120],
                    avatar_url=profile.avatar_url,
                    default_currency=settings.default_currency,
                )
            )
        else:
            user.consumer_profile.full_name = profile.profile_name[:120]
            if profile.avatar_url:
                user.consumer_profile.avatar_url = profile.avatar_url
    elif profile.role == UserRole.SELLER:
        biz_name = (profile.business_name or profile.profile_name)[:150]
        owner = (profile.owner_name or profile.profile_name)[:120]
        cat = (profile.business_category or "Grocery")[:80]
        addr = (profile.business_address or "Pending setup")[:500]
        if user.seller_profile is None:
            sp = SellerProfile(
                user_id=user.id,
                business_name=biz_name,
                owner_name=owner,
                business_category=cat,
                business_address=addr,
                logo_url=profile.avatar_url,
                verification_status=VerificationStatus.PENDING,
                default_currency=settings.default_currency,
            )
            db.add(sp)
            db.flush()
            db.add(
                SellerVerification(
                    seller_profile_id=sp.id,
                    status=VerificationStatus.PENDING,
                )
            )
        else:
            user.seller_profile.business_name = biz_name
            user.seller_profile.owner_name = owner
            user.seller_profile.business_category = cat
            user.seller_profile.business_address = addr
            if profile.avatar_url:
                user.seller_profile.logo_url = profile.avatar_url
    if profile.phone is not None:
        user.phone = profile.phone


def ensure_legacy_profile_synced(db: Session, user: User) -> list[UserProfile]:
    """Ensure existing single-role users appear seamlessly in user_profiles."""
    profiles = list(
        db.scalars(
            select(UserProfile)
            .where(UserProfile.user_id == user.id)
            .order_by(UserProfile.created_at.asc())
        ).all()
    )
    if profiles or not user.role_selected:
        return profiles

    if user.role == UserRole.CONSUMER and user.consumer_profile is not None:
        p = UserProfile(
            user_id=user.id,
            role=UserRole.CONSUMER,
            profile_name=user.consumer_profile.full_name,
            avatar_url=user.consumer_profile.avatar_url or user.avatar_url,
            phone=user.phone,
            registration_complete=True,
            is_default=True,
        )
        db.add(p)
        db.commit()
        db.refresh(p)
        return [p]

    if user.role == UserRole.SELLER and user.seller_profile is not None:
        sp = user.seller_profile
        p = UserProfile(
            user_id=user.id,
            role=UserRole.SELLER,
            profile_name=sp.business_name,
            avatar_url=sp.logo_url or user.avatar_url,
            phone=user.phone,
            registration_complete=sp.business_address != "Pending setup",
            is_default=True,
            business_name=sp.business_name,
            owner_name=sp.owner_name,
            business_category=sp.business_category,
            business_address=sp.business_address,
        )
        db.add(p)
        db.commit()
        db.refresh(p)
        return [p]

    return []


def compute_auth_state(user: User, profiles: list[UserProfile]) -> tuple[str, str | None]:
    if user.role == UserRole.ADMIN:
        return "ready", None
    if not profiles:
        if not user.role_selected:
            return "role_not_selected", None
        return "registration_incomplete", None
    if len(profiles) > 1:
        default_p = next((p for p in profiles if p.is_default), profiles[0])
        return "multiple_profiles", default_p.id
    only = profiles[0]
    if not only.registration_complete:
        return "registration_incomplete", only.id
    return "ready", only.id


def list_profiles(db: Session, user: User) -> list[UserProfileResponse]:
    profiles = ensure_legacy_profile_synced(db, user)
    return [UserProfileResponse.model_validate(p) for p in profiles]


def get_owned_profile(db: Session, user: User, profile_id: str) -> UserProfile:
    profile = db.scalar(
        select(UserProfile).where(
            UserProfile.id == profile_id,
            UserProfile.user_id == user.id,
        )
    )
    if profile is None:
        raise NotFoundException("Profile not found")
    return profile


def create_profile(
    db: Session, user: User, payload: ProfileCreateRequest
) -> tuple[UserProfileResponse, AuthTokenResponse]:
    if payload.role == UserRole.ADMIN:
        raise ForbiddenException("Administrator profiles cannot be self-created")
    if payload.role == UserRole.SELLER:
        if payload.registration_complete:
            missing = [
                k
                for k, v in (
                    ("business_name", payload.business_name),
                    ("owner_name", payload.owner_name),
                    ("business_address", payload.business_address),
                )
                if not v or not v.strip()
            ]
            if missing:
                raise AppException(
                    f"Missing seller profile fields: {', '.join(missing)}",
                    status_code=422,
                )

    existing = ensure_legacy_profile_synced(db, user)
    is_first = len(existing) == 0

    profile = UserProfile(
        user_id=user.id,
        role=payload.role,
        profile_name=payload.profile_name.strip(),
        avatar_url=payload.avatar_url or user.avatar_url,
        phone=payload.phone.strip() if payload.phone else user.phone,
        registration_complete=payload.registration_complete,
        is_default=is_first,
        preferences_json=payload.preferences_json,
        business_name=payload.business_name.strip() if payload.business_name else None,
        owner_name=payload.owner_name.strip() if payload.owner_name else None,
        business_category=payload.business_category.strip() if payload.business_category else None,
        business_address=payload.business_address.strip() if payload.business_address else None,
    )
    db.add(profile)
    db.flush()

    user.role = profile.role
    user.role_selected = True
    _sync_legacy_role_profile(db, user, profile)

    access_token = create_access_token(
        subject=user.id,
        role=profile.role.value,
        extra_claims={"profile_id": profile.id},
    )
    refresh_token, jti, expires_at = create_refresh_token(subject=user.id, role=profile.role.value)
    db.add(
        RefreshToken(
            user_id=user.id,
            jti=jti,
            token_hash=hash_token(refresh_token),
            expires_at=expires_at,
            active_profile_id=profile.id,
        )
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=profile.id,
        scope="user",
        target_user_id=user.id,
        payload={
            "user_id": user.id,
            "profile_id": profile.id,
            "role": profile.role.value,
            "action": "created",
        },
    )
    db.commit()
    db.refresh(profile)
    db.refresh(user)

    all_profiles = list_profiles(db, user)
    token_resp = AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=UserResponse.model_validate(user),
        needs_role_selection=False,
        active_profile_id=profile.id,
        auth_state="ready" if profile.registration_complete else "registration_incomplete",
        profiles=[p.model_dump() for p in all_profiles],
    )
    return UserProfileResponse.model_validate(profile), token_resp


def update_profile_multi(
    db: Session, user: User, profile_id: str, payload: ProfileUpdateMultiRequest
) -> UserProfileResponse:
    profile = get_owned_profile(db, user, profile_id)
    if payload.profile_name is not None:
        profile.profile_name = payload.profile_name.strip()
    if payload.avatar_url is not None:
        profile.avatar_url = payload.avatar_url
    if payload.phone is not None:
        profile.phone = payload.phone.strip() or None
    if payload.registration_complete is not None:
        profile.registration_complete = payload.registration_complete
    if payload.preferences_json is not None:
        profile.preferences_json = payload.preferences_json
    if payload.business_name is not None:
        profile.business_name = payload.business_name.strip() or None
    if payload.owner_name is not None:
        profile.owner_name = payload.owner_name.strip() or None
    if payload.business_category is not None:
        profile.business_category = payload.business_category.strip() or None
    if payload.business_address is not None:
        profile.business_address = payload.business_address.strip() or None

    if user.role == profile.role:
        _sync_legacy_role_profile(db, user, profile)

    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=profile.id,
        scope="user",
        target_user_id=user.id,
        payload={
            "user_id": user.id,
            "profile_id": profile.id,
            "role": profile.role.value,
            "action": "updated",
        },
    )
    db.commit()
    db.refresh(profile)
    return UserProfileResponse.model_validate(profile)


def switch_active_profile(db: Session, user: User, profile_id: str) -> AuthTokenResponse:
    profile = get_owned_profile(db, user, profile_id)
    # Mark selected profile as default for convenience on next login
    db.execute(
        update(UserProfile)
        .where(UserProfile.user_id == user.id)
        .values(is_default=False)
    )
    profile.is_default = True
    user.role = profile.role
    user.role_selected = True
    _sync_legacy_role_profile(db, user, profile)

    access_token = create_access_token(
        subject=user.id,
        role=profile.role.value,
        extra_claims={"profile_id": profile.id},
    )
    refresh_token, jti, expires_at = create_refresh_token(subject=user.id, role=profile.role.value)
    db.add(
        RefreshToken(
            user_id=user.id,
            jti=jti,
            token_hash=hash_token(refresh_token),
            expires_at=expires_at,
            active_profile_id=profile.id,
        )
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_PROFILE_UPDATED,
        entity_type="profile",
        entity_id=profile.id,
        scope="user",
        target_user_id=user.id,
        payload={
            "user_id": user.id,
            "profile_id": profile.id,
            "role": profile.role.value,
            "action": "switched",
        },
    )
    db.commit()
    db.refresh(user)

    all_profiles = list_profiles(db, user)
    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        expires_in=settings.access_token_expire_minutes * 60,
        user=UserResponse.model_validate(user),
        needs_role_selection=False,
        active_profile_id=profile.id,
        auth_state="ready" if profile.registration_complete else "registration_incomplete",
        profiles=[p.model_dump() for p in all_profiles],
    )


def delete_profile(db: Session, user: User, profile_id: str) -> None:
    profile = get_owned_profile(db, user, profile_id)
    remaining = db.scalars(
        select(UserProfile).where(
            UserProfile.user_id == user.id,
            UserProfile.id != profile_id,
        )
    ).all()
    if not remaining:
        raise ForbiddenException("Cannot delete your only ExpiryX profile")
    db.delete(profile)
    if profile.is_default:
        remaining[0].is_default = True
        user.role = remaining[0].role
    db.commit()
