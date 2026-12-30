package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class InventoryBatchDto(
    val id: String,
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("inventory_name") val inventoryName: String? = null,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("manufacturing_date") val manufacturingDate: String? = null,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("initial_quantity") val initialQuantity: String,
    val quantity: String,
    @SerializedName("sold_quantity") val soldQuantity: String,
    @SerializedName("damaged_quantity") val damagedQuantity: String,
    @SerializedName("removed_quantity") val removedQuantity: String,
    @SerializedName("purchase_price") val purchasePrice: String,
    @SerializedName("selling_price") val sellingPrice: String,
    @SerializedName("minimum_selling_price") val minimumSellingPrice: String? = null,
    @SerializedName("stock_status") val stockStatus: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("expiry_status") val expiryStatus: String
)

data class InventoryDto(
    val id: String,
    val name: String,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    val category: CategoryDto? = null,
    val sku: String? = null,
    val barcode: String? = null,
    val unit: String,
    val description: String? = null,
    @SerializedName("low_stock_threshold") val lowStockThreshold: String,
    @SerializedName("total_quantity") val totalQuantity: String,
    @SerializedName("batch_count") val batchCount: Int,
    @SerializedName("earliest_expiry_date") val earliestExpiryDate: String? = null,
    val batches: List<InventoryBatchDto> = emptyList()
)

data class InventoryCreateRequest(
    val name: String,
    val brand: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    val sku: String? = null,
    val barcode: String? = null,
    val unit: String = "unit",
    val description: String? = null,
    @SerializedName("initial_batch_number") val initialBatchNumber: String? = null,
    @SerializedName("initial_expiry_date") val initialExpiryDate: String? = null,
    @SerializedName("initial_manufacturing_date") val initialManufacturingDate: String? = null,
    @SerializedName("initial_quantity") val initialQuantity: String? = null,
    @SerializedName("initial_purchase_price") val initialPurchasePrice: String? = null,
    @SerializedName("initial_selling_price") val initialSellingPrice: String? = null,
    @SerializedName("allow_duplicate_barcode") val allowDuplicateBarcode: Boolean = false
)

data class BatchCreateRequest(
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("manufacturing_date") val manufacturingDate: String? = null,
    @SerializedName("expiry_date") val expiryDate: String,
    val quantity: String,
    @SerializedName("purchase_price") val purchasePrice: String,
    @SerializedName("selling_price") val sellingPrice: String,
    @SerializedName("minimum_selling_price") val minimumSellingPrice: String? = null
)

data class BatchActionRequest(
    val action: String,
    val quantity: String,
    val note: String? = null
)

data class InventoryActivityDto(
    val id: String,
    @SerializedName("inventory_name") val inventoryName: String? = null,
    @SerializedName("batch_number") val batchNumber: String? = null,
    @SerializedName("event_type") val eventType: String,
    @SerializedName("quantity_delta") val quantityDelta: String,
    @SerializedName("revenue_impact") val revenueImpact: String,
    val note: String? = null,
    @SerializedName("created_at") val createdAt: String
)

data class SellerDashboardDto(
    @SerializedName("business_name") val businessName: String,
    @SerializedName("verification_status") val verificationStatus: String,
    @SerializedName("total_products") val totalProducts: Int,
    @SerializedName("total_inventory_quantity") val totalInventoryQuantity: String,
    @SerializedName("expiring_batches") val expiringBatches: Int,
    @SerializedName("expired_stock_batches") val expiredStockBatches: Int,
    @SerializedName("low_stock_products") val lowStockProducts: Int = 0,
    @SerializedName("active_listings") val activeListings: Int,
    @SerializedName("near_expiry_deals") val nearExpiryDeals: Int,
    @SerializedName("estimated_inventory_value") val estimatedInventoryValue: String,
    @SerializedName("unread_notifications") val unreadNotifications: Int = 0,
    @SerializedName("recently_added") val recentlyAdded: List<InventoryDto> = emptyList(),
    @SerializedName("recent_activity") val recentActivity: List<InventoryActivityDto>
)

data class InventoryUpdateRequest(
    val name: String? = null,
    val brand: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    val sku: String? = null,
    val barcode: String? = null,
    val unit: String? = null,
    val description: String? = null,
    @SerializedName("low_stock_threshold") val lowStockThreshold: String? = null
)

data class BulkInventoryRowErrorDto(
    val row: Int,
    val name: String? = null,
    val reason: String
)

data class BulkInventoryRequest(
    val items: List<InventoryCreateRequest>
)

data class BulkInventoryResponseDto(
    @SerializedName("created_count") val createdCount: Int,
    @SerializedName("skipped_count") val skippedCount: Int,
    val errors: List<BulkInventoryRowErrorDto> = emptyList(),
    @SerializedName("created_items") val createdItems: List<InventoryDto> = emptyList()
)

data class DealCleanupResponseDto(
    @SerializedName("removed_count") val removedCount: Int,
    val message: String
)

data class UploadResponseDto(
    val url: String
)

data class SellerExpiryBucketsDto(
    val expired: List<InventoryBatchDto>,
    @SerializedName("expiring_today") val expiringToday: List<InventoryBatchDto>,
    @SerializedName("within_3_days") val within3Days: List<InventoryBatchDto>,
    @SerializedName("within_7_days") val within7Days: List<InventoryBatchDto>,
    @SerializedName("within_30_days") val within30Days: List<InventoryBatchDto>
)

data class SellerMonthlySaleDto(
    val month: String,
    @SerializedName("sales_revenue") val salesRevenue: String,
    @SerializedName("units_sold") val unitsSold: String,
    @SerializedName("wastage_value") val wastageValue: String
)

data class SellerCategoryValueDto(
    val category: String,
    val quantity: String,
    val value: String
)

data class SellerDealPerformanceDto(
    @SerializedName("deal_id") val dealId: String,
    val title: String,
    val status: String,
    @SerializedName("views_count") val viewsCount: Int = 0,
    @SerializedName("saves_count") val savesCount: Int = 0,
    @SerializedName("orders_count") val ordersCount: Int = 0,
    val revenue: String = "0.00",
    @SerializedName("conversion_rate_pct") val conversionRatePct: String = "0.00"
)

data class SellerMonthlyComparisonDto(
    @SerializedName("current_month") val currentMonth: String,
    @SerializedName("previous_month") val previousMonth: String,
    @SerializedName("sales_current_month") val salesCurrentMonth: String = "0.00",
    @SerializedName("sales_previous_month") val salesPreviousMonth: String = "0.00",
    @SerializedName("sales_change_pct") val salesChangePct: String = "0.00",
    @SerializedName("orders_current_month") val ordersCurrentMonth: Int = 0,
    @SerializedName("orders_previous_month") val ordersPreviousMonth: Int = 0,
    @SerializedName("wastage_current_month") val wastageCurrentMonth: String = "0.00",
    @SerializedName("wastage_previous_month") val wastagePreviousMonth: String = "0.00"
)

data class SellerAnalyticsDto(
    @SerializedName("inventory_valuation") val inventoryValuation: String,
    @SerializedName("monthly_sales_total") val monthlySalesTotal: String,
    @SerializedName("total_sales_revenue") val totalSalesRevenue: String = "0.00",
    @SerializedName("total_orders_count") val totalOrdersCount: Int = 0,
    @SerializedName("products_sold") val productsSold: String,
    @SerializedName("expired_inventory_units") val expiredInventoryUnits: String,
    @SerializedName("expired_stock_value") val expiredStockValue: String = "0.00",
    @SerializedName("unsold_expired_batches_count") val unsoldExpiredBatchesCount: Int = 0,
    @SerializedName("estimated_wastage") val estimatedWastage: String,
    @SerializedName("approaching_expiry_batches") val approachingExpiryBatches: Int = 0,
    @SerializedName("approaching_expiry_units") val approachingExpiryUnits: String = "0",
    @SerializedName("approaching_expiry_value") val approachingExpiryValue: String = "0.00",
    @SerializedName("discount_units_sold") val discountUnitsSold: String = "0",
    @SerializedName("discount_revenue") val discountRevenue: String = "0.00",
    @SerializedName("discount_orders_count") val discountOrdersCount: Int = 0,
    @SerializedName("estimated_losses_prevented") val estimatedLossesPrevented: String = "0.00",
    @SerializedName("total_deal_views") val totalDealViews: Int = 0,
    @SerializedName("total_deal_saves") val totalDealSaves: Int = 0,
    @SerializedName("discount_conversion_rate_pct") val discountConversionRatePct: String = "0.00",
    @SerializedName("active_deals_count") val activeDealsCount: Int,
    @SerializedName("total_discount_savings_offered") val totalDiscountSavingsOffered: String,
    @SerializedName("inventory_health_score") val inventoryHealthScore: Int = 100,
    @SerializedName("monthly_sales") val monthlySales: List<SellerMonthlySaleDto>,
    @SerializedName("category_inventory") val categoryInventory: List<SellerCategoryValueDto>,
    @SerializedName("deal_performance") val dealPerformance: List<SellerDealPerformanceDto> = emptyList(),
    @SerializedName("monthly_comparison") val monthlyComparison: SellerMonthlyComparisonDto? = null
)

data class DealDto(
    val id: String,
    @SerializedName("seller_user_id") val sellerUserId: String,
    @SerializedName("seller_name") val sellerName: String,
    @SerializedName("seller_address") val sellerAddress: String,
    @SerializedName("seller_category") val sellerCategory: String,
    @SerializedName("seller_verified") val sellerVerified: Boolean,
    @SerializedName("inventory_id") val inventoryId: String,
    @SerializedName("batch_id") val batchId: String,
    @SerializedName("batch_number") val batchNumber: String,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    val title: String,
    val description: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("original_price") val originalPrice: String,
    @SerializedName("discount_percentage") val discountPercentage: String,
    @SerializedName("discounted_price") val discountedPrice: String,
    @SerializedName("available_quantity") val availableQuantity: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("valid_from") val validFrom: String? = null,
    @SerializedName("valid_until") val validUntil: String,
    @SerializedName("fulfillment_type") val fulfillmentType: String,
    val status: String,
    @SerializedName("deactivation_reason") val deactivationReason: String? = null,
    @SerializedName("distance_km") val distanceKm: Double? = null,
    @SerializedName("is_favorite") val isFavorite: Boolean = false,
    @SerializedName("views_count") val viewsCount: Int = 0,
    @SerializedName("saves_count") val savesCount: Int = 0,
    @SerializedName("recommended_discount_pct") val recommendedDiscountPct: String? = null,
    @SerializedName("seller_latitude") val sellerLatitude: Double? = null,
    @SerializedName("seller_longitude") val sellerLongitude: Double? = null,
    @SerializedName("savings_amount") val savingsAmount: String? = null,
    @SerializedName("risk_level") val riskLevel: String? = null
)

data class DealCreateRequest(
    @SerializedName("batch_id") val batchId: String,
    val title: String? = null,
    val description: String? = null,
    @SerializedName("discount_percentage") val discountPercentage: String,
    @SerializedName("available_quantity") val availableQuantity: String,
    @SerializedName("valid_until") val validUntil: String,
    @SerializedName("fulfillment_type") val fulfillmentType: String = "pickup"
)

data class DealUpdateRequest(
    val status: String? = null,
    @SerializedName("discount_percentage") val discountPercentage: String? = null,
    @SerializedName("available_quantity") val availableQuantity: String? = null
)

data class OrderCreateRequest(
    @SerializedName("deal_id") val dealId: String,
    val quantity: String,
    @SerializedName("fulfillment_type") val fulfillmentType: String = "pickup",
    val notes: String? = null
)

data class OrderStatusUpdateRequest(val status: String)

data class OrderDto(
    val id: String,
    @SerializedName("consumer_name") val consumerName: String? = null,
    @SerializedName("seller_name") val sellerName: String? = null,
    @SerializedName("item_name") val itemName: String,
    val quantity: String,
    @SerializedName("unit_price") val unitPrice: String,
    @SerializedName("total_price") val totalPrice: String,
    @SerializedName("fulfillment_type") val fulfillmentType: String,
    val status: String,
    @SerializedName("created_at") val createdAt: String
)

data class FavoriteToggleDto(
    @SerializedName("deal_id") val dealId: String,
    @SerializedName("is_favorite") val isFavorite: Boolean
)

data class SellerBarcodeLookupDto(
    val found: Boolean,
    val barcode: String,
    val source: String = "none",
    @SerializedName("existing_inventory_id") val existingInventoryId: String? = null,
    @SerializedName("existing_inventory_name") val existingInventoryName: String? = null,
    @SerializedName("existing_batch_count") val existingBatchCount: Int = 0,
    @SerializedName("existing_batches") val existingBatches: List<String> = emptyList(),
    val name: String? = null,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("default_unit") val defaultUnit: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null
)
