from datetime import date

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import get_current_user
from app.models.enums import UserRole
from app.models.user import User
from app.services import admin_service, consumer_service, seller_service

router = APIRouter(prefix="/analytics", tags=["Analytics"])


@router.get("")
def get_role_analytics(
    start_date: date | None = None,
    end_date: date | None = None,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if user.role == UserRole.CONSUMER:
        return consumer_service.get_analytics(db, user, start_date=start_date, end_date=end_date)
    if user.role == UserRole.SELLER:
        return seller_service.get_analytics(db, user, start_date=start_date, end_date=end_date)
    return admin_service.get_platform_stats(db)
