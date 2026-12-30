import math

from fastapi import APIRouter, Depends, Query, status
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.exceptions import NotFoundException
from app.core.permissions import get_current_user, require_admin
from app.models.enums import NotificationType
from app.models.user import User
from app.schemas.admin import (
    BackgroundJobRunResponse,
    DeviceTokenRegisterRequest,
    DeviceTokenResponse,
    NotificationPreferenceResponse,
    NotificationPreferenceUpdateRequest,
    NotificationResponse,
)
from app.schemas.common import MessageResponse, PaginatedResponse
from app.services import notification_service

router = APIRouter(prefix="/notifications", tags=["Notifications"])


@router.get("", response_model=PaginatedResponse[NotificationResponse])
def list_notifications(
    unread_only: bool = False,
    notification_type: NotificationType | None = Query(default=None, alias="type"),
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=20, ge=1, le=100),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> PaginatedResponse[NotificationResponse]:
    items, total = notification_service.list_notifications(
        db,
        user.id,
        page=page,
        page_size=page_size,
        unread_only=unread_only,
        notification_type=notification_type,
    )
    return PaginatedResponse(
        items=[NotificationResponse.model_validate(n) for n in items],
        total=total,
        page=page,
        page_size=page_size,
        total_pages=max(1, math.ceil(total / page_size)) if page_size > 0 else 1,
    )


@router.get("/unread-count", response_model=dict)
def get_unread_count(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> dict:
    return {"unread_count": notification_service.unread_count(db, user.id)}


@router.put("/{notification_id}/read", response_model=NotificationResponse)
def mark_read(
    notification_id: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> NotificationResponse:
    notif = notification_service.mark_read(db, user.id, notification_id)
    if notif is None:
        raise NotFoundException("Notification not found")
    return NotificationResponse.model_validate(notif)


@router.post("/read-all", response_model=MessageResponse)
def mark_all_read(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    count = notification_service.mark_all_read(db, user.id)
    return MessageResponse(message=f"Marked {count} notifications as read")


@router.get("/preferences", response_model=NotificationPreferenceResponse)
def get_preferences(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> NotificationPreferenceResponse:
    return notification_service.get_preferences_response(db, user.id)


@router.put("/preferences", response_model=NotificationPreferenceResponse)
def update_preferences(
    payload: NotificationPreferenceUpdateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> NotificationPreferenceResponse:
    return notification_service.update_preferences(db, user.id, payload)


@router.get("/devices", response_model=list[DeviceTokenResponse])
def list_devices(
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> list[DeviceTokenResponse]:
    return notification_service.list_user_devices(db, user.id)


@router.post("/devices", response_model=DeviceTokenResponse, status_code=status.HTTP_201_CREATED)
def register_device(
    payload: DeviceTokenRegisterRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> DeviceTokenResponse:
    return notification_service.register_device_token(db, user.id, payload)


@router.delete("/devices/{token}", response_model=MessageResponse)
def unregister_device(
    token: str,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> MessageResponse:
    removed = notification_service.unregister_device_token(db, user.id, token)
    if not removed:
        raise NotFoundException("Device token not found")
    return MessageResponse(message="Device unregistered")


@router.get("/jobs", response_model=list[BackgroundJobRunResponse])
def list_background_jobs(
    limit: int = Query(default=50, ge=1, le=200),
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> list[BackgroundJobRunResponse]:
    runs = notification_service.list_job_runs(db, limit=limit)
    return [BackgroundJobRunResponse.model_validate(r) for r in runs]
