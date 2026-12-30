package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class NotificationDto(
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    @SerializedName("reference_type") val referenceType: String? = null,
    @SerializedName("reference_id") val referenceId: String? = null,
    @SerializedName("is_read") val isRead: Boolean,
    @SerializedName("created_at") val createdAt: String
)

data class UnreadCountDto(@SerializedName("unread_count") val unreadCount: Int)

data class NotificationPreferenceDto(
    @SerializedName("push_enabled") val pushEnabled: Boolean,
    @SerializedName("reminder_days") val reminderDays: List<Int>,
    @SerializedName("daily_digest_enabled") val dailyDigestEnabled: Boolean,
    @SerializedName("deal_updates_enabled") val dealUpdatesEnabled: Boolean,
    @SerializedName("nearby_deals_enabled") val nearbyDealsEnabled: Boolean = true,
    @SerializedName("saved_offer_alerts_enabled") val savedOfferAlertsEnabled: Boolean = true,
    @SerializedName("inventory_warnings_enabled") val inventoryWarningsEnabled: Boolean = true,
    @SerializedName("deal_radius_km") val dealRadiusKm: Double = 10.0
)

data class AdminPlatformStatsDto(
    @SerializedName("total_users") val totalUsers: Int,
    @SerializedName("total_consumers") val totalConsumers: Int,
    @SerializedName("total_sellers") val totalSellers: Int,
    @SerializedName("pending_seller_verifications") val pendingSellerVerifications: Int,
    @SerializedName("suspended_accounts") val suspendedAccounts: Int,
    @SerializedName("total_consumer_products") val totalConsumerProducts: Int,
    @SerializedName("total_seller_inventory_items") val totalSellerInventoryItems: Int,
    @SerializedName("active_deals") val activeDeals: Int,
    @SerializedName("open_reports") val openReports: Int,
    @SerializedName("total_orders") val totalOrders: Int
)

data class AdminUserDto(
    val id: String,
    val email: String,
    val phone: String? = null,
    val role: String,
    val status: String,
    @SerializedName("display_name") val displayName: String,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("verification_status") val verificationStatus: String? = null
)

data class AdminAccountStatusRequest(val status: String, val reason: String? = null)

data class AdminSellerVerificationRequest(val status: String, val notes: String? = null)

data class ProductReportDto(
    val id: String,
    @SerializedName("deal_id") val dealId: String? = null,
    @SerializedName("deal_title") val dealTitle: String? = null,
    val reason: String,
    val details: String? = null,
    val status: String,
    @SerializedName("admin_notes") val adminNotes: String? = null
)

data class AdminReportUpdateRequest(
    val status: String,
    @SerializedName("admin_notes") val adminNotes: String? = null,
    @SerializedName("remove_deal") val removeDeal: Boolean = false
)

data class ReportDealRequest(
    @SerializedName("deal_id") val dealId: String,
    val reason: String,
    val details: String? = null
)
