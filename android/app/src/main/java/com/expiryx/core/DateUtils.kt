package com.expiryx.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object DateUtils {
    private val isoFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun todayIso(): String = LocalDate.now().format(isoFormatter)

    fun parseIso(value: String?): LocalDate? = try {
        value?.take(10)?.let { LocalDate.parse(it, isoFormatter) }
    } catch (_: Exception) {
        null
    }

    fun daysRemaining(expiryIso: String): Long {
        val target = parseIso(expiryIso) ?: return Long.MAX_VALUE
        return ChronoUnit.DAYS.between(LocalDate.now(), target)
    }

    fun expiryStatusFromDays(days: Long): String = when {
        days < 0 -> "expired"
        days == 0L -> "expiring_today"
        days <= 7L -> "expiring_soon"
        else -> "fresh"
    }

    fun formatDaysLabel(days: Int): String = when {
        days < 0 -> "${-days}d overdue"
        days == 0 -> "Expires today"
        days == 1 -> "1 day left"
        else -> "$days days left"
    }
}
