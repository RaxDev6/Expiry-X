from fastapi import APIRouter, Depends, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_current_user
from app.core.rate_limit import rate_limit_auth
from app.core.realtime import realtime_manager
from app.models.user import User
from app.schemas.auth import (
    AuthTokenResponse,
    DevOtpResponse,
    FirebaseAuthRequest,
    ForgotPasswordRequest,
    GoogleAuthRequest,
    LoginRequest,
    LogoutRequest,
    ProfileUpdateRequest,
    RefreshTokenRequest,
    RegisterRequest,
    ResendOtpRequest,
    ResetPasswordRequest,
    SelectRoleRequest,
    UpdateFcmTokenRequest,
    UserResponse,
    VerifyEmailRequest,
)
from app.schemas.common import MessageResponse
from app.services import auth_service

router = APIRouter(prefix="/auth", tags=["Authentication"])


@router.post(
    "/register",
    response_model=AuthTokenResponse,
    status_code=status.HTTP_201_CREATED,
    dependencies=[Depends(rate_limit_auth)],
)
def register(payload: RegisterRequest, db: Session = Depends(get_db)) -> AuthTokenResponse:
    return auth_service.register_user(db, payload)


@router.post(
    "/login",
    response_model=AuthTokenResponse,
    dependencies=[Depends(rate_limit_auth)],
)
def login(payload: LoginRequest, db: Session = Depends(get_db)) -> AuthTokenResponse:
    return auth_service.login_user(db, payload)


@router.post(
    "/google",
    response_model=AuthTokenResponse,
    dependencies=[Depends(rate_limit_auth)],
)
def google_sign_in(payload: GoogleAuthRequest, db: Session = Depends(get_db)) -> AuthTokenResponse:
    return auth_service.google_sign_in(db, payload)


@router.post(
    "/firebase",
    response_model=AuthTokenResponse,
    dependencies=[Depends(rate_limit_auth)],
)
def firebase_sign_in(
    payload: FirebaseAuthRequest, db: Session = Depends(get_db)
) -> AuthTokenResponse:
    return auth_service.authenticate_with_firebase(db, payload)


@router.post("/role", response_model=AuthTokenResponse)
def select_role(
    payload: SelectRoleRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> AuthTokenResponse:
    return auth_service.select_role(db, user, payload)


@router.post(
    "/refresh",
    response_model=AuthTokenResponse,
    dependencies=[Depends(rate_limit_auth)],
)
def refresh_tokens(
    payload: RefreshTokenRequest, db: Session = Depends(get_db)
) -> AuthTokenResponse:
    return auth_service.refresh_user_tokens(db, payload.refresh_token)


@router.post("/logout", response_model=MessageResponse)
def logout(
    payload: LogoutRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    auth_service.logout_user(db, user, payload.refresh_token)
    return MessageResponse(message="Logged out successfully")


@router.get("/me", response_model=UserResponse)
def get_me(user: User = Depends(get_current_user)) -> UserResponse:
    return UserResponse.model_validate(user)


@router.put("/profile", response_model=UserResponse)
def update_profile(
    payload: ProfileUpdateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> UserResponse:
    res = auth_service.update_profile(db, user, payload)
    realtime_manager.notify_user(user.id, "profile_changed", user.id)
    return res


@router.post("/verify-email", response_model=UserResponse, dependencies=[Depends(rate_limit_auth)])
def verify_email(payload: VerifyEmailRequest, db: Session = Depends(get_db)) -> UserResponse:
    return auth_service.verify_email(db, payload)


@router.post("/resend-otp", response_model=DevOtpResponse, dependencies=[Depends(rate_limit_auth)])
def resend_otp(payload: ResendOtpRequest, db: Session = Depends(get_db)) -> DevOtpResponse:
    otp = auth_service.resend_verification_otp(db, payload.email)
    return DevOtpResponse(message="If the account is unverified, a verification code has been sent.", dev_otp=otp)


@router.post("/forgot-password", response_model=DevOtpResponse, dependencies=[Depends(rate_limit_auth)])
def forgot_password(payload: ForgotPasswordRequest, db: Session = Depends(get_db)) -> DevOtpResponse:
    otp = auth_service.request_password_reset(db, payload.email)
    return DevOtpResponse(
        message="If an account matches that email, a password reset code has been sent.",
        dev_otp=otp,
    )


@router.post("/reset-password", response_model=MessageResponse, dependencies=[Depends(rate_limit_auth)])
def reset_password(payload: ResetPasswordRequest, db: Session = Depends(get_db)) -> MessageResponse:
    auth_service.reset_password(db, payload)
    return MessageResponse(message="Password has been reset. Please log in again.")


@router.put("/fcm-token", response_model=MessageResponse)
def update_fcm_token(
    payload: UpdateFcmTokenRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    auth_service.update_fcm_token(db, user, payload.fcm_token)
    return MessageResponse(message="Device token updated")
