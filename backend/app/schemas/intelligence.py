from datetime import date, datetime
from decimal import Decimal

from pydantic import BaseModel, Field

from app.models.enums import DealStatus, ExpiryRiskLevel, StockStatus, VerificationStatus
from app.schemas.common import ORMModel
from app.schemas.seller import DealResponse


class ShelfLifePolicyResponse(ORMModel):
    id: str
    category_id: str | None = None
    category_name: str | None = None
    policy_name: str
    base_shelf_life_days: int
    monitor_days: int
    warning_days: int
    urgent_days: int
    critical_days: int
    safety_buffer_days: int
    allow_near_expiry_sale: bool
    min_discount_pct: Decimal
    max_discount_pct: Decimal


class ShelfLifePolicyUpdateRequest(BaseModel):
    policy_name: str | None = Field(default=None, min_length=2, max_length=100)
    base_shelf_life_days: int | None = Field(default=None, ge=1, le=3650)
    monitor_days: int | None = Field(default=None, ge=1, le=365)
    warning_days: int | None = Field(default=None, ge=1, le=180)
    urgent_days: int | None = Field(default=None, ge=1, le=90)
    critical_days: int | None = Field(default=None, ge=0, le=30)
    safety_buffer_days: int | None = Field(default=None, ge=0, le=30)
    allow_near_expiry_sale: bool | None = None
    min_discount_pct: Decimal | None = Field(default=None, ge=0, le=90)
    max_discount_pct: Decimal | None = Field(default=None, gt=0, le=95)


class BatchIntelligenceItem(BaseModel):
    batch_id: str
    inventory_id: str
    product_name: str
    brand: str | None = None
    category_id: str | None = None
    category_name: str | None = None
    batch_number: str
    expiry_date: date
    days_until_expiry: int
    effective_sellable_days: int
    quantity: Decimal
    initial_quantity: Decimal
    sold_quantity: Decimal
    purchase_price: Decimal
    selling_price: Decimal
    minimum_selling_price: Decimal | None = None
    stock_status: StockStatus
    risk_level: ExpiryRiskLevel
    priority_score: int
    value_at_risk: Decimal
    retail_value_at_risk: Decimal
    is_safe_to_sell: bool
    safety_blocked_reason: str | None = None
    has_active_deal: bool = False
    active_deal_id: str | None = None
    recommended_action: str
    policy_name: str


class DiscountRecommendation(BaseModel):
    batch_id: str
    inventory_id: str
    product_name: str
    category_name: str | None = None
    batch_number: str
    expiry_date: date
    days_until_expiry: int
    risk_level: ExpiryRiskLevel
    priority_score: int
    quantity: Decimal
    original_price: Decimal
    purchase_price: Decimal
    minimum_price_floor: Decimal
    recommended_discount_min: Decimal
    recommended_discount_max: Decimal
    suggested_discount_pct: Decimal
    suggested_price: Decimal
    estimated_recovery_value: Decimal
    estimated_loss_if_unsold: Decimal
    has_active_deal: bool = False
    can_publish_deal: bool
    safety_blocked_reason: str | None = None
    rationale: list[str]


class OfferPerformanceItem(BaseModel):
    deal_id: str
    title: str
    batch_number: str
    category_name: str | None = None
    status: DealStatus
    original_price: Decimal
    discounted_price: Decimal
    discount_percentage: Decimal
    recommended_discount_pct: Decimal | None = None
    initial_quantity: Decimal
    available_quantity: Decimal
    units_sold: Decimal
    sell_through_rate_pct: Decimal
    views_count: int
    saves_count: int
    orders_count: int
    revenue_generated: Decimal
    conversion_rate_pct: Decimal
    expiry_date: date
    days_until_expiry: int


class CategoryWastePoint(BaseModel):
    category: str
    expired_units: Decimal
    damaged_units: Decimal
    removed_units: Decimal
    total_waste_value: Decimal


class WasteStatisticsResponse(BaseModel):
    expired_units: Decimal
    expired_value: Decimal
    damaged_units: Decimal
    damaged_value: Decimal
    removed_units: Decimal
    removed_value: Decimal
    total_waste_units: Decimal
    total_waste_value: Decimal
    waste_rate_pct: Decimal
    recovered_via_deals_value: Decimal
    by_category: list[CategoryWastePoint]


class StockMovementItem(BaseModel):
    inventory_id: str
    product_name: str
    category_name: str | None = None
    current_quantity: Decimal
    units_sold_30d: Decimal
    units_added_30d: Decimal
    units_wasted_30d: Decimal
    avg_daily_sales: Decimal
    estimated_days_to_sell_out: float | None = None
    earliest_expiry_date: date | None = None
    days_to_earliest_expiry: int | None = None
    movement_status: str  # fast_moving, steady, slow_moving, at_risk, dormant


class SellerIntelligenceDashboardResponse(BaseModel):
    generated_at: datetime
    total_batches_analyzed: int
    safe_count: int
    monitor_count: int
    warning_count: int
    urgent_count: int
    critical_count: int
    expired_count: int
    near_expiry_value_at_risk: Decimal
    expired_value: Decimal
    potential_recovery_value: Decimal
    active_deals_count: int
    avg_sell_through_rate_pct: Decimal
    near_expiry_report: list[BatchIntelligenceItem]
    expired_report: list[BatchIntelligenceItem]
    recommendations: list[DiscountRecommendation]
    offer_performance: list[OfferPerformanceItem]
    waste_stats: WasteStatisticsResponse
    stock_movement: list[StockMovementItem]


class NearbyShopResponse(BaseModel):
    seller_user_id: str
    business_name: str
    business_category: str
    business_address: str
    logo_url: str | None = None
    verification_status: VerificationStatus
    latitude: float | None = None
    longitude: float | None = None
    distance_km: float | None = None
    active_deals_count: int
    max_discount_pct: Decimal
    min_deal_price: Decimal | None = None
    earliest_deal_expiry: date | None = None
    categories: list[str] = []


class ConsumerPreferenceResponse(BaseModel):
    preferred_category_ids: list[str] = []
    max_budget: Decimal | None = None
    manual_location_name: str | None = None
    manual_latitude: float | None = None
    manual_longitude: float | None = None
    search_radius_km: float = 10.0


class ConsumerPreferenceUpdateRequest(BaseModel):
    preferred_category_ids: list[str] | None = None
    max_budget: Decimal | None = Field(default=None, ge=0)
    manual_location_name: str | None = Field(default=None, max_length=120)
    manual_latitude: float | None = Field(default=None, ge=-90, le=90)
    manual_longitude: float | None = Field(default=None, ge=-180, le=180)
    search_radius_km: float | None = Field(default=None, gt=0, le=200)


class PersonalizedDealsResponse(BaseModel):
    recommended_for_you: list[DealResponse]
    nearby_deals: list[DealResponse]
    budget_friendly: list[DealResponse]
    recently_viewed: list[DealResponse]
    saved_offers: list[DealResponse]
    effective_location_label: str | None = None
    effective_radius_km: float = 10.0
