package com.expiryx.notifications

/**
 * Pure Kotlin resolver mapping notification metadata to existing app navigation routes.
 */
object NotificationDeepLink {
    const val EXTRA_REF_TYPE = "notification_ref_type"
    const val EXTRA_REF_ID = "notification_ref_id"
    const val EXTRA_TYPE = "notification_type"

    fun resolveRoute(
        referenceType: String?,
        referenceId: String?,
        role: String?
    ): String {
        val id = referenceId?.takeIf { it.isNotBlank() }
        return when (referenceType?.lowercase()) {
            "consumer_product" -> if (role == "consumer" && id != null) {
                "consumer/product/$id"
            } else {
                fallbackNotificationsRoute(role)
            }
            "consumer_digest" -> if (role == "consumer") {
                "consumer/products"
            } else {
                fallbackNotificationsRoute(role)
            }
            "inventory_batch" -> if (role == "seller") {
                "seller/expiry"
            } else {
                fallbackNotificationsRoute(role)
            }
            "inventory" -> if (role == "seller" && id != null) {
                "seller/inventory/$id"
            } else if (role == "seller") {
                "seller/inventory"
            } else {
                fallbackNotificationsRoute(role)
            }
            "seller_digest" -> if (role == "seller") {
                "seller/expiry"
            } else {
                fallbackNotificationsRoute(role)
            }
            "deal" -> when (role) {
                "consumer" -> if (id != null) "consumer/deal/$id" else "consumer/discover"
                "seller" -> "seller/deals"
                else -> fallbackNotificationsRoute(role)
            }
            "order" -> when (role) {
                "consumer" -> "consumer/orders"
                "seller" -> "seller/orders"
                else -> fallbackNotificationsRoute(role)
            }
            "seller_verification" -> if (role == "seller") {
                "seller/profile"
            } else {
                fallbackNotificationsRoute(role)
            }
            else -> fallbackNotificationsRoute(role)
        }
    }

    private fun fallbackNotificationsRoute(role: String?): String = when (role) {
        "seller" -> "seller/notifications"
        "admin" -> "admin/dashboard"
        else -> "consumer/notifications"
    }
}
