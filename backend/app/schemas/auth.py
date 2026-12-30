from datetime import datetime

from pydantic import BaseModel, EmailStr, Field, field_validator, model_validator

from app.models.enums import AccountStatus, UserRole, VerificationStatus
from app.schemas.common import ORMModel


class ConsumerRegisterRequest(BaseModel):
    full_name: str = Field(min_length=2, max_length=120)
    email: EmailStr
    phone: str | None = Field(default=None, max_length=32)
    password: str = Field(min_length=8, max_length=128)
    confirm_password: str = Field(min_length=8, max_length=128)
    avatar_url: str | None = Field(default=None, max_length=512)
    timezone: str = Field(default="UTC", max_length=64)

    @field_validator("confirm_password")
    @classmethod
    def passwords_match(cls, v: str, info):
        pw = info.data.get("password")
        if pw is not None and v != pw:
            raise ValueError("Passwords do not match")
        return v


class SellerRegisterRequest(BaseModel):
    business_name: str = Field(min_length=2, max_length=150)
    owner_name: str = Field(min_length=2, max_length=120)
    email: EmailStr
    phone: str = Field(min_length=5, max_length=32)
    business_category: str = Field(min_length=2, max_length=80)
    business_address: str = Field(min_length=5, max_length=500)
    password: str = Field(min_length=8, max_length=128)
    confirm_password: str | None = Field(default=None, min_length=8, max_length=128)
    verification_document_url: str | None = Field(default=None, max_length=512)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)
    timezone: str = Field(default="UTC", max_length=64)

    @field_validator("confirm_password")
    @classmethod
    def check_confirm(cls, v: str | None, info):
        pw = info.data.get("password")
        if v is not None and pw is not None and v != pw:
            raise ValueError("Passwords do not match")
        return v


class RegisterRequest(BaseModel):
    """Unified registration payload supporting both consumer and seller roles."""

    role: UserRole
    email: EmailStr
    password: str = Field(min_length=8, max_length=128)
    confirm_password: str = Field(min_length=8, max_length=128)
    phone: str | None = Field(default=None, max_length=32)
    timezone: str = Field(default="UTC", max_length=64)

    # Consumer fields
    full_name: str | None = Field(default=None, max_length=120)
    avatar_url: str | None = Field(default=None, max_length=512)

    # Seller fields
    business_name: str | None = Field(default=None, max_length=150)
    owner_name: str | None = Field(default=None, max_length=120)
    business_category: str | None = Field(default=None, max_length=80)
    business_address: str | None = Field(default=None, max_length=500)
    verification_document_url: str | None = Field(default=None, max_length=512)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)

    @field_validator("confirm_password")
    @classmethod
    def passwords_match(cls, v: str, info):
        pw = info.data.get("password")
        if pw is not None and v != pw:
            raise ValueError("Passwords do not match")
        return v


class LoginRequest(BaseModel):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)


class FirebaseAuthRequest(BaseModel):
    """Exchange a verified Firebase ID token for ExpiryX JWT tokens.

    Roles are never accepted from clients.
    """

    id_token: str = Field(min_length=20)
    timezone: str = Field(default="UTC", max_length=64)


class GoogleAuthRequest(BaseModel):
    id_token: str = Field(min_length=10, max_length=4096)
    timezone: str = Field(default="UTC", max_length=64)


class SelectRoleRequest(BaseModel):
    role: UserRole

    @field_validator("role")
    @classmethod
    def disallow_admin(cls, v: UserRole) -> UserRole:
        if v == UserRole.ADMIN:
            raise ValueError("Role must be consumer or seller")
        return v


class RefreshTokenRequest(BaseModel):
    refresh_token: str = Field(min_length=10)


class LogoutRequest(BaseModel):
    refresh_token: str | None = None


class ForgotPasswordRequest(BaseModel):
    email: EmailStr


class ResetPasswordRequest(BaseModel):
    email: EmailStr
    otp_code: str = Field(min_length=4, max_length=10)
    new_password: str = Field(min_length=8, max_length=128)


class VerifyEmailRequest(BaseModel):
    email: EmailStr
    otp_code: str = Field(min_length=4, max_length=10)


class ResendOtpRequest(BaseModel):
    email: EmailStr


class UpdateFcmTokenRequest(BaseModel):
    fcm_token: str = Field(min_length=5, max_length=512)


class ProfileUpdateRequest(BaseModel):
    full_name: str | None = Field(default=None, min_length=2, max_length=120)
    phone: str | None = Field(default=None, max_length=32)
    timezone: str | None = Field(default=None, max_length=64)
    avatar_url: str | None = Field(default=None, max_length=512)
    business_name: str | None = Field(default=None, min_length=2, max_length=150)
    owner_name: str | None = Field(default=None, min_length=2, max_length=120)
    business_category: str | None = Field(default=None, max_length=80)
    business_address: str | None = Field(default=None, max_length=500)
    logo_url: str | None = Field(default=None, max_length=512)
    verification_document_url: str | None = Field(default=None, max_length=512)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)


class ConsumerProfileResponse(ORMModel):
    full_name: str
    avatar_url: str | None = None
    default_currency: str = "USD"


class SellerProfileResponse(ORMModel):
    id: str
    business_name: str
    owner_name: str
    business_category: str
    business_address: str
    logo_url: str | None = None
    latitude: float | None = None
    longitude: float | None = None
    verification_status: VerificationStatus
    verification_document_url: str | None = None
    default_currency: str = "USD"


class AdminProfileResponse(ORMModel):
    full_name: str
    department: str


class UserResponse(ORMModel):
    id: str
    firebase_uid: str | None = None
    auth_provider: str = "password"
    email: str
    phone: str | None = None
    role: UserRole
    status: AccountStatus
    email_verified: bool
    auth_provider: str = "email"
    firebase_uid: str | None = None
    role_selected: bool = True
    is_setup_complete: bool = True
    display_name: str | None = None
    avatar_url: str | None = None
    timezone: str
    last_login_at: datetime | None = None
    created_at: datetime
    consumer_profile: ConsumerProfileResponse | None = None
    seller_profile: SellerProfileResponse | None = None
    admin_profile: AdminProfileResponse | None = None

    @model_validator(mode="after")
    def compute_setup_complete(self) -> "UserResponse":
        if self.role == UserRole.ADMIN:
            self.is_setup_complete = True
        elif not self.role_selected:
            self.is_setup_complete = False
        elif self.role == UserRole.CONSUMER:
            self.is_setup_complete = self.consumer_profile is not None
        elif self.role == UserRole.SELLER:
            self.is_setup_complete = self.seller_profile is not None
        else:
            self.is_setup_complete = False
        return self


class AuthTokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserResponse
    needs_role_selection: bool = False
    active_profile_id: str | None = None
    auth_state: str = "ready"
    profiles: list[dict] = []
    dev_verification_otp: str | None = None


class DevOtpResponse(BaseModel):
    message: str
    dev_otp: str | None = None
