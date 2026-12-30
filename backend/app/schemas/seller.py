from datetime import date, datetime
from decimal import Decimal

from pydantic import BaseModel, Field

from app.models.enums import (
    BatchEventType,
    DealStatus,
    ExpiryStatus,
    FulfillmentType,
    OrderStatus,
    StockStatus,
    VerificationStatus,
)
from app.schemas.common import CategoryResponse, ORMModel


class InventoryBatchCreateRequest(BaseModel):
    inventory_id: str
    batch_number: str = Field(min_length=1, max_length=80)
    manufacturing_date: date | None = None
    expiry_date: date
    quantity: Decimal = Field(gt=0)
    purchase_price: Decimal = Field(ge=0)
    selling_price: Decimal = Field(gt=0)
    minimum_selling_price: Decimal | None = Field(default=None, ge=0)


class InventoryBatchUpdateRequest(BaseModel):
    batch_number: str | None = Field(default=None, min_length=1, max_length=80)
    manufacturing_date: date | None = None
    expiry_date: date | None = None
    purchase_price: Decimal | None = Field(default=None, ge=0)
    selling_price: Decimal | None = Field(default=None, gt=0)
    minimum_selling_price: Decimal | None = Field(default=None, ge=0)
    quantity: Decimal | None = Field(default=None, ge=0)
    note: str | None = Field(default=None, max_length=255)


class BatchActionRequest(BaseModel):
    action: str = Field(pattern="^(sold|damaged|removed_expired|restock)$")
    quantity: Decimal = Field(gt=0)
    note: str | None = Field(default=None, max_length=255)


class InventoryBatchResponse(ORMModel):
    id: str
    inventory_id: str
    inventory_name: str | None = None
    batch_number: str
    manufacturing_date: date | None = None
    expiry_date: date
    initial_quantity: Decimal
    quantity: Decimal
    sold_quantity: Decimal
    damaged_quantity: Decimal
    removed_quantity: Decimal
    purchase_price: Decimal
    selling_price: Decimal
    minimum_selling_price: Decimal | None = None
    stock_status: StockStatus
    days_until_expiry: int
    expiry_status: ExpiryStatus
    created_at: datetime
    updated_at: datetime


class InventoryCreateRequest(BaseModel):
    name: str = Field(min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=120)
    category_id: str | None = None
    category_name: str | None = None
    sku: str | None = Field(default=None, max_length=64)
    barcode: str | None = Field(default=None, max_length=64)
    unit: str = Field(default="unit", min_length=1, max_length=32)
    description: str | None = Field(default=None, max_length=1000)
    image_url: str | None = Field(default=None, max_length=512)
    low_stock_threshold: Decimal = Field(default=Decimal("5"), ge=0)
    # Optional initial batch created atomically
    initial_batch_number: str | None = Field(default=None, max_length=80)
    initial_expiry_date: date | None = None
    initial_manufacturing_date: date | None = None
    initial_quantity: Decimal | None = Field(default=None, gt=0)
    initial_purchase_price: Decimal | None = Field(default=None, ge=0)
    initial_selling_price: Decimal | None = Field(default=None, gt=0)
    allow_duplicate_barcode: bool = False


class InventoryUpdateRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=120)
    category_id: str | None = None
    category_name: str | None = None
    sku: str | None = Field(default=None, max_length=64)
    barcode: str | None = Field(default=None, max_length=64)
    unit: str | None = Field(default=None, min_length=1, max_length=32)
    description: str | None = Field(default=None, max_length=1000)
    image_url: str | None = Field(default=None, max_length=512)
    low_stock_threshold: Decimal | None = Field(default=None, ge=0)


class InventoryResponse(ORMModel):
    id: str
    name: str
    brand: str | None = None
    category_id: str | None = None
    category: CategoryResponse | None = None
    sku: str | None = None
    barcode: str | None = None
    unit: str
    description: str | None = None
    image_url: str | None = None
    low_stock_threshold: Decimal
    total_quantity: Decimal
    batch_count: int
    earliest_expiry_date: date | None = None
    batches: list[InventoryBatchResponse] = []
    created_at: datetime
    updated_at: datetime


class InventoryActivityResponse(ORMModel):
    id: str
    inventory_id: str
    inventory_name: str | None = None
    batch_id: str | None = None
    batch_number: str | None = None
    event_type: BatchEventType
    quantity_delta: Decimal
    revenue_impact: Decimal
    note: str | None = None
    created_at: datetime


class SellerDashboardResponse(BaseModel):
    business_name: str
    verification_status: VerificationStatus
    total_products: int
    total_inventory_quantity: Decimal
    expiring_batches: int
    expired_stock_batches: int
    low_stock_products: int = 0
    active_listings: int
    near_expiry_deals: int
    estimated_inventory_value: Decimal
    unread_notifications: int = 0
    recently_added: list[InventoryResponse] = []
    recent_activity: list[InventoryActivityResponse]


class BulkInventoryRowError(BaseModel):
    row: int
    name: str | None = None
    reason: str


class BulkInventoryRequest(BaseModel):
    items: list[InventoryCreateRequest] = Field(min_length=1, max_length=250)


class BulkInventoryResponse(BaseModel):
    created_count: int
    skipped_count: int
    errors: list[BulkInventoryRowError] = []
    created_items: list[InventoryResponse] = []


class DealCleanupResponse(BaseModel):
    removed_count: int
    message: str


class SellerExpiryBucketsResponse(BaseModel):
    expired: list[InventoryBatchResponse]
    expiring_today: list[InventoryBatchResponse]
    within_3_days: list[InventoryBatchResponse]
    within_7_days: list[InventoryBatchResponse]
    within_30_days: list[InventoryBatchResponse]


class SellerMonthlySalePoint(BaseModel):
    month: str
    sales_revenue: Decimal
    units_sold: Decimal
    wastage_value: Decimal


class SellerCategoryValuePoint(BaseModel):
    category: str
    quantity: Decimal
    value: Decimal


class SellerDealPerformanceItem(BaseModel):
    deal_id: str
    title: str
    status: str
    views_count: int = 0
    saves_count: int = 0
    orders_count: int = 0
    revenue: Decimal = Decimal("0.00")
    conversion_rate_pct: Decimal = Decimal("0.00")


class SellerMonthlyComparison(BaseModel):
    current_month: str
    previous_month: str
    sales_current_month: Decimal = Decimal("0.00")
    sales_previous_month: Decimal = Decimal("0.00")
    sales_change_pct: Decimal = Decimal("0.00")
    orders_current_month: int = 0
    orders_previous_month: int = 0
    wastage_current_month: Decimal = Decimal("0.00")
    wastage_previous_month: Decimal = Decimal("0.00")


class SellerAnalyticsResponse(BaseModel):
    inventory_valuation: Decimal
    monthly_sales_total: Decimal
    total_sales_revenue: Decimal = Decimal("0.00")
    total_orders_count: int = 0
    products_sold: Decimal
    expired_inventory_units: Decimal
    expired_stock_value: Decimal = Decimal("0.00")
    unsold_expired_batches_count: int = 0
    estimated_wastage: Decimal
    approaching_expiry_batches: int = 0
    approaching_expiry_units: Decimal = Decimal("0")
    approaching_expiry_value: Decimal = Decimal("0.00")
    discount_units_sold: Decimal = Decimal("0")
    discount_revenue: Decimal = Decimal("0.00")
    discount_orders_count: int = 0
    estimated_losses_prevented: Decimal = Decimal("0.00")
    total_deal_views: int = 0
    total_deal_saves: int = 0
    discount_conversion_rate_pct: Decimal = Decimal("0.00")
    active_deals_count: int
    total_discount_savings_offered: Decimal
    inventory_health_score: int = 100
    date_from: date | None = None
    date_to: date | None = None
    monthly_sales: list[SellerMonthlySalePoint]
    category_inventory: list[SellerCategoryValuePoint]
    deal_performance: list[SellerDealPerformanceItem] = Field(default_factory=list)
    monthly_comparison: SellerMonthlyComparison | None = None


class DealCreateRequest(BaseModel):
    batch_id: str
    title: str | None = Field(default=None, max_length=160)
    description: str | None = Field(default=None, max_length=1000)
    discount_percentage: Decimal = Field(gt=0, lt=100)
    available_quantity: Decimal = Field(gt=0)
    valid_from: datetime | None = None
    valid_until: datetime
    fulfillment_type: FulfillmentType = FulfillmentType.PICKUP


class DealUpdateRequest(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=160)
    description: str | None = Field(default=None, max_length=1000)
    discount_percentage: Decimal | None = Field(default=None, gt=0, lt=100)
    available_quantity: Decimal | None = Field(default=None, ge=0)
    valid_until: datetime | None = None
    fulfillment_type: FulfillmentType | None = None
    status: DealStatus | None = None


class SellerSummaryResponse(BaseModel):
    user_id: str
    business_name: str
    business_category: str
    business_address: str
    logo_url: str | None = None
    verification_status: VerificationStatus
    latitude: float | None = None
    longitude: float | None = None
    phone: str | None = None
    active_deals_count: int = 0
    distance_km: float | None = None


class SellerProfileSelfResponse(BaseModel):
    """Authenticated seller profile. Verification status is read-only."""

    user_id: str
    email: str
    business_name: str
    owner_name: str
    business_category: str
    business_address: str
    description: str | None = None
    phone: str | None = None
    logo_url: str | None = None
    latitude: float | None = None
    longitude: float | None = None
    verification_status: VerificationStatus
    default_currency: str = "USD"
    timezone: str = "UTC"


class SellerProfileSelfUpdateRequest(BaseModel):
    """Self-service seller profile update. Never accepts seller_user_id or verification_status."""

    business_name: str | None = Field(default=None, min_length=2, max_length=150)
    owner_name: str | None = Field(default=None, min_length=2, max_length=120)
    business_category: str | None = Field(default=None, min_length=2, max_length=80)
    business_address: str | None = Field(default=None, min_length=5, max_length=500)
    description: str | None = Field(default=None, max_length=1000)
    phone: str | None = Field(default=None, max_length=32)
    logo_url: str | None = Field(default=None, max_length=512)
    latitude: float | None = Field(default=None, ge=-90, le=90)
    longitude: float | None = Field(default=None, ge=-180, le=180)
    default_currency: str | None = Field(default=None, min_length=3, max_length=8)
    timezone: str | None = Field(default=None, min_length=1, max_length=64)


class DealResponse(ORMModel):
    id: str
    seller_user_id: str
    seller_name: str
    seller_address: str
    seller_category: str
    seller_verified: bool
    inventory_id: str
    batch_id: str
    batch_number: str
    category_id: str | None = None
    category_name: str | None = None
    title: str
    description: str | None = None
    image_url: str | None = None
    original_price: Decimal
    discount_percentage: Decimal
    discounted_price: Decimal
    available_quantity: Decimal
    expiry_date: date
    days_until_expiry: int
    valid_from: datetime
    valid_until: datetime
    fulfillment_type: FulfillmentType
    status: DealStatus
    deactivation_reason: str | None = None
    distance_km: float | None = None
    is_favorite: bool = False
    views_count: int = 0
    saves_count: int = 0
    recommended_discount_pct: Decimal | None = None
    seller_latitude: float | None = None
    seller_longitude: float | None = None
    savings_amount: Decimal = Decimal("0.00")
    risk_level: str | None = None
    created_at: datetime


class OrderCreateRequest(BaseModel):
    deal_id: str
    quantity: Decimal = Field(gt=0)
    fulfillment_type: FulfillmentType = FulfillmentType.PICKUP
    notes: str | None = Field(default=None, max_length=500)


class OrderStatusUpdateRequest(BaseModel):
    status: OrderStatus


class OrderResponse(ORMModel):
    id: str
    consumer_user_id: str
    consumer_name: str | None = None
    seller_user_id: str
    seller_name: str | None = None
    deal_id: str | None = None
    batch_id: str | None = None
    item_name: str
    quantity: Decimal
    unit_price: Decimal
    total_price: Decimal
    fulfillment_type: FulfillmentType
    notes: str | None = None
    status: OrderStatus
    created_at: datetime
    updated_at: datetime


class ReportCreateRequest(BaseModel):
    deal_id: str
    reason: str = Field(min_length=3, max_length=120)
    details: str | None = Field(default=None, max_length=1000)


class SellerBarcodeLookupResponse(BaseModel):
    found: bool
    barcode: str
    source: str = "none"  # seller_inventory | internal_catalog | none
    existing_inventory_id: str | None = None
    existing_inventory_name: str | None = None
    existing_batch_count: int = 0
    existing_batches: list[str] = []
    name: str | None = None
    brand: str | None = None
    category_id: str | None = None
    category_name: str | None = None
    default_unit: str | None = None
    image_url: str | None = None
