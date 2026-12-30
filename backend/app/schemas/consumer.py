from datetime import date, datetime
from decimal import Decimal

from pydantic import BaseModel, Field

from app.models.enums import ConsumerProductOutcome, ExpiryStatus
from app.schemas.common import CategoryResponse, ORMModel


class ConsumerProductCreateRequest(BaseModel):
    name: str = Field(min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=120)
    category_id: str | None = None
    category_name: str | None = None
    purchase_date: date | None = None
    expiry_date: date
    quantity: Decimal = Field(default=Decimal("1"), gt=0)
    unit: str = Field(default="unit", min_length=1, max_length=32)
    storage_location: str | None = Field(default=None, max_length=100)
    estimated_value: Decimal | None = Field(default=None, ge=0)
    image_url: str | None = Field(default=None, max_length=512)
    barcode: str | None = Field(default=None, max_length=64)
    notes: str | None = Field(default=None, max_length=1000)
    allow_duplicate: bool = False


class ConsumerProductUpdateRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=120)
    category_id: str | None = None
    category_name: str | None = None
    purchase_date: date | None = None
    expiry_date: date | None = None
    quantity: Decimal | None = Field(default=None, gt=0)
    unit: str | None = Field(default=None, min_length=1, max_length=32)
    storage_location: str | None = Field(default=None, max_length=100)
    estimated_value: Decimal | None = Field(default=None, ge=0)
    image_url: str | None = Field(default=None, max_length=512)
    barcode: str | None = Field(default=None, max_length=64)
    notes: str | None = Field(default=None, max_length=1000)
    allow_duplicate: bool = False
    outcome: ConsumerProductOutcome | None = None


class ConsumerProductResponse(ORMModel):
    id: str
    name: str
    brand: str | None = None
    category_id: str | None = None
    category: CategoryResponse | None = None
    purchase_date: date | None = None
    expiry_date: date
    quantity: Decimal
    unit: str
    storage_location: str | None = None
    estimated_value: Decimal | None = None
    image_url: str | None = None
    barcode: str | None = None
    notes: str | None = None
    outcome: ConsumerProductOutcome
    outcome_at: datetime | None = None
    days_until_expiry: int
    expiry_status: ExpiryStatus
    created_at: datetime
    updated_at: datetime


class UpcomingReminderItem(BaseModel):
    product_id: str
    product_name: str
    expiry_date: date
    days_until_expiry: int
    expiry_status: ExpiryStatus
    category_name: str | None = None


class ConsumerDashboardResponse(BaseModel):
    greeting_name: str
    total_tracked: int
    expiring_soon: int
    expiring_today: int
    expired: int
    consumed_count: int
    recently_added: list[ConsumerProductResponse]
    upcoming_reminders: list[UpcomingReminderItem]


class MonthlyTrendPoint(BaseModel):
    month: str
    expiring_count: int
    consumed_count: int
    expired_count: int


class CategoryCountPoint(BaseModel):
    category: str
    count: int
    estimated_value: Decimal = Decimal("0")


class ConsumerProfileSelfResponse(BaseModel):
    """Authenticated consumer profile with non-sensitive preferences."""

    user_id: str
    email: str
    full_name: str
    phone: str | None = None
    avatar_url: str | None = None
    default_currency: str = "USD"
    timezone: str = "UTC"
    preferred_category_ids: list[str] = Field(default_factory=list)
    search_radius_km: float = 10.0
    max_budget: Decimal | None = None
    manual_location_name: str | None = None


class ConsumerProfileSelfUpdateRequest(BaseModel):
    """Self-service consumer profile update. User ID and role are never accepted."""

    full_name: str | None = Field(default=None, min_length=1, max_length=120)
    phone: str | None = Field(default=None, max_length=32)
    avatar_url: str | None = Field(default=None, max_length=512)
    default_currency: str | None = Field(default=None, min_length=3, max_length=8)
    timezone: str | None = Field(default=None, min_length=1, max_length=64)
    preferred_category_ids: list[str] | None = None
    search_radius_km: float | None = Field(default=None, gt=0, le=200)
    max_budget: Decimal | None = Field(default=None, ge=0)
    manual_location_name: str | None = Field(default=None, max_length=120)


class ExpiryDistributionBucket(BaseModel):
    bucket: str
    label: str
    count: int
    estimated_value: Decimal = Decimal("0.00")


class ConsumerMonthlyComparison(BaseModel):
    current_month: str
    previous_month: str
    consumed_current_month: int = 0
    consumed_previous_month: int = 0
    expired_current_month: int = 0
    expired_previous_month: int = 0
    savings_current_month: Decimal = Decimal("0.00")
    savings_previous_month: Decimal = Decimal("0.00")


class ConsumerAnalyticsResponse(BaseModel):
    total_tracked: int
    consumed_before_expiry: int
    products_saved_from_expiry: int = 0
    expired_count: int
    active_expiring_soon: int = 0
    estimated_wastage: Decimal
    money_saved_on_deals: Decimal = Decimal("0.00")
    discounted_orders_count: int = 0
    total_discount_spend: Decimal = Decimal("0.00")
    estimated_value_consumed: Decimal = Decimal("0.00")
    waste_reduction_rate_pct: Decimal = Decimal("0.00")
    pantry_health_score: int = 100
    date_from: date | None = None
    date_to: date | None = None
    monthly_trends: list[MonthlyTrendPoint]
    category_distribution: list[CategoryCountPoint]
    expiry_distribution: list[ExpiryDistributionBucket] = Field(default_factory=list)
    monthly_comparison: ConsumerMonthlyComparison | None = None


class BarcodeLookupResponse(BaseModel):
    found: bool
    barcode: str
    name: str | None = None
    brand: str | None = None
    category_id: str | None = None
    category_name: str | None = None
    default_unit: str | None = None
    image_url: str | None = None
    source: str = "internal_catalog"


class ConsumerDuplicateCheckResponse(BaseModel):
    duplicate_found: bool
    existing_product_id: str | None = None
    existing_product_name: str | None = None
    existing_expiry_date: date | None = None
    existing_quantity: Decimal | None = None
    barcode: str | None = None
    match_reason: str | None = None
