package com.expiryx.core

object Validators {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    fun isValidPassword(password: String): Boolean = password.length >= 8

    fun isValidDateIso(value: String): Boolean = DateUtils.parseIso(value) != null

    fun isPositiveNumber(value: String): Boolean = value.toDoubleOrNull()?.let { it > 0.0 } == true

    fun isNonNegativeNumber(value: String): Boolean = value.toDoubleOrNull()?.let { it >= 0.0 } == true

    fun isValidDiscount(value: String): Boolean =
        value.toDoubleOrNull()?.let { it > 0.0 && it < 100.0 } == true
}
