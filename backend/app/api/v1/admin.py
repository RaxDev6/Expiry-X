from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.permissions import require_admin
from app.models.enums import UserRole
from app.models.user import User
from app.schemas.admin import (
    AdminAccountStatusUpdateRequest,
    AdminPlatformStatsResponse,
    AdminReportUpdateRequest,
    AdminSellerVerificationRequest,
    AdminUserItemResponse,
    AppConfigResponse,
    AppConfigUpdateRequest,
    ProductReportResponse,
)
from app.schemas.common import (
    CategoryCreateRequest,
    CategoryResponse,
    CategoryUpdateRequest,
    MessageResponse,
)
from app.services import admin_service

router = APIRouter(prefix="/admin", tags=["Administration"])


@router.get("/stats", response_model=AdminPlatformStatsResponse)
def get_stats(
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> AdminPlatformStatsResponse:
    return admin_service.get_platform_stats(db)


@router.get("/users", response_model=list[AdminUserItemResponse])
def list_users(
    role: UserRole | None = Query(default=None),
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> list[AdminUserItemResponse]:
    return admin_service.list_users(db, role=role)


@router.put("/users/{user_id}/status", response_model=AdminUserItemResponse)
def update_user_status(
    user_id: str,
    payload: AdminAccountStatusUpdateRequest,
    admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> AdminUserItemResponse:
    return admin_service.update_account_status(db, admin, user_id, payload)


@router.put("/sellers/{seller_user_id}/verification", response_model=AdminUserItemResponse)
def verify_seller(
    seller_user_id: str,
    payload: AdminSellerVerificationRequest,
    admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> AdminUserItemResponse:
    return admin_service.verify_seller(db, admin, seller_user_id, payload)


@router.post("/categories", response_model=CategoryResponse)
def create_category(
    payload: CategoryCreateRequest,
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> CategoryResponse:
    return admin_service.create_category(db, payload)


@router.put("/categories/{category_id}", response_model=CategoryResponse)
def update_category(
    category_id: str,
    payload: CategoryUpdateRequest,
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> CategoryResponse:
    return admin_service.update_category(db, category_id, payload)


@router.get("/reports", response_model=list[ProductReportResponse])
def list_reports(
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> list[ProductReportResponse]:
    return admin_service.list_reports(db)


@router.put("/reports/{report_id}", response_model=ProductReportResponse)
def update_report(
    report_id: str,
    payload: AdminReportUpdateRequest,
    admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> ProductReportResponse:
    return admin_service.update_report(db, admin, report_id, payload)


@router.delete("/deals/{deal_id}", response_model=MessageResponse)
def remove_deal(
    deal_id: str,
    reason: str = Query(default="Policy violation"),
    admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> MessageResponse:
    admin_service.remove_deal(db, admin, deal_id, reason)
    return MessageResponse(message="Deal removed by administrator")


@router.get("/config", response_model=list[AppConfigResponse])
def list_config(
    _admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> list[AppConfigResponse]:
    return admin_service.list_configs(db)


@router.put("/config/{key}", response_model=AppConfigResponse)
def update_config(
    key: str,
    payload: AppConfigUpdateRequest,
    admin: User = Depends(require_admin),
    db: Session = Depends(get_db),
) -> AppConfigResponse:
    return admin_service.update_config(db, admin, key, payload)
