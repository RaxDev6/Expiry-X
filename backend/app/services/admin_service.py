"""Administrator platform management, verification, moderation, and config service."""
import re

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.exceptions import ConflictException, NotFoundException
from app.core.realtime import EVENT_DEAL_DELETED, enqueue_sync_event
from app.models.catalog import ProductCategory
from app.models.consumer import ConsumerProduct
from app.models.enums import (
    AccountStatus,
    DealStatus,
    NotificationType,
    ReportStatus,
    UserRole,
    VerificationStatus,
)
from app.models.seller import Deal, Inventory, Order
from app.models.system import ActivityLog, AppConfig, ProductReport
from app.models.user import SellerProfile, SellerVerification, User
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
from app.schemas.common import CategoryCreateRequest, CategoryResponse, CategoryUpdateRequest
from app.services.notification_service import create_notification
from app.utils.time import utc_now


def _slugify(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", name.strip().lower()).strip("-")


def get_platform_stats(db: Session) -> AdminPlatformStatsResponse:
    total_users = db.scalar(select(func.count(User.id))) or 0
    total_consumers = db.scalar(select(func.count(User.id)).where(User.role == UserRole.CONSUMER)) or 0
    total_sellers = db.scalar(select(func.count(User.id)).where(User.role == UserRole.SELLER)) or 0
    pending_ver = (
        db.scalar(
            select(func.count(SellerProfile.id)).where(
                SellerProfile.verification_status == VerificationStatus.PENDING
            )
        )
        or 0
    )
    suspended = (
        db.scalar(select(func.count(User.id)).where(User.status == AccountStatus.SUSPENDED)) or 0
    )
    total_cp = db.scalar(select(func.count(ConsumerProduct.id))) or 0
    total_inv = db.scalar(select(func.count(Inventory.id))) or 0
    active_deals = db.scalar(select(func.count(Deal.id)).where(Deal.status == DealStatus.ACTIVE)) or 0
    open_reports = (
        db.scalar(select(func.count(ProductReport.id)).where(ProductReport.status == ReportStatus.OPEN))
        or 0
    )
    total_orders = db.scalar(select(func.count(Order.id))) or 0

    return AdminPlatformStatsResponse(
        total_users=total_users,
        total_consumers=total_consumers,
        total_sellers=total_sellers,
        pending_seller_verifications=pending_ver,
        suspended_accounts=suspended,
        total_consumer_products=total_cp,
        total_seller_inventory_items=total_inv,
        active_deals=active_deals,
        open_reports=open_reports,
        total_orders=total_orders,
    )


def list_users(db: Session, role: UserRole | None = None) -> list[AdminUserItemResponse]:
    query = select(User)
    if role is not None:
        query = query.where(User.role == role)
    users = db.scalars(query.order_by(User.created_at.desc())).all()
    results = []
    for u in users:
        display_name = u.email
        business_name = None
        ver_status = None
        if u.role == UserRole.CONSUMER and u.consumer_profile:
            display_name = u.consumer_profile.full_name
        elif u.role == UserRole.SELLER and u.seller_profile:
            display_name = u.seller_profile.owner_name
            business_name = u.seller_profile.business_name
            ver_status = u.seller_profile.verification_status
        elif u.role == UserRole.ADMIN and u.admin_profile:
            display_name = u.admin_profile.full_name
        results.append(
            AdminUserItemResponse(
                id=u.id,
                email=u.email,
                phone=u.phone,
                role=u.role,
                status=u.status,
                email_verified=u.email_verified,
                display_name=display_name,
                business_name=business_name,
                verification_status=ver_status,
                created_at=u.created_at,
            )
        )
    return results


def update_account_status(
    db: Session, admin: User, user_id: str, payload: AdminAccountStatusUpdateRequest
) -> AdminUserItemResponse:
    user = db.get(User, user_id)
    if user is None:
        raise NotFoundException("User not found")
    user.status = payload.status
    db.add(
        ActivityLog(
            actor_user_id=admin.id,
            action=f"account_status_{payload.status.value}",
            entity_type="user",
            entity_id=user.id,
            metadata_json=payload.reason,
        )
    )
    db.commit()
    db.refresh(user)
    return list_users(db, role=None)[0] if False else AdminUserItemResponse(
        id=user.id,
        email=user.email,
        phone=user.phone,
        role=user.role,
        status=user.status,
        email_verified=user.email_verified,
        display_name=(
            user.consumer_profile.full_name
            if user.consumer_profile
            else (user.seller_profile.owner_name if user.seller_profile else user.email)
        ),
        business_name=user.seller_profile.business_name if user.seller_profile else None,
        verification_status=user.seller_profile.verification_status if user.seller_profile else None,
        created_at=user.created_at,
    )


def verify_seller(
    db: Session, admin: User, seller_user_id: str, payload: AdminSellerVerificationRequest
) -> AdminUserItemResponse:
    user = db.get(User, seller_user_id)
    if user is None or user.seller_profile is None:
        raise NotFoundException("Seller account not found")
    sp = user.seller_profile
    sp.verification_status = payload.status
    db.add(
        SellerVerification(
            seller_profile_id=sp.id,
            document_url=sp.verification_document_url,
            status=payload.status,
            notes=payload.notes,
            reviewed_by_user_id=admin.id,
            reviewed_at=utc_now(),
        )
    )
    create_notification(
        db,
        user_id=user.id,
        notification_type=NotificationType.VERIFICATION_UPDATE,
        title=f"Seller verification {payload.status.value}",
        body=payload.notes or f"Your business verification status is now {payload.status.value}.",
        reference_type="seller_verification",
        reference_id=sp.id,
    )
    db.add(
        ActivityLog(
            actor_user_id=admin.id,
            action=f"seller_verification_{payload.status.value}",
            entity_type="seller_profile",
            entity_id=sp.id,
        )
    )
    db.commit()
    db.refresh(user)
    return AdminUserItemResponse(
        id=user.id,
        email=user.email,
        phone=user.phone,
        role=user.role,
        status=user.status,
        email_verified=user.email_verified,
        display_name=sp.owner_name,
        business_name=sp.business_name,
        verification_status=sp.verification_status,
        created_at=user.created_at,
    )


def create_category(db: Session, payload: CategoryCreateRequest) -> CategoryResponse:
    slug = _slugify(payload.slug or payload.name)
    exists = db.scalar(
        select(ProductCategory).where(
            (ProductCategory.slug == slug) | (func.lower(ProductCategory.name) == payload.name.strip().lower())
        )
    )
    if exists:
        raise ConflictException("Category with this name or slug already exists")
    cat = ProductCategory(
        name=payload.name.strip(),
        slug=slug,
        description=payload.description,
        display_order=payload.display_order,
    )
    db.add(cat)
    db.commit()
    db.refresh(cat)
    return CategoryResponse.model_validate(cat)


def update_category(
    db: Session, category_id: str, payload: CategoryUpdateRequest
) -> CategoryResponse:
    cat = db.get(ProductCategory, category_id)
    if cat is None:
        raise NotFoundException("Category not found")
    if payload.name is not None:
        cat.name = payload.name.strip()
        cat.slug = _slugify(payload.name)
    if payload.description is not None:
        cat.description = payload.description
    if payload.is_active is not None:
        cat.is_active = payload.is_active
    if payload.display_order is not None:
        cat.display_order = payload.display_order
    db.commit()
    db.refresh(cat)
    return CategoryResponse.model_validate(cat)


def list_reports(db: Session) -> list[ProductReportResponse]:
    reports = db.scalars(select(ProductReport).order_by(ProductReport.created_at.desc())).all()
    results = []
    for r in reports:
        deal = db.get(Deal, r.deal_id) if r.deal_id else None
        results.append(
            ProductReportResponse(
                id=r.id,
                reporter_user_id=r.reporter_user_id,
                deal_id=r.deal_id,
                deal_title=deal.title if deal else None,
                reason=r.reason,
                details=r.details,
                status=r.status,
                admin_notes=r.admin_notes,
                created_at=r.created_at,
            )
        )
    return results


def update_report(
    db: Session, admin: User, report_id: str, payload: AdminReportUpdateRequest
) -> ProductReportResponse:
    report = db.get(ProductReport, report_id)
    if report is None:
        raise NotFoundException("Report not found")
    report.status = payload.status
    report.admin_notes = payload.admin_notes
    report.resolved_by_user_id = admin.id
    deal_title = None
    if report.deal_id:
        deal = db.get(Deal, report.deal_id)
        if deal:
            deal_title = deal.title
            if payload.remove_deal:
                deal.status = DealStatus.REMOVED_BY_ADMIN
                deal.deactivation_reason = payload.admin_notes or "Removed by administrator"
                create_notification(
                    db,
                    user_id=deal.seller_user_id,
                    notification_type=NotificationType.DEAL_DEACTIVATED,
                    title=f"Listing removed: {deal.title}",
                    body=deal.deactivation_reason,
                    reference_type="deal",
                    reference_id=deal.id,
                )
    db.commit()
    db.refresh(report)
    return ProductReportResponse(
        id=report.id,
        reporter_user_id=report.reporter_user_id,
        deal_id=report.deal_id,
        deal_title=deal_title,
        reason=report.reason,
        details=report.details,
        status=report.status,
        admin_notes=report.admin_notes,
        created_at=report.created_at,
    )


def remove_deal(db: Session, admin: User, deal_id: str, reason: str) -> None:
    deal = db.get(Deal, deal_id)
    if deal is None:
        raise NotFoundException("Deal not found")
    deal.status = DealStatus.REMOVED_BY_ADMIN
    deal.deactivation_reason = reason or "Removed by administrator"
    db.add(
        ActivityLog(
            actor_user_id=admin.id,
            action="deal_removed_by_admin",
            entity_type="deal",
            entity_id=deal.id,
            metadata_json=reason,
        )
    )
    enqueue_sync_event(
        db,
        event_type=EVENT_DEAL_DELETED,
        entity_type="deal",
        entity_id=deal.id,
        scope="marketplace",
        payload={
            "deal_id": deal.id,
            "status": deal.status.value,
        },
    )
    db.commit()


def list_configs(db: Session) -> list[AppConfigResponse]:
    configs = db.scalars(select(AppConfig).order_by(AppConfig.key.asc())).all()
    return [AppConfigResponse.model_validate(c) for c in configs]


def update_config(
    db: Session, admin: User, key: str, payload: AppConfigUpdateRequest
) -> AppConfigResponse:
    cfg = db.scalar(select(AppConfig).where(AppConfig.key == key))
    if cfg is None:
        cfg = AppConfig(
            key=key,
            value=payload.value,
            description=payload.description,
            updated_by_user_id=admin.id,
        )
        db.add(cfg)
    else:
        cfg.value = payload.value
        if payload.description is not None:
            cfg.description = payload.description
        cfg.updated_by_user_id = admin.id
    db.commit()
    db.refresh(cfg)
    return AppConfigResponse.model_validate(cfg)
