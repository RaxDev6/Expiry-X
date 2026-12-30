export type UserRole = "consumer" | "seller" | "admin";

export interface AuthUser {
  id: string;
  email: string;
  role: UserRole;
  display_name?: string;
}

export interface Category {
  id: string;
  name: string;
  slug: string;
}

export interface Deal {
  id: string;
  seller_user_id: string;
  seller_name: string;
  seller_address: string;
  seller_category: string;
  seller_verified: boolean;
  inventory_id: string;
  batch_id: string;
  batch_number: string;
  category_id?: string | null;
  category_name?: string | null;
  title: string;
  description?: string | null;
  image_url?: string | null;
  original_price: string;
  discount_percentage: string;
  discounted_price: string;
  available_quantity: string;
  expiry_date: string;
  days_until_expiry: number;
  valid_until: string;
  fulfillment_type: string;
  status: string;
  distance_km?: number | null;
  is_favorite: boolean;
  views_count: number;
  saves_count: number;
  recommended_discount_pct?: string | null;
  seller_latitude?: number | null;
  seller_longitude?: number | null;
  savings_amount?: string;
  risk_level?: string | null;
}

export interface NearbyShop {
  seller_user_id: string;
  business_name: string;
  business_category: string;
  business_address: string;
  verification_status: string;
  latitude?: number | null;
  longitude?: number | null;
  distance_km?: number | null;
  active_deals_count: number;
  max_discount_pct: string;
  min_deal_price?: string | null;
  categories: string[];
}

export interface ConsumerPreference {
  preferred_category_ids: string[];
  max_budget?: string | null;
  manual_location_name?: string | null;
  manual_latitude?: number | null;
  manual_longitude?: number | null;
  search_radius_km: number;
}

export interface PersonalizedDeals {
  recommended_for_you: Deal[];
  nearby_deals: Deal[];
  budget_friendly: Deal[];
  recently_viewed: Deal[];
  saved_offers: Deal[];
  effective_location_label?: string | null;
  effective_radius_km: number;
}

export interface BatchIntelligence {
  batch_id: string;
  product_name: string;
  category_name?: string | null;
  batch_number: string;
  expiry_date: string;
  days_until_expiry: number;
  effective_sellable_days: number;
  quantity: string;
  value_at_risk: string;
  risk_level: string;
  priority_score: number;
  is_safe_to_sell: boolean;
  safety_blocked_reason?: string | null;
  has_active_deal: boolean;
  recommended_action: string;
}

export interface DiscountRecommendation {
  batch_id: string;
  product_name: string;
  batch_number: string;
  expiry_date: string;
  days_until_expiry: number;
  risk_level: string;
  priority_score: number;
  quantity: string;
  original_price: string;
  minimum_price_floor: string;
  recommended_discount_min: string;
  recommended_discount_max: string;
  suggested_discount_pct: string;
  suggested_price: string;
  estimated_recovery_value: string;
  estimated_loss_if_unsold: string;
  has_active_deal: boolean;
  can_publish_deal: boolean;
  safety_blocked_reason?: string | null;
  rationale: string[];
}

export interface OfferPerformance {
  deal_id: string;
  title: string;
  batch_number: string;
  status: string;
  discount_percentage: string;
  recommended_discount_pct?: string | null;
  units_sold: string;
  available_quantity: string;
  sell_through_rate_pct: string;
  views_count: number;
  saves_count: number;
  orders_count: number;
  revenue_generated: string;
  conversion_rate_pct: string;
}

export interface WasteStats {
  expired_units: string;
  expired_value: string;
  damaged_units: string;
  damaged_value: string;
  removed_units: string;
  removed_value: string;
  total_waste_value: string;
  waste_rate_pct: string;
  recovered_via_deals_value: string;
}

export interface StockMovement {
  inventory_id: string;
  product_name: string;
  category_name?: string | null;
  current_quantity: string;
  units_sold_30d: string;
  units_added_30d: string;
  units_wasted_30d: string;
  avg_daily_sales: string;
  estimated_days_to_sell_out?: number | null;
  movement_status: string;
}

export interface SellerIntelligenceDashboard {
  total_batches_analyzed: number;
  near_expiry_value_at_risk: string;
  expired_value: string;
  potential_recovery_value: string;
  critical_count: number;
  urgent_count: number;
  expired_count: number;
  active_deals_count: number;
  avg_sell_through_rate_pct: string;
  near_expiry_report: BatchIntelligence[];
  expired_report: BatchIntelligence[];
  recommendations: DiscountRecommendation[];
  offer_performance: OfferPerformance[];
  waste_stats: WasteStats;
  stock_movement: StockMovement[];
}

export interface ConsumerAnalytics {
  total_tracked: number;
  consumed_before_expiry: number;
  products_saved_from_expiry?: number;
  expired_count: number;
  active_expiring_soon: number;
  estimated_wastage: string;
  money_saved_on_deals: string;
  discounted_orders_count: number;
  total_discount_spend: string;
  estimated_value_consumed: string;
  waste_reduction_rate_pct: string;
  pantry_health_score?: number;
  monthly_trends: { month: string; expiring_count: number; consumed_count: number; expired_count: number }[];
  category_distribution: { category: string; count: number; estimated_value: string }[];
  expiry_distribution?: { bucket: string; label: string; count: number; estimated_value: string }[];
  monthly_comparison?: {
    current_month: string;
    previous_month: string;
    consumed_current_month: number;
    consumed_previous_month: number;
    expired_current_month: number;
    expired_previous_month: number;
    savings_current_month: string;
    savings_previous_month: string;
  } | null;
}

export interface SellerAnalytics {
  inventory_valuation: string;
  monthly_sales_total: string;
  total_sales_revenue?: string;
  total_orders_count?: number;
  products_sold: string;
  expired_inventory_units: string;
  expired_stock_value: string;
  unsold_expired_batches_count?: number;
  estimated_wastage: string;
  approaching_expiry_batches: number;
  approaching_expiry_units: string;
  approaching_expiry_value: string;
  discount_units_sold: string;
  discount_revenue: string;
  discount_orders_count: number;
  estimated_losses_prevented: string;
  total_deal_views: number;
  total_deal_saves: number;
  discount_conversion_rate_pct: string;
  active_deals_count: number;
  total_discount_savings_offered: string;
  inventory_health_score?: number;
  monthly_sales: { month: string; sales_revenue: string; units_sold: string; wastage_value: string }[];
  category_inventory: { category: string; quantity: string; value: string }[];
  deal_performance?: {
    deal_id: string;
    title: string;
    status: string;
    views_count: number;
    saves_count: number;
    orders_count: number;
    revenue: string;
    conversion_rate_pct: string;
  }[];
  monthly_comparison?: {
    current_month: string;
    previous_month: string;
    sales_current_month: string;
    sales_previous_month: string;
    sales_change_pct: string;
    orders_current_month: number;
    orders_previous_month: number;
    wastage_current_month: string;
    wastage_previous_month: string;
  } | null;
}

export interface ActiveSession {
  id: string;
  created_at?: string | null;
  expires_at?: string | null;
}

export interface UserProfile {
  id: string;
  user_id: string;
  role: UserRole;
  profile_name: string;
  avatar_url?: string | null;
  phone?: string | null;
  registration_complete: boolean;
  is_default: boolean;
  business_name?: string | null;
  owner_name?: string | null;
  business_category?: string | null;
  business_address?: string | null;
}

export interface AuthStateResponse {
  auth_state: string;
  active_profile_id?: string | null;
  active_role: UserRole;
  profiles: UserProfile[];
  user: AuthUser;
}

export type ExpiryStatus = "fresh" | "expiring_soon" | "expiring_today" | "expired";

export interface ConsumerProduct {
  id: string;
  name: string;
  brand?: string | null;
  category_id?: string | null;
  category?: Category | null;
  purchase_date?: string | null;
  expiry_date: string;
  quantity: string;
  unit: string;
  storage_location?: string | null;
  estimated_value?: string | null;
  image_url?: string | null;
  barcode?: string | null;
  notes?: string | null;
  outcome: string;
  days_until_expiry: number;
  expiry_status: ExpiryStatus;
}

export interface UpcomingReminderItem {
  product_id: string;
  product_name: string;
  expiry_date: string;
  days_until_expiry: number;
  expiry_status: ExpiryStatus;
  category_name?: string | null;
}

export interface ConsumerDashboard {
  greeting_name: string;
  total_tracked: number;
  expiring_soon: number;
  expiring_today: number;
  expired: number;
  consumed_count: number;
  recently_added: ConsumerProduct[];
  upcoming_reminders: UpcomingReminderItem[];
}

export interface SellerInventoryItem {
  id: string;
  name: string;
  brand?: string | null;
  category_id?: string | null;
  category?: Category | null;
  sku?: string | null;
  barcode?: string | null;
  unit: string;
  image_url?: string | null;
  low_stock_threshold: string;
  total_quantity: string;
  batch_count: number;
  earliest_expiry_date?: string | null;
}

export interface InventoryActivityItem {
  id: string;
  inventory_id: string;
  inventory_name?: string | null;
  batch_number?: string | null;
  event_type: string;
  quantity_delta: string;
  revenue_impact: string;
  note?: string | null;
  created_at: string;
}

export interface SellerDashboard {
  business_name: string;
  verification_status: string;
  total_products: number;
  total_inventory_quantity: string;
  expiring_batches: number;
  expired_stock_batches: number;
  low_stock_products: number;
  active_listings: number;
  near_expiry_deals: number;
  estimated_inventory_value: string;
  unread_notifications: number;
  recently_added: SellerInventoryItem[];
  recent_activity: InventoryActivityItem[];
}

export interface NotificationItem {
  id: string;
  type: string;
  title: string;
  body: string;
  reference_type?: string | null;
  reference_id?: string | null;
  is_read: boolean;
  created_at: string;
}

export interface NotificationPreference {
  push_enabled: boolean;
  reminder_days: number[];
  daily_digest_enabled: boolean;
  deal_updates_enabled: boolean;
  nearby_deals_enabled?: boolean;
  saved_offer_alerts_enabled?: boolean;
  inventory_warnings_enabled?: boolean;
  deal_radius_km?: number;
}

export interface AdminPlatformStats {
  total_users: number;
  total_consumers: number;
  total_sellers: number;
  pending_seller_verifications: number;
  suspended_accounts: number;
  total_consumer_products: number;
  total_seller_inventory_items: number;
  active_deals: number;
  open_reports: number;
  total_orders: number;
}

export interface AdminUserItem {
  id: string;
  email: string;
  role: UserRole;
  status: string;
  display_name: string;
  business_name?: string | null;
  verification_status?: string | null;
  created_at: string;
}

export interface ProductReportItem {
  id: string;
  deal_title?: string | null;
  reason: string;
  details?: string | null;
  status: string;
  created_at: string;
}

export interface PaginatedResponse<T> {
  items: T[];
  total: number;
  page: number;
  page_size: number;
  total_pages: number;
}

export type RealtimeConnectionState =
  | "disconnected"
  | "connecting"
  | "connected"
  | "reconnecting";

export interface RealtimeSyncEvent {
  version: number;
  event_id: string;
  event_type: string;
  entity_type: string;
  entity_id?: string | null;
  scope: string;
  sequence: number;
  timestamp: string;
  payload: Record<string, unknown>;
}
