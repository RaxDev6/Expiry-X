package com.expiryx.scanner

import java.time.LocalDate
import java.time.YearMonth

data class ParsedDateToken(
    val date: LocalDate,
    val rawText: String,
    val startIndex: Int,
    val endIndex: Int,
    val isMonthYearOnly: Boolean = false,
    val isAmbiguousOrder: Boolean = false
)

data class ShelfLifeDuration(
    val amount: Int,
    val unit: String, // DAYS, WEEKS, MONTHS, YEARS
    val rawText: String
) {
    fun applyTo(baseDate: LocalDate): LocalDate = when (unit) {
        "DAYS" -> baseDate.plusDays(amount.toLong())
        "WEEKS" -> baseDate.plusWeeks(amount.toLong())
        "MONTHS" -> baseDate.plusMonths(amount.toLong())
        "YEARS" -> baseDate.plusYears(amount.toLong())
        else -> baseDate
    }

    fun displayLabel(): String {
        val u = unit.lowercase().let { if (amount == 1) it.removeSuffix("s") else it }
        return "$amount $u"
    }
}

/**
 * Pure Kotlin Indian & international date parser tailored for dot-matrix
 * and printed Indian FMCG, dairy, food, cosmetic, and pharmaceutical packaging.
 */
object IndianDateParser {
    private const val MIN_YEAR = 2015
    private const val MAX_YEAR = 2045

    private val MONTH_MAP = mapOf(
        "JAN" to 1, "JANUARY" to 1, "JN" to 1,
        "FEB" to 2, "FEBRUARY" to 2, "FE" to 2,
        "MAR" to 3, "MARCH" to 3, "MR" to 3,
        "APR" to 4, "APRIL" to 4, "AP" to 4,
        "MAY" to 5, "MY" to 5,
        "JUN" to 6, "JUNE" to 6,
        "JUL" to 7, "JULY" to 7, "JL" to 7,
        "AUG" to 8, "AUGUST" to 8, "AU" to 8,
        "SEP" to 9, "SEPT" to 9, "SEPTEMBER" to 9, "SE" to 9,
        "OCT" to 10, "OCTOBER" to 10, "OC" to 10,
        "NOV" to 11, "NOVEMBER" to 11, "NV" to 11, "NO" to 11,
        "DEC" to 12, "DECEMBER" to 12, "DE" to 12
    )

    private val NUMBER_WORDS = mapOf(
        "ONE" to 1, "TWO" to 2, "THREE" to 3, "FOUR" to 4, "FIVE" to 5,
        "SIX" to 6, "SEVEN" to 7, "EIGHT" to 8, "NINE" to 9, "TEN" to 10,
        "ELEVEN" to 11, "TWELVE" to 12, "EIGHTEEN" to 18, "TWENTY" to 20,
        "TWENTYFOUR" to 24, "THIRTY" to 30, "THIRTYSIX" to 36
    )

    private const val MONTH_ALT =
        "JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUN(?:E)?|JUL(?:Y)?|AUG(?:UST)?|SEPT?|SEPTEMBER|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?"

    private const val SEP = "[/\\-.\\s]+"

    // 1. YYYY-MM-DD / YYYY/MM/DD / YYYY.MM.DD
    private val ISO_DATE_REGEX = Regex(
        "(?<![A-Za-z0-9])(20\\d{2})[/\\-.\\s]+([01]?\\d)[/\\-.\\s]+([0-3]?\\d)(?![A-Za-z0-9])"
    )

    // 2. DD MMM YYYY or DD MMM YY (also handles compact 15AUG26, 03-MAR-2027, 15 SEPT 26)
    private val DAY_MONTH_NAME_YEAR_REGEX = Regex(
        "(?<![A-Za-z0-9])([0-3]?\\d)[/\\-.\\s]*($MONTH_ALT)[.,/\\-.\\s]*(\\d{4}|\\d{2})(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE
    )

    // 3. MMM DD YYYY / MMM DD, YY
    private val MONTH_NAME_DAY_YEAR_REGEX = Regex(
        "(?<![A-Za-z0-9])($MONTH_ALT)[.,/\\-.\\s]+([0-3]?\\d)[,\\s/\\-.]+(\\d{4}|\\d{2})(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE
    )

    // 4. DD/MM/YYYY or DD/MM/YY (Indian default day-first)
    private val NUMERIC_DMY_REGEX = Regex(
        "(?<![A-Za-z0-9])([0-3]?\\d)$SEP([0-3]?\\d)$SEP(\\d{4}|\\d{2})(?![A-Za-z0-9])"
    )

    // 5. MMM YYYY / MMM YY / MMM-2026 / OCT/27
    private val MONTH_NAME_YEAR_REGEX = Regex(
        "(?<![A-Za-z0-9])($MONTH_ALT)[.,/\\-.\\s']*(\\d{4}|\\d{2})(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE
    )

    // 6. MM/YYYY or MM/YY (avoid matching times or ratios by restricting separators to / - .)
    private val NUMERIC_MY_REGEX = Regex(
        "(?<![A-Za-z0-9/.\\-])([01]?\\d)[/\\-.](\\d{4}|\\d{2})(?![A-Za-z0-9/.\\-])"
    )

    // 7. Compact labeled dot-matrix dates: DDMMYYYY, DDMMYY, MMYYYY (only invoked in labeled spans)
    private val COMPACT_DATE_REGEX = Regex(
        "(?<![A-Za-z0-9])(\\d{8}|\\d{6})(?![A-Za-z0-9])"
    )

    // Shelf-life phrases (FSSAI Indian standard packaging)
    private val SHELF_LIFE_REGEX = Regex(
        "(?:BEST\\s*BEFORE|USE\\s*WITHIN|CONSUME\\s*WITHIN|SHELF\\s*LIFE|VALID\\s*(?:FOR|UPTO|UP\\s*TO))\\s*" +
            "(?:OF\\s*)?(\\d{1,3}|ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|EIGHTEEN|TWENTY\\s*FOUR|THIRTY\\s*SIX)\\s*" +
            "(DAYS?|WEEKS?|WKS?|MONTHS?|MTHS?|MOS?|MONS?|YEARS?|YRS?|YR)",
        RegexOption.IGNORE_CASE
    )

    /**
     * Corrects common ML Kit OCR character confusions inside numeric date strings ONLY
     * (never mutates month names or label words).
     */
    fun normalizeOcrDateFragment(text: String): String {
        val cleaned = text
            .replace('—', '-')
            .replace('–', '-')
            .replace('−', '-')
            .replace(':', '/')
            .replace(Regex("(?<=\\d)[Oo](?=[\\d/\\-.])"), "0")
            .replace(Regex("(?<=[\\d/\\-.])[Oo](?=\\d)"), "0")
            .replace(Regex("(?<=\\d)[Il|](?=[\\d/\\-.])"), "1")
            .replace(Regex("(?<=[\\d/\\-.])[Il|](?=\\d)"), "1")
            .replace(Regex("(?<=[/\\-.])[Oo](?=\\d)"), "0")
            .replace(Regex("(?<=\\d)[Ss](?=[/\\-.\\d])"), "5")
            .replace("0CT", "OCT", ignoreCase = true)
            .replace("N0V", "NOV", ignoreCase = true)
        return cleaned
    }

    /**
     * Extracts all valid date tokens from a text snippet in left-to-right order,
     * avoiding overlapping sub-matches (e.g., matching DD/MM/YYYY instead of also MM/YYYY).
     *
     * @param preferEndOfMonth true for EXPIRY month-only dates (e.g. 08/2026 -> 2026-08-31),
     *                         false for MFG/PKD month-only dates (e.g. 08/2026 -> 2026-08-01).
     * @param allowCompactDigits true only when searching right after an explicit MFG/EXP/PKD label.
     */
    fun parseAllDates(
        input: String,
        preferEndOfMonth: Boolean,
        allowCompactDigits: Boolean = false
    ): List<ParsedDateToken> {
        val text = normalizeOcrDateFragment(input)
        val occupied = mutableListOf<IntRange>()
        val results = mutableListOf<ParsedDateToken>()

        fun isFree(start: Int, end: Int): Boolean =
            occupied.none { start <= it.last && end > it.first }

        fun record(token: ParsedDateToken) {
            if (isFree(token.startIndex, token.endIndex)) {
                occupied.add(token.startIndex until token.endIndex)
                results.add(token)
            }
        }

        // 1. YYYY-MM-DD
        for (m in ISO_DATE_REGEX.findAll(text)) {
            val year = m.groupValues[1].toIntOrNull() ?: continue
            val month = m.groupValues[2].toIntOrNull() ?: continue
            val day = m.groupValues[3].toIntOrNull() ?: continue
            val date = buildValidDate(year, month, day) ?: continue
            record(ParsedDateToken(date, m.value.trim(), m.range.first, m.range.last + 1))
        }

        // 2. DD MMM YYYY / DD MMM YY
        for (m in DAY_MONTH_NAME_YEAR_REGEX.findAll(text)) {
            val day = m.groupValues[1].toIntOrNull() ?: continue
            val month = parseMonthName(m.groupValues[2]) ?: continue
            val year = normalizeYear(m.groupValues[3]) ?: continue
            val date = buildValidDate(year, month, day) ?: continue
            record(ParsedDateToken(date, m.value.trim(), m.range.first, m.range.last + 1))
        }

        // 3. MMM DD YYYY
        for (m in MONTH_NAME_DAY_YEAR_REGEX.findAll(text)) {
            val month = parseMonthName(m.groupValues[1]) ?: continue
            val day = m.groupValues[2].toIntOrNull() ?: continue
            val year = normalizeYear(m.groupValues[3]) ?: continue
            val date = buildValidDate(year, month, day) ?: continue
            record(ParsedDateToken(date, m.value.trim(), m.range.first, m.range.last + 1))
        }

        // 4. DD/MM/YYYY or DD/MM/YY (Indian default day-first)
        for (m in NUMERIC_DMY_REGEX.findAll(text)) {
            val first = m.groupValues[1].toIntOrNull() ?: continue
            val second = m.groupValues[2].toIntOrNull() ?: continue
            val rawYear = m.groupValues[3]
            // Guard against phone numbers / codes like "12 34 56" where year is odd or not plausible
            val year = normalizeYear(rawYear) ?: continue
            // Guard against pure space-separated random small numbers (like "10 05 20") unless 4-digit year or real separator
            val hasPunctSep = m.value.any { it == '/' || it == '-' || it == '.' }
            if (!hasPunctSep && rawYear.length == 2 && year !in 2020..2035) continue

            val (day, month, ambiguous) = resolveDayMonthIndian(first, second) ?: continue
            val date = buildValidDate(year, month, day) ?: continue
            record(
                ParsedDateToken(
                    date = date,
                    rawText = m.value.trim(),
                    startIndex = m.range.first,
                    endIndex = m.range.last + 1,
                    isAmbiguousOrder = ambiguous
                )
            )
        }

        // 5. MMM YYYY / MMM YY
        for (m in MONTH_NAME_YEAR_REGEX.findAll(text)) {
            val month = parseMonthName(m.groupValues[1]) ?: continue
            val year = normalizeYear(m.groupValues[2]) ?: continue
            val date = resolveMonthYear(year, month, preferEndOfMonth) ?: continue
            record(
                ParsedDateToken(
                    date = date,
                    rawText = m.value.trim(),
                    startIndex = m.range.first,
                    endIndex = m.range.last + 1,
                    isMonthYearOnly = true
                )
            )
        }

        // 6. MM/YYYY or MM/YY
        for (m in NUMERIC_MY_REGEX.findAll(text)) {
            val month = m.groupValues[1].toIntOrNull() ?: continue
            val rawYear = m.groupValues[2]
            if (month !in 1..12) continue
            // Avoid mistaking decimal prices (e.g. "Rs. 10.26", "MRP 12.25") or weights (e.g. "12.25g") for MM.YY dates
            val sepChar = m.value.firstOrNull { it == '/' || it == '-' || it == '.' }
            if (sepChar == '.' && rawYear.length == 2) {
                val prefix = text.substring(0, m.range.first).trimEnd().takeLast(12).uppercase()
                val suffix = text.substring(m.range.last + 1).trimStart().take(4).uppercase()
                if (!allowCompactDigits && (
                        prefix.endsWith("RS.") || prefix.endsWith("RS") || prefix.endsWith("INR") ||
                            prefix.endsWith("₹") || prefix.contains("MRP") || prefix.contains("M.R.P")
                        )
                ) {
                    continue
                }
                if (suffix.startsWith("G") || suffix.startsWith("KG") || suffix.startsWith("ML") ||
                    suffix.startsWith("L ") || suffix == "L" || suffix.startsWith("%")
                ) {
                    continue
                }
            }
            val year = normalizeYear(rawYear) ?: continue
            if (rawYear.length == 2 && year !in 2020..2038) continue
            val date = resolveMonthYear(year, month, preferEndOfMonth) ?: continue
            record(
                ParsedDateToken(
                    date = date,
                    rawText = m.value.trim(),
                    startIndex = m.range.first,
                    endIndex = m.range.last + 1,
                    isMonthYearOnly = true
                )
            )
        }

        // 7. Compact dot-matrix dates (only after an explicit label like EXP/MFG/PKD)
        if (allowCompactDigits) {
            for (m in COMPACT_DATE_REGEX.findAll(text)) {
                val digits = m.value
                val parsed = parseCompactDigits(digits, preferEndOfMonth) ?: continue
                record(
                    ParsedDateToken(
                        date = parsed.first,
                        rawText = digits,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                        isMonthYearOnly = parsed.second
                    )
                )
            }
        }

        return results.sortedBy { it.startIndex }
    }

    fun parseShelfLifeDuration(text: String): ShelfLifeDuration? {
        val m = SHELF_LIFE_REGEX.find(text) ?: return null
        val amountToken = m.groupValues[1].uppercase().replace("\\s+".toRegex(), "")
        val amount = amountToken.toIntOrNull() ?: NUMBER_WORDS[amountToken] ?: return null
        if (amount <= 0 || amount > 1825) return null
        val unitToken = m.groupValues[2].uppercase()
        val unit = when {
            unitToken.startsWith("D") -> "DAYS"
            unitToken.startsWith("W") -> "WEEKS"
            unitToken.startsWith("M") -> "MONTHS"
            unitToken.startsWith("Y") -> "YEARS"
            else -> return null
        }
        // Sanity limits
        if (unit == "YEARS" && amount > 10) return null
        if (unit == "MONTHS" && amount > 120) return null
        return ShelfLifeDuration(amount = amount, unit = unit, rawText = m.value.trim())
    }

    private fun parseCompactDigits(digits: String, preferEndOfMonth: Boolean): Pair<LocalDate, Boolean>? {
        return when (digits.length) {
            8 -> {
                // DDMMYYYY
                val d = digits.substring(0, 2).toIntOrNull() ?: return null
                val m = digits.substring(2, 4).toIntOrNull() ?: return null
                val y = digits.substring(4, 8).toIntOrNull() ?: return null
                buildValidDate(y, m, d)?.let { it to false }
            }
            6 -> {
                // Try DDMMYY first, then MMYYYY
                val d = digits.substring(0, 2).toIntOrNull() ?: return null
                val m = digits.substring(2, 4).toIntOrNull() ?: return null
                val yy = digits.substring(4, 6).toIntOrNull() ?: return null
                val dmyDate = normalizeYear(yy.toString().padStart(2, '0'))?.let { year ->
                    if (year in 2018..2040) buildValidDate(year, m, d) else null
                }
                if (dmyDate != null) return dmyDate to false

                val mm = digits.substring(0, 2).toIntOrNull() ?: return null
                val yyyy = digits.substring(2, 6).toIntOrNull() ?: return null
                if (mm in 1..12 && yyyy in MIN_YEAR..MAX_YEAR) {
                    resolveMonthYear(yyyy, mm, preferEndOfMonth)?.let { it to true }
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun resolveDayMonthIndian(first: Int, second: Int): Triple<Int, Int, Boolean>? {
        return when {
            first in 1..31 && second in 1..12 -> {
                // Indian DD/MM default; mark ambiguous if both <= 12 and unequal
                Triple(first, second, first <= 12 && second <= 12 && first != second)
            }
            first in 1..12 && second in 13..31 -> {
                // Unambiguously MM/DD (occasional imported packaging)
                Triple(second, first, false)
            }
            else -> null
        }
    }

    private fun resolveMonthYear(year: Int, month: Int, preferEndOfMonth: Boolean): LocalDate? {
        if (year !in MIN_YEAR..MAX_YEAR || month !in 1..12) return null
        return try {
            val ym = YearMonth.of(year, month)
            if (preferEndOfMonth) ym.atEndOfMonth() else ym.atDay(1)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildValidDate(year: Int, month: Int, day: Int): LocalDate? {
        if (year !in MIN_YEAR..MAX_YEAR || month !in 1..12 || day !in 1..31) return null
        return try {
            LocalDate.of(year, month, day)
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeYear(raw: String): Int? {
        val value = raw.toIntOrNull() ?: return null
        val full = when (raw.length) {
            4 -> value
            2 -> 2000 + value
            else -> return null
        }
        return if (full in MIN_YEAR..MAX_YEAR) full else null
    }

    private fun parseMonthName(raw: String): Int? =
        MONTH_MAP[raw.trim().uppercase().replace(".", "")]
}
