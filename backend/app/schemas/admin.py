from datetime import datetime

from pydantic import BaseModel, Field

from app.models.enums import AccountStatus, NotificationType, ReportStatus, UserRole, VerificationStatus
from app.schemas.common import ORMModel


class NotificationResponse(ORMModel):
    id: str
    type: NotificationType
    title: str
    body: str
    reference_type: str | None = None
    reference_id: str | None = None
    is_read: bool
    read_at: datetime | None = None
    created_at: datetime


class NotificationPreferenceResponse(ORMModel):
    push_enabled: bool
    reminder_days: list[int]
    daily_digest_enabled: bool
    deal_updates_enabled: bool
    nearby_deals_enabled: bool = True
    saved_offer_alerts_enabled: bool = True
    inventory_warnings_enabled: bool = True
    deal_radius_km: float = 10.0


class NotificationPreferenceUpdateRequest(BaseModel):
    push_enabled: bool | None = None
    reminder_days: list[int] | None = None
    daily_digest_enabled: bool | None = None
    deal_updates_enabled: bool | None = None
    nearby_deals_enabled: bool | None = None
    saved_offer_alerts_enabled: bool | None = None
    inventory_warnings_enabled: bool | None = None
    deal_radius_km: float | None = Field(default=None, gt=0, le=200)


class AdminPlatformStatsResponse(BaseModel):
    total_users: int
    total_consumers: int
    total_sellers: int
    pending_seller_verifications: int
    suspended_accounts: int
    total_consumer_products: int
    total_seller_inventory_items: int
    active_deals: int
    open_reports: int
    total_orders: int


class AdminUserItemResponse(BaseModel):
    id: str
    email: str
    phone: str | None = None
    role: UserRole
    status: AccountStatus
    email_verified: bool
    display_name: str
    business_name: str | None = None
    verification_status: VerificationStatus | None = None
    created_at: datetime


class AdminAccountStatusUpdateRequest(BaseModel):
    status: AccountStatus
    reason: str | None = Field(default=None, max_length=255)


class AdminSellerVerificationRequest(BaseModel):
    status: VerificationStatus
    notes: str | None = Field(default=None, max_length=500)


class ProductReportResponse(ORMModel):
    id: str
    reporter_user_id: str
    deal_id: str | None = None
    deal_title: str | None = None
    reason: str
    details: str | None = None
    status: ReportStatus
    admin_notes: str | None = None
    created_at: datetime


class AdminReportUpdateRequest(BaseModel):
    status: ReportStatus
    admin_notes: str | None = Field(default=None, max_length=500)
    remove_deal: bool = False


class AppConfigResponse(ORMModel):
    id: str
    key: str
    value: str
    description: str | None = None
    updated_at: datetime


class AppConfigUpdateRequest(BaseModel):
    value: str = Field(min_length=1, max_length=2000)
    description: str | None = Field(default=None, max_length=255)
