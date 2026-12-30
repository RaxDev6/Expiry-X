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
    @SerializedName("expiry_alerts_enabled") val expiryAlertsEnabled: Boolean = true,
    @SerializedName("low_stock_alerts_enabled") val lowStockAlertsEnabled: Boolean = true,
    @SerializedName("deal_alerts_enabled") val dealAlertsEnabled: Boolean = true,
    @SerializedName("promotional_enabled") val promotionalEnabled: Boolean = false,
    @SerializedName("email_enabled") val emailEnabled: Boolean = false,
    @SerializedName("quiet_hours_enabled") val quietHoursEnabled: Boolean = false,
    @SerializedName("quiet_hours_start") val quietHoursStart: String = "22:00",
    @SerializedName("quiet_hours_end") val quietHoursEnd: String = "07:00"
)

data class DeviceTokenRegisterRequest(
    val token: String,
    val platform: String = "android",
    @SerializedName("device_label") val deviceLabel: String? = null
)

data class DeviceTokenDto(
    val id: String,
    val platform: String,
    @SerializedName("device_label") val deviceLabel: String? = null,
    @SerializedName("masked_token") val maskedToken: String,
    @SerializedName("is_active") val isActive: Boolean,
    @SerializedName("last_seen_at") val lastSeenAt: String? = null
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
