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
  expired_count: number;
  active_expiring_soon: number;
  estimated_wastage: string;
  money_saved_on_deals: string;
  discounted_orders_count: number;
  total_discount_spend: string;
  estimated_value_consumed: string;
  waste_reduction_rate_pct: string;
  monthly_trends: { month: string; expiring_count: number; consumed_count: number; expired_count: number }[];
  category_distribution: { category: string; count: number; estimated_value: string }[];
}

export interface SellerAnalytics {
  inventory_valuation: string;
  monthly_sales_total: string;
  products_sold: string;
  expired_inventory_units: string;
  expired_stock_value: string;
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
  monthly_sales: { month: string; sales_revenue: string; units_sold: string; wastage_value: string }[];
  category_inventory: { category: string; quantity: string; value: string }[];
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
