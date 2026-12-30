import math

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.exceptions import NotFoundException
from app.core.permissions import get_current_user, require_admin
from app.models.user import User
from app.schemas.admin import (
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
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=20, ge=1, le=100),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> PaginatedResponse[NotificationResponse]:
    items, total = notification_service.list_notifications(
        db, user.id, page=page, page_size=page_size, unread_only=unread_only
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


@router.post("/trigger-scan", response_model=dict)
def trigger_reminder_scan(
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> dict:
    """Admin-only manual trigger for the idempotent expiry/low-stock reminder scan."""
    return notification_service.run_expiry_notification_scan(db)
