package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class BatchIntelligenceDto(
    @SerializedName("batch_id") val batchId: String,
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("product_name") val productName: String,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("effective_sellable_days") val effectiveSellableDays: Int,
    val quantity: String,
    @SerializedName("initial_quantity") val initialQuantity: String,
    @SerializedName("sold_quantity") val soldQuantity: String,
    @SerializedName("purchase_price") val purchasePrice: String,
    @SerializedName("selling_price") val sellingPrice: String,
    @SerializedName("minimum_selling_price") val minimumSellingPrice: String? = null,
    @SerializedName("stock_status") val stockStatus: String,
    @SerializedName("risk_level") val riskLevel: String,
    @SerializedName("priority_score") val priorityScore: Int,
    @SerializedName("value_at_risk") val valueAtRisk: String,
    @SerializedName("retail_value_at_risk") val retailValueAtRisk: String,
    @SerializedName("is_safe_to_sell") val isSafeToSell: Boolean,
    @SerializedName("safety_blocked_reason") val safetyBlockedReason: String? = null,
    @SerializedName("has_active_deal") val hasActiveDeal: Boolean = false,
    @SerializedName("active_deal_id") val activeDealId: String? = null,
    @SerializedName("recommended_action") val recommendedAction: String,
    @SerializedName("policy_name") val policyName: String
)

data class DiscountRecommendationDto(
    @SerializedName("batch_id") val batchId: String,
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("product_name") val productName: String,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("risk_level") val riskLevel: String,
    @SerializedName("priority_score") val priorityScore: Int,
    val quantity: String,
    @SerializedName("original_price") val originalPrice: String,
    @SerializedName("purchase_price") val purchasePrice: String,
    @SerializedName("minimum_price_floor") val minimumPriceFloor: String,
    @SerializedName("recommended_discount_min") val recommendedDiscountMin: String,
    @SerializedName("recommended_discount_max") val recommendedDiscountMax: String,
    @SerializedName("suggested_discount_pct") val suggestedDiscountPct: String,
    @SerializedName("suggested_price") val suggestedPrice: String,
    @SerializedName("estimated_recovery_value") val estimatedRecoveryValue: String,
    @SerializedName("estimated_loss_if_unsold") val estimatedLossIfUnsold: String,
    @SerializedName("has_active_deal") val hasActiveDeal: Boolean = false,
    @SerializedName("can_publish_deal") val canPublishDeal: Boolean,
    @SerializedName("safety_blocked_reason") val safetyBlockedReason: String? = null,
    val rationale: List<String> = emptyList()
)

data class OfferPerformanceDto(
    @SerializedName("deal_id") val dealId: String,
    val title: String,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("category_name") val categoryName: String? = null,
    val status: String,
    @SerializedName("original_price") val originalPrice: String,
    @SerializedName("discounted_price") val discountedPrice: String,
    @SerializedName("discount_percentage") val discountPercentage: String,
    @SerializedName("recommended_discount_pct") val recommendedDiscountPct: String? = null,
    @SerializedName("initial_quantity") val initialQuantity: String,
    @SerializedName("available_quantity") val availableQuantity: String,
    @SerializedName("units_sold") val unitsSold: String,
    @SerializedName("sell_through_rate_pct") val sellThroughRatePct: String,
    @SerializedName("views_count") val viewsCount: Int,
    @SerializedName("saves_count") val savesCount: Int,
    @SerializedName("orders_count") val ordersCount: Int,
    @SerializedName("revenue_generated") val revenueGenerated: String,
    @SerializedName("conversion_rate_pct") val conversionRatePct: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int
)

data class CategoryWastePointDto(
    val category: String,
    @SerializedName("expired_units") val expiredUnits: String,
    @SerializedName("damaged_units") val damagedUnits: String,
    @SerializedName("removed_units") val removedUnits: String,
    @SerializedName("total_waste_value") val totalWasteValue: String
)

data class WasteStatsDto(
    @SerializedName("expired_units") val expiredUnits: String,
    @SerializedName("expired_value") val expiredValue: String,
    @SerializedName("damaged_units") val damagedUnits: String,
    @SerializedName("damaged_value") val damagedValue: String,
    @SerializedName("removed_units") val removedUnits: String,
    @SerializedName("removed_value") val removedValue: String,
    @SerializedName("total_waste_units") val totalWasteUnits: String,
    @SerializedName("total_waste_value") val totalWasteValue: String,
    @SerializedName("waste_rate_pct") val wasteRatePct: String,
    @SerializedName("recovered_via_deals_value") val recoveredViaDealsValue: String,
    @SerializedName("by_category") val byCategory: List<CategoryWastePointDto> = emptyList()
)

data class StockMovementDto(
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("product_name") val productName: String,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("current_quantity") val currentQuantity: String,
    @SerializedName("units_sold_30d") val unitsSold30d: String,
    @SerializedName("units_added_30d") val unitsAdded30d: String,
    @SerializedName("units_wasted_30d") val unitsWasted30d: String,
    @SerializedName("avg_daily_sales") val avgDailySales: String,
    @SerializedName("estimated_days_to_sell_out") val estimatedDaysToSellOut: Double? = null,
    @SerializedName("earliest_expiry_date") val earliestExpiryDate: String? = null,
    @SerializedName("days_to_earliest_expiry") val daysToEarliestExpiry: Int? = null,
    @SerializedName("movement_status") val movementStatus: String
)

data class SellerIntelligenceDashboardDto(
    @SerializedName("generated_at") val generatedAt: String,
    @SerializedName("total_batches_analyzed") val totalBatchesAnalyzed: Int,
    @SerializedName("safe_count") val safeCount: Int,
    @SerializedName("monitor_count") val monitorCount: Int,
    @SerializedName("warning_count") val warningCount: Int,
    @SerializedName("urgent_count") val urgentCount: Int,
    @SerializedName("critical_count") val criticalCount: Int,
    @SerializedName("expired_count") val expiredCount: Int,
    @SerializedName("near_expiry_value_at_risk") val nearExpiryValueAtRisk: String,
    @SerializedName("expired_value") val expiredValue: String,
    @SerializedName("potential_recovery_value") val potentialRecoveryValue: String,
    @SerializedName("active_deals_count") val activeDealsCount: Int,
    @SerializedName("avg_sell_through_rate_pct") val avgSellThroughRatePct: String,
    @SerializedName("near_expiry_report") val nearExpiryReport: List<BatchIntelligenceDto> = emptyList(),
    @SerializedName("expired_report") val expiredReport: List<BatchIntelligenceDto> = emptyList(),
    val recommendations: List<DiscountRecommendationDto> = emptyList(),
    @SerializedName("offer_performance") val offerPerformance: List<OfferPerformanceDto> = emptyList(),
    @SerializedName("waste_stats") val wasteStats: WasteStatsDto,
    @SerializedName("stock_movement") val stockMovement: List<StockMovementDto> = emptyList()
)

data class NearbyShopDto(
    @SerializedName("seller_user_id") val sellerUserId: String,
    @SerializedName("business_name") val businessName: String,
    @SerializedName("business_category") val businessCategory: String,
    @SerializedName("business_address") val businessAddress: String,
    @SerializedName("logo_url") val logoUrl: String? = null,
    @SerializedName("verification_status") val verificationStatus: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("distance_km") val distanceKm: Double? = null,
    @SerializedName("active_deals_count") val activeDealsCount: Int,
    @SerializedName("max_discount_pct") val maxDiscountPct: String,
    @SerializedName("min_deal_price") val minDealPrice: String? = null,
    @SerializedName("earliest_deal_expiry") val earliestDealExpiry: String? = null,
    val categories: List<String> = emptyList()
)

data class ConsumerPreferenceDto(
    @SerializedName("preferred_category_ids") val preferredCategoryIds: List<String> = emptyList(),
    @SerializedName("max_budget") val maxBudget: String? = null,
    @SerializedName("manual_location_name") val manualLocationName: String? = null,
    @SerializedName("manual_latitude") val manualLatitude: Double? = null,
    @SerializedName("manual_longitude") val manualLongitude: Double? = null,
    @SerializedName("search_radius_km") val searchRadiusKm: Double = 10.0
)

data class PersonalizedDealsDto(
    @SerializedName("recommended_for_you") val recommendedForYou: List<DealDto> = emptyList(),
    @SerializedName("nearby_deals") val nearbyDeals: List<DealDto> = emptyList(),
    @SerializedName("budget_friendly") val budgetFriendly: List<DealDto> = emptyList(),
    @SerializedName("recently_viewed") val recentlyViewed: List<DealDto> = emptyList(),
    @SerializedName("saved_offers") val savedOffers: List<DealDto> = emptyList(),
    @SerializedName("effective_location_label") val effectiveLocationLabel: String? = null,
    @SerializedName("effective_radius_km") val effectiveRadiusKm: Double = 10.0
)
