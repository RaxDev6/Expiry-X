package com.expiryx.scanner

import java.time.LocalDate

object BarcodeValidator {
    // ML Kit format integer constants duplicated as safe literals for pure JVM unit testing.
    const val FORMAT_CODE_128 = 1
    const val FORMAT_CODE_39 = 2
    const val FORMAT_DATA_MATRIX = 16
    const val FORMAT_EAN_13 = 32
    const val FORMAT_EAN_8 = 64
    const val FORMAT_ITF = 128
    const val FORMAT_QR_CODE = 256
    const val FORMAT_UPC_A = 512
    const val FORMAT_UPC_E = 1024

    private const val GS = '\u001D'

    fun formatLabel(format: Int): String = when (format) {
        FORMAT_EAN_13 -> "EAN-13"
        FORMAT_EAN_8 -> "EAN-8"
        FORMAT_UPC_A -> "UPC-A"
        FORMAT_UPC_E -> "UPC-E"
        FORMAT_QR_CODE -> "QR"
        FORMAT_DATA_MATRIX -> "DataMatrix"
        FORMAT_CODE_128 -> "Code 128"
        FORMAT_CODE_39 -> "Code 39"
        FORMAT_ITF -> "ITF"
        else -> "Barcode"
    }

    fun is1DFormat(format: Int): Boolean = when (format) {
        FORMAT_EAN_13,
        FORMAT_EAN_8,
        FORMAT_UPC_A,
        FORMAT_UPC_E,
        FORMAT_CODE_128,
        FORMAT_CODE_39,
        FORMAT_ITF -> true
        else -> false
    }

    fun normalize(raw: String): String =
        raw.trim().replace(Regex("\\s+"), "")

    fun isValidEan13(code: String): Boolean {
        if (code.length != 13 || !code.all { it.isDigit() }) return false
        return verifyGs1CheckDigit(code)
    }

    fun isValidEan8(code: String): Boolean {
        if (code.length != 8 || !code.all { it.isDigit() }) return false
        return verifyGs1CheckDigit(code)
    }

    fun isValidUpcA(code: String): Boolean {
        if (code.length != 12 || !code.all { it.isDigit() }) return false
        return verifyGs1CheckDigit(code)
    }

    fun isValidUpcE(code: String): Boolean {
        if (code.length != 8 || !code.all { it.isDigit() }) return false
        val first = code[0]
        return first == '0' || first == '1'
    }

    private fun verifyGs1CheckDigit(digits: String): Boolean {
        val len = digits.length
        var sum = 0
        for (i in 0 until len - 1) {
            val d = digits[i] - '0'
            val posFromRight = (len - 1) - i
            val weight = if (posFromRight % 2 == 1) 3 else 1
            sum += d * weight
        }
        val expected = (10 - (sum % 10)) % 10
        return expected == (digits[len - 1] - '0')
    }

    fun validateChecksum(normalized: String, format: Int): Boolean = when (format) {
        FORMAT_EAN_13 -> isValidEan13(normalized)
        FORMAT_EAN_8 -> isValidEan8(normalized)
        FORMAT_UPC_A -> isValidUpcA(normalized)
        FORMAT_UPC_E -> isValidUpcE(normalized)
        else -> normalized.isNotEmpty()
    }

    fun isAcceptableScan(raw: String, format: Int): Boolean {
        val clean = normalize(raw)
        if (clean.isEmpty()) return false
        return when (format) {
            FORMAT_EAN_13 -> isValidEan13(clean)
            FORMAT_EAN_8 -> isValidEan8(clean)
            FORMAT_UPC_A -> isValidUpcA(clean)
            FORMAT_UPC_E -> isValidUpcE(clean)
            FORMAT_ITF -> clean.length >= 6 && clean.all { it.isDigit() }
            FORMAT_CODE_39, FORMAT_CODE_128 -> clean.length >= 3
            FORMAT_QR_CODE, FORMAT_DATA_MATRIX -> clean.length >= 2
            else -> clean.length >= 4
        }
    }

    /**
     * Parses a raw ML Kit barcode string into a structured [BarcodeResult],
     * including optional GS1 Application Identifiers commonly used on Indian
     * pharmaceutical and FMCG packaging:
     * - (01) GTIN-14
     * - (17) Expiry date (YYMMDD; DD=00 means last day of month)
     * - (11) Production date (YYMMDD; DD=00 means first day of month)
     * - (10) Batch / lot number
     */
    fun parseBarcode(rawValue: String, format: Int): BarcodeResult {
        val trimmed = rawValue.trim()
        val normalized = normalize(trimmed.replace(GS.toString(), ""))
        val gs1 = parseGs1(trimmed)
        val valid = if (gs1.gtin != null) {
            true
        } else {
            validateChecksum(normalized, format)
        }
        return BarcodeResult(
            rawValue = trimmed,
            normalizedValue = normalized,
            format = format,
            formatLabel = formatLabel(format),
            isChecksumValid = valid,
            gs1Gtin = gs1.gtin,
            gs1ExpiryDate = gs1.expiryDate,
            gs1ManufacturingDate = gs1.manufacturingDate,
            gs1BatchNumber = gs1.batchNumber
        )
    }

    private data class Gs1Fields(
        val gtin: String? = null,
        val expiryDate: LocalDate? = null,
        val manufacturingDate: LocalDate? = null,
        val batchNumber: String? = null
    )

    private fun parseGs1(raw: String): Gs1Fields {
        if (!raw.contains("(01)") && !raw.contains("(17)") && !raw.startsWith("01") && !raw.contains(GS)) {
            return Gs1Fields()
        }

        // Case 1: Human-readable parenthesized GS1 AIs e.g. (01)08901234567890(17)270831(10)B123
        if (raw.contains(Regex("\\(\\d{2}\\)"))) {
            val aiRegex = Regex("\\((\\d{2})\\)([^()]+)")
            var gtin: String? = null
            var exp: LocalDate? = null
            var mfg: LocalDate? = null
            var batch: String? = null
            for (match in aiRegex.findAll(raw)) {
                val ai = match.groupValues[1]
                val value = match.groupValues[2].trim().replace(GS.toString(), "")
                when (ai) {
                    "01" -> if (value.length == 14 && value.all { it.isDigit() }) gtin = normalizeGtin14(value)
                    "17" -> exp = parseGs1Date(value, endOfMonthIfZero = true)
                    "11" -> mfg = parseGs1Date(value, endOfMonthIfZero = false)
                    "10" -> if (value.isNotEmpty()) batch = value.take(40)
                }
            }
            if (gtin != null || exp != null || mfg != null || batch != null) {
                return Gs1Fields(gtin, exp, mfg, batch)
            }
        }

        // Case 2: Raw GS1-128 / DataMatrix element string (fixed-length AIs + GS separator for variable)
        val clean = raw.removePrefix("]d2").removePrefix("]C1").removePrefix("]Q3").trim()
        var idx = 0
        var gtin: String? = null
        var exp: LocalDate? = null
        var mfg: LocalDate? = null
        var batch: String? = null

        var parsedAny = false
        while (idx + 2 <= clean.length) {
            if (clean[idx] == GS) {
                idx++
                continue
            }
            val ai = clean.substring(idx, idx + 2)
            when (ai) {
                "01" -> {
                    if (idx + 16 <= clean.length) {
                        val v = clean.substring(idx + 2, idx + 16)
                        if (v.all { it.isDigit() } && verifyGs1CheckDigit(v)) {
                            gtin = normalizeGtin14(v)
                            idx += 16
                            parsedAny = true
                        } else return Gs1Fields()
                    } else break
                }
                "17" -> {
                    if (idx + 8 <= clean.length) {
                        val v = clean.substring(idx + 2, idx + 8)
                        val parsed = parseGs1Date(v, endOfMonthIfZero = true)
                        if (parsed != null) {
                            exp = parsed
                            idx += 8
                            parsedAny = true
                        } else break
                    } else break
                }
                "11", "13" -> {
                    if (idx + 8 <= clean.length) {
                        val v = clean.substring(idx + 2, idx + 8)
                        val parsed = parseGs1Date(v, endOfMonthIfZero = false)
                        if (parsed != null) {
                            mfg = parsed
                            idx += 8
                            parsedAny = true
                        } else break
                    } else break
                }
                "10" -> {
                    val end = clean.indexOf(GS, idx + 2).let { if (it == -1) clean.length else it }
                    val v = clean.substring(idx + 2, end).trim()
                    if (v.isNotEmpty()) {
                        batch = v.take(40)
                        parsedAny = true
                    }
                    idx = end + 1
                }
                else -> break
            }
        }
        return if (parsedAny) Gs1Fields(gtin, exp, mfg, batch) else Gs1Fields()
    }

    private fun normalizeGtin14(gtin14: String): String =
        if (gtin14.startsWith("0") && gtin14.length == 14) gtin14.substring(1) else gtin14

    private fun parseGs1Date(yymmdd: String, endOfMonthIfZero: Boolean): LocalDate? {
        if (yymmdd.length != 6 || !yymmdd.all { it.isDigit() }) return null
        val yy = yymmdd.substring(0, 2).toIntOrNull() ?: return null
        val mm = yymmdd.substring(2, 4).toIntOrNull() ?: return null
        val dd = yymmdd.substring(4, 6).toIntOrNull() ?: return null
        val year = 2000 + yy
        if (mm !in 1..12) return null
        return try {
            val base = LocalDate.of(year, mm, 1)
            val day = if (dd == 0) {
                if (endOfMonthIfZero) base.lengthOfMonth() else 1
            } else {
                dd
            }
            if (day !in 1..base.lengthOfMonth()) null else LocalDate.of(year, mm, day)
        } catch (_: Exception) {
            null
        }
    }
}
