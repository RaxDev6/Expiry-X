from datetime import datetime
from typing import Any

from pydantic import BaseModel, Field, field_validator

from app.models.enums import UserRole
from app.schemas.common import ORMModel


class UserProfileResponse(ORMModel):
    id: str
    user_id: str
    role: UserRole
    profile_name: str
    avatar_url: str | None = None
    phone: str | None = None
    registration_complete: bool
    is_default: bool
    preferences_json: str | None = None
    business_name: str | None = None
    owner_name: str | None = None
    business_category: str | None = None
    business_address: str | None = None
    created_at: datetime
    updated_at: datetime


class ProfileCreateRequest(BaseModel):
    role: UserRole
    profile_name: str = Field(min_length=2, max_length=120)
    avatar_url: str | None = Field(default=None, max_length=512)
    phone: str | None = Field(default=None, max_length=32)
    registration_complete: bool = True
    preferences_json: str | None = None
    # Seller-specific optional fields
    business_name: str | None = Field(default=None, max_length=150)
    owner_name: str | None = Field(default=None, max_length=120)
    business_category: str | None = Field(default=None, max_length=80)
    business_address: str | None = Field(default=None, max_length=500)

    @field_validator("role")
    @classmethod
    def disallow_admin(cls, v: UserRole) -> UserRole:
        if v == UserRole.ADMIN:
            raise ValueError("Cannot create an administrator profile")
        return v


class ProfileUpdateMultiRequest(BaseModel):
    profile_name: str | None = Field(default=None, min_length=2, max_length=120)
    avatar_url: str | None = Field(default=None, max_length=512)
    phone: str | None = Field(default=None, max_length=32)
    registration_complete: bool | None = None
    preferences_json: str | None = None
    business_name: str | None = Field(default=None, max_length=150)
    owner_name: str | None = Field(default=None, max_length=120)
    business_category: str | None = Field(default=None, max_length=80)
    business_address: str | None = Field(default=None, max_length=500)


class AuthStateResponse(BaseModel):
    auth_state: str  # profile_incomplete | role_not_selected | registration_incomplete | multiple_profiles | ready
    active_profile_id: str | None = None
    active_role: UserRole
    profiles: list[UserProfileResponse] = []
    user: dict[str, Any]
