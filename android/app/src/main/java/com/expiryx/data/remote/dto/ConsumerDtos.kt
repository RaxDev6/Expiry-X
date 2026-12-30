package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class ConsumerProductDto(
    val id: String,
    val name: String,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    val category: CategoryDto? = null,
    @SerializedName("purchase_date") val purchaseDate: String? = null,
    @SerializedName("expiry_date") val expiryDate: String,
    val quantity: String,
    val unit: String,
    @SerializedName("storage_location") val storageLocation: String? = null,
    @SerializedName("estimated_value") val estimatedValue: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    val barcode: String? = null,
    val notes: String? = null,
    val outcome: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("expiry_status") val expiryStatus: String
)

data class ConsumerProductRequest(
    val name: String,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("purchase_date") val purchaseDate: String? = null,
    @SerializedName("expiry_date") val expiryDate: String,
    val quantity: String = "1",
    val unit: String = "unit",
    @SerializedName("storage_location") val storageLocation: String? = null,
    @SerializedName("estimated_value") val estimatedValue: String? = null,
    val barcode: String? = null,
    val notes: String? = null,
    val outcome: String? = null,
    @SerializedName("allow_duplicate") val allowDuplicate: Boolean = false
)

data class UpcomingReminderDto(
    @SerializedName("product_id") val productId: String,
    @SerializedName("product_name") val productName: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("days_until_expiry") val daysUntilExpiry: Int,
    @SerializedName("expiry_status") val expiryStatus: String,
    @SerializedName("category_name") val categoryName: String? = null
)

data class ConsumerDashboardDto(
    @SerializedName("greeting_name") val greetingName: String,
    @SerializedName("total_tracked") val totalTracked: Int,
    @SerializedName("expiring_soon") val expiringSoon: Int,
    @SerializedName("expiring_today") val expiringToday: Int,
    val expired: Int,
    @SerializedName("consumed_count") val consumedCount: Int,
    @SerializedName("recently_added") val recentlyAdded: List<ConsumerProductDto>,
    @SerializedName("upcoming_reminders") val upcomingReminders: List<UpcomingReminderDto>
)

data class MonthlyTrendPointDto(
    val month: String,
    @SerializedName("expiring_count") val expiringCount: Int,
    @SerializedName("consumed_count") val consumedCount: Int,
    @SerializedName("expired_count") val expiredCount: Int
)

data class CategoryCountPointDto(
    val category: String,
    val count: Int,
    @SerializedName("estimated_value") val estimatedValue: String
)

data class ExpiryDistributionBucketDto(
    val bucket: String,
    val label: String,
    val count: Int,
    @SerializedName("estimated_value") val estimatedValue: String = "0.00"
)

data class ConsumerMonthlyComparisonDto(
    @SerializedName("current_month") val currentMonth: String,
    @SerializedName("previous_month") val previousMonth: String,
    @SerializedName("consumed_current_month") val consumedCurrentMonth: Int = 0,
    @SerializedName("consumed_previous_month") val consumedPreviousMonth: Int = 0,
    @SerializedName("expired_current_month") val expiredCurrentMonth: Int = 0,
    @SerializedName("expired_previous_month") val expiredPreviousMonth: Int = 0,
    @SerializedName("savings_current_month") val savingsCurrentMonth: String = "0.00",
    @SerializedName("savings_previous_month") val savingsPreviousMonth: String = "0.00"
)

data class ConsumerAnalyticsDto(
    @SerializedName("total_tracked") val totalTracked: Int,
    @SerializedName("consumed_before_expiry") val consumedBeforeExpiry: Int,
    @SerializedName("products_saved_from_expiry") val productsSavedFromExpiry: Int = 0,
    @SerializedName("expired_count") val expiredCount: Int,
    @SerializedName("active_expiring_soon") val activeExpiringSoon: Int = 0,
    @SerializedName("estimated_wastage") val estimatedWastage: String,
    @SerializedName("money_saved_on_deals") val moneySavedOnDeals: String = "0.00",
    @SerializedName("discounted_orders_count") val discountedOrdersCount: Int = 0,
    @SerializedName("total_discount_spend") val totalDiscountSpend: String = "0.00",
    @SerializedName("estimated_value_consumed") val estimatedValueConsumed: String = "0.00",
    @SerializedName("waste_reduction_rate_pct") val wasteReductionRatePct: String = "0.00",
    @SerializedName("pantry_health_score") val pantryHealthScore: Int = 100,
    @SerializedName("monthly_trends") val monthlyTrends: List<MonthlyTrendPointDto>,
    @SerializedName("category_distribution") val categoryDistribution: List<CategoryCountPointDto>,
    @SerializedName("expiry_distribution") val expiryDistribution: List<ExpiryDistributionBucketDto> = emptyList(),
    @SerializedName("monthly_comparison") val monthlyComparison: ConsumerMonthlyComparisonDto? = null
)

data class BarcodeLookupDto(
    val found: Boolean,
    val barcode: String,
    val name: String? = null,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("default_unit") val defaultUnit: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    val source: String = "internal_catalog"
)

data class ConsumerDuplicateCheckDto(
    @SerializedName("duplicate_found") val duplicateFound: Boolean,
    @SerializedName("existing_product_id") val existingProductId: String? = null,
    @SerializedName("existing_product_name") val existingProductName: String? = null,
    @SerializedName("existing_expiry_date") val existingExpiryDate: String? = null,
    @SerializedName("existing_quantity") val existingQuantity: String? = null,
    val barcode: String? = null,
    @SerializedName("match_reason") val matchReason: String? = null
)

data class CalendarDayEntryDto(
    val date: String,
    val total: Int,
    @SerializedName("expired_count") val expiredCount: Int,
    @SerializedName("expiring_today_count") val expiringTodayCount: Int,
    @SerializedName("expiring_soon_count") val expiringSoonCount: Int,
    @SerializedName("fresh_count") val freshCount: Int,
    val products: List<ConsumerProductDto>
)

data class ConsumerCalendarDto(
    val year: Int,
    val month: Int,
    val days: List<CalendarDayEntryDto>
)
