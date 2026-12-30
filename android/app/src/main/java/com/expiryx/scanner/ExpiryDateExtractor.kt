package com.expiryx.scanner

import java.time.LocalDate
import kotlin.math.abs

/**
 * Extracts and strictly separates Expiry dates (EXP, EX, USE BY, BEST BEFORE, etc.),
 * Manufacturing / Packing dates (MFG, MFD, PKD, PKG, DOM, etc.), shelf-life computed
 * expiry dates, and Batch/Lot numbers from OCR lines.
 *
 * CRITICAL GUARANTEE:
 * A date labeled MFG / MFD / PKD / PACKED / DOM / PROD is NEVER assigned to [expiryDate].
 * Unlabeled dates are never silently assumed to be expiry dates without explicit user confirmation.
 */
object ExpiryDateExtractor {

    private data class LabelHit(
        val role: DateLabelRole,
        val label: String,
        val startIndex: Int,
        val endIndex: Int
    )

    private val EXPIRY_LABEL_REGEX = Regex(
        "(?<![A-Za-z0-9])(" +
            "BEST\\s*BEFORE\\s*END|" +
            "BEST\\s*BEFORE\\s*DATE|" +
            "BEST\\s*BEFORE|" +
            "EXPIRY\\s*DATE|" +
            "EXPIRY\\s*DT\\.?|" +
            "EXP\\.?\\s*DATE|" +
            "EXP\\.?\\s*DT\\.?|" +
            "USE\\s*BEFORE|" +
            "USE\\s*BY\\s*DATE|" +
            "USE\\s*BY|" +
            "CONSUME\\s*BEFORE|" +
            "CONSUME\\s*BY|" +
            "VALID\\s*UP\\s*TO|" +
            "VALID\\s*UPTO|" +
            "VALID\\s*TILL|" +
            "EXPIRES?\\s*ON|" +
            "EXPIRES?|" +
            "EXPIRY|" +
            "B\\.?B\\.?D\\.?|" +
            "B\\.?B\\.?|" +
            "B\\.?E\\.?|" +
            "EXP\\.?|" +
            "EX\\.?" +
            ")(?=[\\s:.,/\\-=]|\\d|$)",
        RegexOption.IGNORE_CASE
    )

    private val MFG_LABEL_REGEX = Regex(
        "(?<![A-Za-z0-9])(" +
            "DATE\\s*OF\\s*MANUFACTUR(?:E|ING)|" +
            "DATE\\s*OF\\s*PACKAG(?:E|ING)|" +
            "DATE\\s*OF\\s*PACKING|" +
            "MANUFACTURING\\s*DATE|" +
            "MANUFACTURED\\s*ON|" +
            "MANUFACTURED|" +
            "PRODUCTION\\s*DATE|" +
            "PACKAGING\\s*DATE|" +
            "PACKING\\s*DATE|" +
            "PACKED\\s*DATE|" +
            "PACKED\\s*ON|" +
            "MFG\\.?\\s*DATE|" +
            "MFG\\.?\\s*DT\\.?|" +
            "MFD\\.?\\s*DATE|" +
            "MFD\\.?\\s*DT\\.?|" +
            "PKD\\.?\\s*DATE|" +
            "PKD\\.?\\s*DT\\.?|" +
            "PKG\\.?\\s*DATE|" +
            "PROD\\.?\\s*DATE|" +
            "D\\.?O\\.?M\\.?|" +
            "D\\.?O\\.?P\\.?|" +
            "MFG\\.?|" +
            "MFD\\.?|" +
            "PKD\\.?|" +
            "PKG\\.?|" +
            "PACKED|" +
            "PROD\\.?" +
            ")(?=[\\s:.,/\\-=]|\\d|$)",
        RegexOption.IGNORE_CASE
    )

    private val PAIRED_HEADER_REGEX = Regex(
        "(MFG|MFD|PKD)\\.?\\s*[/&\\-]\\s*(EXP|EX|BB|BBD|USE\\s*BY)\\.?",
        RegexOption.IGNORE_CASE
    )

    private val BATCH_LABEL_REGEX = Regex(
        "(?<![A-Za-z0-9])(?:BATCH\\s*NO\\.?|B\\.?\\s*NO\\.?|BATCH\\.?|LOT\\s*NO\\.?|L\\.?\\s*NO\\.?|LOT\\.?|B/N)\\s*[:.\\-]?\\s*([A-Z0-9][A-Z0-9\\-/]{2,20})(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE
    )

    data class DateExtractionSummary(
        val expiryCandidate: ExtractedDateCandidate? = null,
        val mfgCandidate: ExtractedDateCandidate? = null,
        val batchNumber: String? = null,
        val unlabeledCandidates: List<ExtractedDateCandidate> = emptyList(),
        val allCandidates: List<ExtractedDateCandidate> = emptyList(),
        val dateConflictWarning: String? = null,
        val isAlreadyExpired: Boolean = false,
        val needsExpiryLabelConfirmation: Boolean = false,
        val warnings: List<String> = emptyList()
    )

    fun extract(
        lines: List<OcrLine>,
        today: LocalDate = LocalDate.now()
    ): DateExtractionSummary {
        val sortedLines = sortLinesReadingOrder(lines)
        val candidates = mutableListOf<ExtractedDateCandidate>()
        var shelfLife: ShelfLifeDuration? = null
        var batchNumber: String? = null
        val consumedLineIndices = mutableSetOf<Int>()

        // Track standalone label lines for label-above-value and 2-column table layouts
        for (i in sortedLines.indices) {
            val line = sortedLines[i]
            val text = line.text.trim()
            if (text.isEmpty()) continue

            if (shelfLife == null) {
                shelfLife = IndianDateParser.parseShelfLifeDuration(text)
            }
            if (batchNumber == null) {
                batchNumber = extractBatchNumber(text)
            }

            // 1. Paired header e.g. "MFG/EXP: 01/26 12/27" or line below "MFG/EXP"
            val pairedMatch = PAIRED_HEADER_REGEX.find(text)
            if (pairedMatch != null) {
                val after = text.substring(pairedMatch.range.last + 1)
                val sameLineDates = IndianDateParser.parseAllDates(after, preferEndOfMonth = true, allowCompactDigits = true)
                if (sameLineDates.size >= 2) {
                    val mfgDates = IndianDateParser.parseAllDates(after, preferEndOfMonth = false, allowCompactDigits = true)
                    candidates.add(
                        ExtractedDateCandidate(
                            date = mfgDates[0].date,
                            rawToken = mfgDates[0].rawText,
                            role = DateLabelRole.MANUFACTURING,
                            sourceLabel = pairedMatch.groupValues[1].uppercase(),
                            confidence = ExtractionConfidence.HIGH,
                            isMonthYearOnly = mfgDates[0].isMonthYearOnly
                        )
                    )
                    candidates.add(
                        ExtractedDateCandidate(
                            date = sameLineDates[1].date,
                            rawToken = sameLineDates[1].rawText,
                            role = DateLabelRole.EXPIRY,
                            sourceLabel = pairedMatch.groupValues[2].uppercase(),
                            confidence = ExtractionConfidence.HIGH,
                            isMonthYearOnly = sameLineDates[1].isMonthYearOnly
                        )
                    )
                    consumedLineIndices.add(i)
                    continue
                } else if (i + 1 < sortedLines.size) {
                    val nextText = sortedLines[i + 1].text.trim()
                    val nextDatesExp = IndianDateParser.parseAllDates(nextText, preferEndOfMonth = true, allowCompactDigits = true)
                    val nextDatesMfg = IndianDateParser.parseAllDates(nextText, preferEndOfMonth = false, allowCompactDigits = true)
                    if (nextDatesExp.size >= 2) {
                        candidates.add(
                            ExtractedDateCandidate(
                                date = nextDatesMfg[0].date,
                                rawToken = nextDatesMfg[0].rawText,
                                role = DateLabelRole.MANUFACTURING,
                                sourceLabel = pairedMatch.groupValues[1].uppercase(),
                                confidence = ExtractionConfidence.MEDIUM,
                                isMonthYearOnly = nextDatesMfg[0].isMonthYearOnly
                            )
                        )
                        candidates.add(
                            ExtractedDateCandidate(
                                date = nextDatesExp[1].date,
                                rawToken = nextDatesExp[1].rawText,
                                role = DateLabelRole.EXPIRY,
                                sourceLabel = pairedMatch.groupValues[2].uppercase(),
                                confidence = ExtractionConfidence.MEDIUM,
                                isMonthYearOnly = nextDatesExp[1].isMonthYearOnly
                            )
                        )
                        consumedLineIndices.add(i)
                        consumedLineIndices.add(i + 1)
                        continue
                    }
                }
            }

            // 2. Find all MFG & EXP labels on the current line (supports multi-label lines like "MFG 01/26 EXP 12/27")
            val labelHits = findLabelHits(text)
            if (labelHits.isNotEmpty()) {
                var matchedAnyInlineDate = false
                for (hIdx in labelHits.indices) {
                    val hit = labelHits[hIdx]
                    val spanEnd = if (hIdx + 1 < labelHits.size) labelHits[hIdx + 1].startIndex else text.length
                    val spanText = text.substring(hit.endIndex, spanEnd)

                    val isExp = hit.role == DateLabelRole.EXPIRY
                    val datesInSpan = IndianDateParser.parseAllDates(
                        spanText,
                        preferEndOfMonth = isExp,
                        allowCompactDigits = true
                    )
                    if (datesInSpan.isNotEmpty()) {
                        val firstDate = datesInSpan.first()
                        // Skip false match when "BEST BEFORE 6 MONTHS" hits a random number — already rejected by parser
                        candidates.add(
                            ExtractedDateCandidate(
                                date = firstDate.date,
                                rawToken = firstDate.rawText,
                                role = hit.role,
                                sourceLabel = hit.label.uppercase().replace(Regex("\\s+"), " "),
                                confidence = if (firstDate.isAmbiguousOrder) ExtractionConfidence.MEDIUM else ExtractionConfidence.HIGH,
                                isMonthYearOnly = firstDate.isMonthYearOnly
                            )
                        )
                        matchedAnyInlineDate = true
                    } else if (hIdx == labelHits.lastIndex && i + 1 < sortedLines.size && !consumedLineIndices.contains(i + 1)) {
                        // Look at the next line directly below (common dot-matrix stacked print)
                        val nextLine = sortedLines[i + 1]
                        val nextLabels = findLabelHits(nextLine.text)
                        if (nextLabels.isEmpty()) {
                            val nextDates = IndianDateParser.parseAllDates(
                                nextLine.text,
                                preferEndOfMonth = isExp,
                                allowCompactDigits = true
                            )
                            if (nextDates.size == 1 && isHorizontallyAligned(line, nextLine)) {
                                val nextDate = nextDates.first()
                                candidates.add(
                                    ExtractedDateCandidate(
                                        date = nextDate.date,
                                        rawToken = nextDate.rawText,
                                        role = hit.role,
                                        sourceLabel = hit.label.uppercase().replace(Regex("\\s+"), " "),
                                        confidence = ExtractionConfidence.MEDIUM,
                                        isMonthYearOnly = nextDate.isMonthYearOnly
                                    )
                                )
                                consumedLineIndices.add(i + 1)
                                matchedAnyInlineDate = true
                            }
                        }
                    }
                }
                if (matchedAnyInlineDate) {
                    consumedLineIndices.add(i)
                }
                continue
            }
        }

        // 3. Spatial 2-column / table lookup for standalone label lines whose dates live on a nearby row
        for (i in sortedLines.indices) {
            if (consumedLineIndices.contains(i)) continue
            val labelLine = sortedLines[i]
            val hits = findLabelHits(labelLine.text)
            if (hits.size != 1) continue
            val hit = hits.first()
            val isExp = hit.role == DateLabelRole.EXPIRY

            // Look within the next 3 lines for a horizontally aligned date line
            for (j in (i + 1) until minOf(i + 4, sortedLines.size)) {
                if (consumedLineIndices.contains(j)) continue
                val targetLine = sortedLines[j]
                if (findLabelHits(targetLine.text).isNotEmpty()) continue
                val dates = IndianDateParser.parseAllDates(
                    targetLine.text,
                    preferEndOfMonth = isExp,
                    allowCompactDigits = true
                )
                if (dates.size == 1 && isHorizontallyAligned(labelLine, targetLine)) {
                    candidates.add(
                        ExtractedDateCandidate(
                            date = dates.first().date,
                            rawToken = dates.first().rawText,
                            role = hit.role,
                            sourceLabel = hit.label.uppercase().replace(Regex("\\s+"), " "),
                            confidence = ExtractionConfidence.MEDIUM,
                            isMonthYearOnly = dates.first().isMonthYearOnly
                        )
                    )
                    consumedLineIndices.add(i)
                    consumedLineIndices.add(j)
                    break
                }
            }
        }

        // 4. Collect any remaining unlabeled dates (NEVER auto-promote to expiry!)
        val alreadyFoundDates = candidates.map { it.date to it.role }.toSet()
        for (i in sortedLines.indices) {
            if (consumedLineIndices.contains(i)) continue
            val line = sortedLines[i]
            val unlabeledDates = IndianDateParser.parseAllDates(
                line.text,
                preferEndOfMonth = true,
                allowCompactDigits = false
            )
            for (d in unlabeledDates) {
                // Skip dates identical to already classified MFG or EXP dates
                if (candidates.any { it.date == d.date }) continue
                if (!alreadyFoundDates.contains(d.date to DateLabelRole.UNLABELED)) {
                    candidates.add(
                        ExtractedDateCandidate(
                            date = d.date,
                            rawToken = d.rawText,
                            role = DateLabelRole.UNLABELED,
                            sourceLabel = null,
                            confidence = ExtractionConfidence.LOW,
                            isMonthYearOnly = d.isMonthYearOnly
                        )
                    )
                }
            }
        }

        // Select best MFG and best EXP strictly within their respective roles
        val mfgCandidate = candidates
            .filter { it.role == DateLabelRole.MANUFACTURING }
            .sortedWith(
                compareByDescending<ExtractedDateCandidate> { confidenceRank(it.confidence) }
                    .thenBy { it.date }
            )
            .firstOrNull()

        var expCandidate = candidates
            .filter { it.role == DateLabelRole.EXPIRY }
            .sortedWith(
                compareByDescending<ExtractedDateCandidate> { confidenceRank(it.confidence) }
                    .thenByDescending { it.date }
            )
            .firstOrNull()

        val warnings = mutableListOf<String>()

        // 5. Compute expiry from FSSAI shelf-life phrase ("BEST BEFORE 6 MONTHS FROM PACKAGING")
        // ONLY when no explicit EXP date was detected AND a valid MFG/PKD date exists.
        if (expCandidate == null && mfgCandidate != null && shelfLife != null) {
            val computed = shelfLife.applyTo(mfgCandidate.date)
            if (computed.isAfter(mfgCandidate.date)) {
                expCandidate = ExtractedDateCandidate(
                    date = computed,
                    rawToken = shelfLife.rawText,
                    role = DateLabelRole.EXPIRY,
                    sourceLabel = "Computed: ${shelfLife.displayLabel()} from ${mfgCandidate.sourceLabel ?: "MFG"}",
                    confidence = ExtractionConfidence.MEDIUM,
                    isMonthYearOnly = mfgCandidate.isMonthYearOnly,
                    isComputedFromShelfLife = true
                )
                candidates.add(expCandidate)
                warnings.add("Expiry computed as ${shelfLife.displayLabel()} after ${mfgCandidate.sourceLabel ?: "MFG"} (${mfgCandidate.date}). Please verify on packaging.")
            }
        }

        // 6. Cross-validation rules (never silently swap MFG and EXP!)
        var dateConflictWarning: String? = null
        if (expCandidate != null && mfgCandidate != null && expCandidate.date.isBefore(mfgCandidate.date)) {
            dateConflictWarning = "Extracted expiry (${expCandidate.date}) is earlier than manufacturing date (${mfgCandidate.date}). Please verify and correct both dates."
            warnings.add(dateConflictWarning)
            expCandidate = expCandidate.copy(confidence = ExtractionConfidence.LOW)
        }

        if (expCandidate != null && expCandidate.date.isAfter(today.plusYears(15))) {
            warnings.add("Expiry date (${expCandidate.date}) is more than 15 years away. Please double-check.")
            expCandidate = expCandidate.copy(confidence = ExtractionConfidence.LOW)
        }

        val isAlreadyExpired = expCandidate != null && expCandidate.date.isBefore(today)
        if (isAlreadyExpired) {
            warnings.add("Detected expiry date (${expCandidate!!.date}) is in the past.")
        }

        val unlabeled = candidates.filter { it.role == DateLabelRole.UNLABELED }
        val needsConfirmation = expCandidate == null && (unlabeled.isNotEmpty() || mfgCandidate != null)
        if (expCandidate == null && mfgCandidate != null) {
            warnings.add("Only manufacturing/packing date (${mfgCandidate.date}) was detected. It was NOT used as the expiry date.")
        } else if (expCandidate == null && unlabeled.isNotEmpty()) {
            warnings.add("Found date(s) without an EXP/USE BY/BEST BEFORE label. Please confirm which date is the expiry date.")
        }

        return DateExtractionSummary(
            expiryCandidate = expCandidate,
            mfgCandidate = mfgCandidate,
            batchNumber = batchNumber,
            unlabeledCandidates = unlabeled,
            allCandidates = candidates.distinctBy { Triple(it.date, it.role, it.rawToken) },
            dateConflictWarning = dateConflictWarning,
            isAlreadyExpired = isAlreadyExpired,
            needsExpiryLabelConfirmation = needsConfirmation,
            warnings = warnings
        )
    }

    private fun extractBatchNumber(line: String): String? {
        val m = BATCH_LABEL_REGEX.find(line) ?: return null
        val value = m.groupValues[1].trim().trimEnd('.', ',', ';')
        // Reject obvious non-batch words or pure short digits
        if (value.length < 3) return null
        val upper = value.uppercase()
        if (upper in setOf("DATE", "EXP", "MFG", "MRP", "INR", "NET", "QTY", "FOR")) return null
        return upper
    }

    private fun findLabelHits(text: String): List<LabelHit> {
        val rawHits = mutableListOf<LabelHit>()

        for (m in EXPIRY_LABEL_REGEX.findAll(text)) {
            val matched = m.value.trim()
            // Avoid matching "EX" inside words like "EXTRA", "EXPORT", "EXCELLENT" (already guarded by lookahead)
            // and avoid "BE" inside standalone prose unless followed by separator/digit
            if (matched.equals("B.E", ignoreCase = true) || matched.equals("BE", ignoreCase = true)) {
                val after = text.getOrNull(m.range.last + 1)
                if (after == null || (!after.isDigit() && after !in listOf(':', '.', '-', '/', ' '))) continue
            }
            // Skip "BEST BEFORE X MONTHS" if no concrete date follows on this segment — handled by shelf-life parser
            rawHits.add(LabelHit(DateLabelRole.EXPIRY, matched, m.range.first, m.range.last + 1))
        }

        for (m in MFG_LABEL_REGEX.findAll(text)) {
            rawHits.add(LabelHit(DateLabelRole.MANUFACTURING, m.value.trim(), m.range.first, m.range.last + 1))
        }

        // Deduplicate overlapping matches, keeping the longest match at each region
        val sorted = rawHits.sortedWith(
            compareBy<LabelHit> { it.startIndex }.thenByDescending { it.endIndex - it.startIndex }
        )
        val merged = mutableListOf<LabelHit>()
        for (hit in sorted) {
            if (merged.none { hit.startIndex < it.endIndex && hit.endIndex > it.startIndex }) {
                merged.add(hit)
            }
        }
        return merged.sortedBy { it.startIndex }
    }

    private fun isHorizontallyAligned(labelLine: OcrLine, valueLine: OcrLine): Boolean {
        // When bounding boxes are absent (e.g., plain text unit tests), assume stacked alignment is valid
        if (labelLine.width == 0f || valueLine.width == 0f) return true
        val maxOverlapTolerance = maxOf(labelLine.width, valueLine.width) * 0.8f
        val horizontalOverlap = minOf(labelLine.right, valueLine.right) - maxOf(labelLine.left, valueLine.left)
        return horizontalOverlap > -maxOverlapTolerance * 0.25f ||
            abs(labelLine.centerX - valueLine.centerX) <= maxOverlapTolerance
    }

    private fun sortLinesReadingOrder(lines: List<OcrLine>): List<OcrLine> {
        val hasBounds = lines.any { it.bottom > 0f || it.right > 0f }
        if (!hasBounds) return lines
        return lines.sortedWith { a, b ->
            val avgHeight = ((a.height + b.height) / 2f).coerceAtLeast(16f)
            if (abs(a.centerY - b.centerY) <= avgHeight * 0.55f) {
                a.left.compareTo(b.left)
            } else {
                a.centerY.compareTo(b.centerY)
            }
        }
    }

    private fun confidenceRank(c: ExtractionConfidence): Int = when (c) {
        ExtractionConfidence.HIGH -> 3
        ExtractionConfidence.MEDIUM -> 2
        ExtractionConfidence.LOW -> 1
        ExtractionConfidence.NONE -> 0
    }
}
