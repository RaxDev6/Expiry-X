package com.expiryx

import com.expiryx.core.DateUtils
import com.expiryx.core.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CoreValidationAndExpiryTest {

    @Test
    fun emailValidation_acceptsValidAndRejectsInvalid() {
        assertTrue(Validators.isValidEmail("user@expiryx.app"))
        assertFalse(Validators.isValidEmail("invalid-email"))
        assertFalse(Validators.isValidEmail(""))
    }

    @Test
    fun passwordAndDiscountValidation_enforceBounds() {
        assertTrue(Validators.isValidPassword("StrongPass123"))
        assertFalse(Validators.isValidPassword("short"))
        assertTrue(Validators.isValidDiscount("25"))
        assertFalse(Validators.isValidDiscount("0"))
        assertFalse(Validators.isValidDiscount("100"))
    }

    @Test
    fun expiryStatusMapping_matchesBackendContract() {
        assertEquals("expired", DateUtils.expiryStatusFromDays(-1))
        assertEquals("expiring_today", DateUtils.expiryStatusFromDays(0))
        assertEquals("expiring_soon", DateUtils.expiryStatusFromDays(5))
        assertEquals("fresh", DateUtils.expiryStatusFromDays(15))
    }

    @Test
    fun daysRemaining_calculatesRelativeToToday() {
        val today = LocalDate.now().toString()
        val tomorrow = LocalDate.now().plusDays(1).toString()
        val yesterday = LocalDate.now().minusDays(1).toString()
        assertEquals(0L, DateUtils.daysRemaining(today))
        assertEquals(1L, DateUtils.daysRemaining(tomorrow))
        assertEquals(-1L, DateUtils.daysRemaining(yesterday))
    }
}
