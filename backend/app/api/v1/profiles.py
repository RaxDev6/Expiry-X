from fastapi import APIRouter, Depends, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_current_user
from app.models.user import User
from app.schemas.auth import AuthTokenResponse, UserResponse
from app.schemas.common import MessageResponse
from app.schemas.profiles import (
    AuthStateResponse,
    ProfileCreateRequest,
    ProfileUpdateMultiRequest,
    UserProfileResponse,
)
from app.services import profile_service

router = APIRouter(tags=["Multi-Profile Management"])


@router.get("/auth/state", response_model=AuthStateResponse)
def get_auth_state(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> AuthStateResponse:
    profiles = profile_service.ensure_legacy_profile_synced(db, user)
    auth_state, active_id = profile_service.compute_auth_state(user, profiles)
    return AuthStateResponse(
        auth_state=auth_state,
        active_profile_id=active_id,
        active_role=user.role,
        profiles=[UserProfileResponse.model_validate(p) for p in profiles],
        user=UserResponse.model_validate(user).model_dump(),
    )


@router.get("/profiles", response_model=list[UserProfileResponse])
def list_my_profiles(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> list[UserProfileResponse]:
    return profile_service.list_profiles(db, user)


@router.post("/profiles", response_model=AuthTokenResponse, status_code=status.HTTP_201_CREATED)
def create_my_profile(
    payload: ProfileCreateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> AuthTokenResponse:
    _profile, token_resp = profile_service.create_profile(db, user, payload)
    return token_resp


@router.put("/profiles/{profile_id}", response_model=UserProfileResponse)
def update_my_profile(
    profile_id: str,
    payload: ProfileUpdateMultiRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> UserProfileResponse:
    return profile_service.update_profile_multi(db, user, profile_id, payload)


@router.post("/profiles/{profile_id}/switch", response_model=AuthTokenResponse)
def switch_my_profile(
    profile_id: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> AuthTokenResponse:
    return profile_service.switch_active_profile(db, user, profile_id)


@router.delete("/profiles/{profile_id}", response_model=MessageResponse)
def delete_my_profile(
    profile_id: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    profile_service.delete_profile(db, user, profile_id)
    return MessageResponse(message="Profile deleted")
