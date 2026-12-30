package com.expiryx

import com.expiryx.notifications.NotificationDeepLink
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase10NotificationDeepLinkTest {

    @Test
    fun resolvesConsumerDeepLinksCorrectly() {
        assertEquals(
            "consumer/product/prod-123",
            NotificationDeepLink.resolveRoute("consumer_product", "prod-123", "consumer")
        )
        assertEquals(
            "consumer/deal/deal-9",
            NotificationDeepLink.resolveRoute("deal", "deal-9", "consumer")
        )
        assertEquals(
            "consumer/orders",
            NotificationDeepLink.resolveRoute("order", "ord-1", "consumer")
        )
        assertEquals(
            "consumer/products",
            NotificationDeepLink.resolveRoute("consumer_digest", "2026-12-31", "consumer")
        )
    }

    @Test
    fun resolvesSellerDeepLinksCorrectly() {
        assertEquals(
            "seller/expiry",
            NotificationDeepLink.resolveRoute("inventory_batch", "b-1", "seller")
        )
        assertEquals(
            "seller/inventory/inv-7",
            NotificationDeepLink.resolveRoute("inventory", "inv-7", "seller")
        )
        assertEquals(
            "seller/deals",
            NotificationDeepLink.resolveRoute("deal", "deal-9", "seller")
        )
        assertEquals(
            "seller/orders",
            NotificationDeepLink.resolveRoute("order", "ord-2", "seller")
        )
        assertEquals(
            "seller/profile",
            NotificationDeepLink.resolveRoute("seller_verification", "v-1", "seller")
        )
    }

    @Test
    fun preventsCrossRoleDeepLinksAndFallsBackSafely() {
        assertEquals(
            "consumer/notifications",
            NotificationDeepLink.resolveRoute("inventory", "inv-7", "consumer")
        )
        assertEquals(
            "seller/notifications",
            NotificationDeepLink.resolveRoute("consumer_product", "prod-123", "seller")
        )
        assertEquals(
            "consumer/notifications",
            NotificationDeepLink.resolveRoute(null, null, "consumer")
        )
    }
}
