package com.expiryx.scanner

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Pure Kotlin product label parser combining:
 * - Expiry / Manufacturing / Packing / Batch extraction via [ExpiryDateExtractor]
 * - Indian MRP extraction (MRP, M.R.P., ₹, Rs., INR)
 * - Prominent product name & brand heuristics based on OCR bounding-box height & noise filtering
 */
object LabelTextExtractor {

    private val MRP_LABEL_REGEX = Regex(
        "(?:M\\.?\\s*R\\.?\\s*P\\.?|MAX(?:IMUM)?\\s*RETAIL\\s*PRICE|SALE\\s*PRICE)\\s*(?:\\([^)]*\\))?\\s*[:\\-]?\\s*(?:RS\\.?|INR|₹|F)?\\s*(\\d{1,6}(?:[.,]\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val CURRENCY_MRP_REGEX = Regex(
        "(?:₹|INR|RS\\.)\\s*(\\d{1,6}(?:[.,]\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val NET_QUANTITY_REGEX = Regex(
        "(?:(?:NET\\s*(?:WT\\.?|WEIGHT|QTY\\.?|QUANTITY|VOL\\.?|VOLUME|CONTENTS?)\\s*[:\\-]?)\\s*)?" +
            "(?<![A-Za-z0-9.])(\\d{1,5}(?:\\.\\d{1,2})?)\\s*" +
            "(kg|kgs|g|gm|gms|grams?|mg|ml|l|ltr|ltrs|litres?|liters?|pcs|pieces?|pack|packs|sachets?|tabs?|tablets?|caps?|capsules?)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CATEGORY_KEYWORDS: Map<String, List<String>> = mapOf(
        "Medicines" to listOf(
            "tablet", "tablets", "capsule", "capsules", "syrup", "paracetamol", "ibuprofen",
            "ointment", "vitamin", "supplement", "antacid", "cough", "medicine", "rx",
            "crocin", "dolo", "combiflam", "strepsils", "eno", "vicks", "cipla", "mankind"
        ),
        "Beverages" to listOf(
            "milk", "juice", "tea", "coffee", "water", "soda", "cola", "drink", "beverage",
            "lassi", "buttermilk", "shake", "nectar", "tropicana", "frooti", "maaza", "pepsi",
            "sprite", "nescafe", "horlicks", "bournvita", "complan", "yakult"
        ),
        "Cosmetics" to listOf(
            "serum", "lipstick", "foundation", "mascara", "eyeliner", "moisturizer", "sunscreen",
            "cream", "lotion", "toner", "cleanser", "makeup", "skincare", "lakme", "loreal",
            "garnier", "ponds", "nivea"
        ),
        "Personal care" to listOf(
            "shampoo", "conditioner", "soap", "toothpaste", "toothbrush", "deodorant", "handwash",
            "face wash", "body wash", "sanitizer", "colgate", "pepsodent", "dettol", "lifebuoy",
            "dove", "lux", "vaseline"
        ),
        "Household" to listOf(
            "detergent", "dishwash", "cleaner", "bleach", "disinfectant", "fabric softener",
            "floor cleaner", "glass cleaner", "sponge", "toilet cleaner", "mosquito", "surface"
        ),
        "Food" to listOf(
            "biscuit", "biscuits", "bread", "butter", "cheese", "paneer", "curd", "yogurt",
            "noodles", "pasta", "rice", "flour", "atta", "oil", "ghee", "salt", "sugar", "spice",
            "masala", "sauce", "ketchup", "jam", "honey", "chocolate", "chips", "snack", "namkeen",
            "cereal", "oats", "dal", "maggi", "parle", "britannia", "aashirvaad", "haldiram",
            "kissan", "knorr", "cadbury", "amul", "mdh", "everest", "fortune", "saffola"
        )
    )

    private val NOISE_LINE_REGEX = Regex(
        "\\b(?:MRP|M\\.?R\\.?P|MAX\\s*RETAIL|INCL\\.?\\s*OF|ALL\\s*TAXES|MFG|MFD|PKD|PKG|EXP|EXPIRY|USE\\s*BY|BEST\\s*BEFORE|" +
            "BATCH|B\\.?NO|LOT|FSSAI|LIC\\.?\\s*NO|LICENSE|NET\\s*WT|NET\\s*WEIGHT|NET\\s*QTY|VOLUME|INGREDIENTS|" +
            "NUTRITION|ENERGY|PROTEIN|CARBOHYDRATE|SUGAR|SODIUM|FAT|STORE\\s*IN|KEEP\\s*AWAY|KEEP\\s*OUT|CUSTOMER\\s*CARE|" +
            "TOLL\\s*FREE|CONSUMER|FEEDBACK|EMAIL|WWW\\.|HTTP|\\.COM|\\.IN|ADDRESS|PLOT\\s*NO|SECTOR|PIN\\s*\\d|" +
            "PVT\\.?\\s*LTD|PRIVATE\\s*LIMITED|LTD\\.?|MANUFACTURED\\s*BY|MARKETED\\s*BY|PACKED\\s*BY|DISTRIBUTED\\s*BY|" +
            "COUNTRY\\s*OF\\s*ORIGIN|INDIA|VEG|NON-VEG|CONTAINS|ALLERGEN|PER\\s*100|PER\\s*SERVING|SERVING\\s*SIZE|" +
            "DOSAGE|COMPOSITION|SCHEDULE\\s*[HG]|WARNING|CAUTION|RX|USP|₹|RS\\.|INR)\\b",
        RegexOption.IGNORE_CASE
    )

    // Common Indian grocery, dairy, beverage, personal care, and pharma brands (hint only — unknown brands still work!)
    private val KNOWN_INDIAN_BRANDS = listOf(
        "AMUL", "MOTHER DAIRY", "NANDINI", "BRITANNIA", "PARLE", "SUNFEAST", "ITC", "AASHIRVAAD",
        "NESTLE", "MAGGI", "KITKAT", "NESCAFE", "CADBURY", "DAIRY MILK", "TATA", "TATA SALT",
        "DABUR", "HIMALAYA", "PATANJALI", "COLGATE", "PEPSODENT", "DETTOL", "LIFEBUOY", "DOVE",
        "LUX", "POND'S", "PONDS", "GARNIER", "NIVEA", "VASELINE", "LAKME", "LOREAL", "L'OREAL",
        "HALDIRAM'S", "HALDIRAMS", "BIKANO", "BIKAJI", "LAY'S", "LAYS", "KURKURE", "BINGO",
        "TROPICANA", "REAL", "FROOTI", "MAAZA", "COCA-COLA", "PEPSI", "SPRITE", "THUMS UP",
        "HORLICKS", "BOURNVITA", "COMPLAN", "FORTUNE", "SAFFOLA", "SUNDROP", "MDH", "EVEREST",
        "KISSAN", "KNORR", "CHING'S", "CHINGS", "MTR", "ID FRESH", "EPIGAMIA", "YAKULT",
        "CIPLA", "SUN PHARMA", "DR REDDY", "MANKIND", "GLENMARK", "LUPIN", "ZYLUS", "ZYDUS",
        "ABBOTT", "PFIZER", "GSK", "CROCIN", "DOLO", "COMBIFLAM", "VICKS", "STREPSILS", "ENO"
    )

    fun extract(
        lines: List<OcrLine>,
        today: LocalDate = LocalDate.now()
    ): LabelExtractionResult {
        val cleanedLines = lines
            .map { it.copy(text = it.text.trim().replace(Regex("\\s+"), " ")) }
            .filter { it.text.isNotEmpty() }

        if (cleanedLines.isEmpty()) {
            return LabelExtractionResult()
        }

        val rawText = cleanedLines.joinToString("\n") { it.text }
        val dateSummary = ExpiryDateExtractor.extract(cleanedLines, today)
        val (mrp, mrpConf) = extractMrp(cleanedLines)
        val (brand, brandConf, productName, nameConf) = extractBrandAndName(cleanedLines)
        val netQty = extractNetQuantity(cleanedLines)
        val (suggestedCat, catConf) = inferCategory(productName, brand, rawText)
        val bestBeforeDate = dateSummary.allCandidates.firstOrNull {
            it.role == DateLabelRole.EXPIRY &&
                it.sourceLabel?.contains("BEST", ignoreCase = true) == true
        }?.date
        val hasAmbiguous = dateSummary.unlabeledCandidates.isNotEmpty() ||
            dateSummary.expiryCandidate?.confidence == ExtractionConfidence.MEDIUM &&
            dateSummary.warnings.any { it.contains("confirm", ignoreCase = true) }

        val overallScore = (
            0.45f * confidenceScore(dateSummary.expiryCandidate?.confidence ?: ExtractionConfidence.NONE) +
                0.20f * confidenceScore(nameConf) +
                0.15f * confidenceScore(brandConf) +
                0.10f * confidenceScore(dateSummary.mfgCandidate?.confidence ?: ExtractionConfidence.NONE) +
                0.10f * confidenceScore(catConf)
            ).coerceIn(0f, 1f)

        return LabelExtractionResult(
            productName = productName,
            productNameConfidence = nameConf,
            brand = brand,
            brandConfidence = brandConf,
            mrp = mrp,
            mrpConfidence = mrpConf,
            manufacturingDate = dateSummary.mfgCandidate?.date,
            manufacturingDateSource = dateSummary.mfgCandidate?.sourceLabel,
            manufacturingConfidence = dateSummary.mfgCandidate?.confidence ?: ExtractionConfidence.NONE,
            expiryDate = dateSummary.expiryCandidate?.date,
            expiryDateSource = dateSummary.expiryCandidate?.sourceLabel,
            expiryConfidence = dateSummary.expiryCandidate?.confidence ?: ExtractionConfidence.NONE,
            batchNumber = dateSummary.batchNumber,
            netQuantity = netQty?.first,
            netQuantityValue = netQty?.second,
            netQuantityUnit = netQty?.third,
            suggestedCategory = suggestedCat,
            suggestedCategoryConfidence = catConf,
            bestBeforeDate = bestBeforeDate,
            isExpiryComputedFromShelfLife = dateSummary.expiryCandidate?.isComputedFromShelfLife == true,
            dateConflictWarning = dateSummary.dateConflictWarning,
            isAlreadyExpired = dateSummary.isAlreadyExpired,
            hasAmbiguousDates = hasAmbiguous,
            overallConfidenceScore = overallScore,
            needsExpiryLabelConfirmation = dateSummary.needsExpiryLabelConfirmation,
            unlabeledDateCandidates = dateSummary.unlabeledCandidates,
            allDateCandidates = dateSummary.allCandidates,
            warnings = dateSummary.warnings,
            rawText = rawText
        )
    }

    private fun confidenceScore(c: ExtractionConfidence): Float = when (c) {
        ExtractionConfidence.HIGH -> 0.92f
        ExtractionConfidence.MEDIUM -> 0.68f
        ExtractionConfidence.LOW -> 0.38f
        ExtractionConfidence.NONE -> 0f
    }

    fun extractNetQuantity(lines: List<OcrLine>): Triple<String, String, String>? {
        val unitMap = mapOf(
            "g" to "g", "gm" to "g", "gms" to "g", "gram" to "g", "grams" to "g",
            "kg" to "kg", "kgs" to "kg", "mg" to "mg", "ml" to "ml",
            "l" to "L", "ltr" to "L", "ltrs" to "L", "litre" to "L", "litres" to "L", "liter" to "L", "liters" to "L",
            "pcs" to "pcs", "piece" to "pcs", "pieces" to "pcs",
            "pack" to "pack", "packs" to "pack",
            "sachet" to "sachet", "sachets" to "sachet",
            "tab" to "tablet", "tabs" to "tablet", "tablet" to "tablet", "tablets" to "tablet",
            "cap" to "capsule", "caps" to "capsule", "capsule" to "capsule", "capsules" to "capsule"
        )
        val ordered = lines.sortedBy { line ->
            if (Regex("NET\\s*(WT|WEIGHT|QTY|QUANTITY|VOL|CONTENT)", RegexOption.IGNORE_CASE).containsMatchIn(line.text)) 0 else 1
        }
        for (line in ordered) {
            val match = NET_QUANTITY_REGEX.find(line.text) ?: continue
            val valueStr = match.groupValues[1]
            val value = try { BigDecimal(valueStr) } catch (_: Exception) { continue }
            if (value <= BigDecimal.ZERO || value > BigDecimal("100000")) continue
            val unit = unitMap[match.groupValues[2].lowercase()] ?: match.groupValues[2].lowercase()
            return Triple("$valueStr $unit", valueStr, unit)
        }
        return null
    }

    fun inferCategory(
        productName: String?,
        brand: String?,
        rawText: String
    ): Pair<String?, ExtractionConfidence> {
        val corpus = listOfNotNull(productName, brand, rawText).joinToString(" ").lowercase()
        if (corpus.isBlank()) return null to ExtractionConfidence.NONE
        var bestCategory: String? = null
        var bestHits = 0
        for ((catName, keywords) in CATEGORY_KEYWORDS) {
            val hits = keywords.count { kw ->
                Regex("(?<![a-z0-9])${Regex.escape(kw)}(?![a-z0-9])").containsMatchIn(corpus)
            }
            if (hits > bestHits) {
                bestHits = hits
                bestCategory = catName
            }
        }
        return when {
            bestCategory == null -> null to ExtractionConfidence.NONE
            bestHits >= 2 -> bestCategory to ExtractionConfidence.MEDIUM
            else -> bestCategory to ExtractionConfidence.LOW
        }
    }

    fun extractMrp(lines: List<OcrLine>): Pair<String?, ExtractionConfidence> {
        // First pass: explicit MRP / MAX RETAIL PRICE labels
        for (line in lines) {
            val match = MRP_LABEL_REGEX.find(line.text) ?: continue
            val normalized = normalizePrice(match.groupValues[1]) ?: continue
            // Reject values that look like years (e.g. 2025/2026) only if line has EXP/MFG and no Rs/₹
            if (line.text.contains(Regex("\\b(EXP|MFG|PKD|MFD)\\b", RegexOption.IGNORE_CASE)) &&
                !line.text.contains(Regex("(₹|RS\\.|INR)", RegexOption.IGNORE_CASE))
            ) {
                continue
            }
            return normalized to ExtractionConfidence.HIGH
        }

        // Second pass: currency symbol ₹ / Rs. / INR (avoid "per g", "per ml", "save ₹")
        for (line in lines) {
            if (line.text.contains(Regex("\\b(SAVE|OFF|DISCOUNT|CASHBACK|WIN|FREE)\\b", RegexOption.IGNORE_CASE))) {
                continue
            }
            val match = CURRENCY_MRP_REGEX.find(line.text) ?: continue
            val normalized = normalizePrice(match.groupValues[1]) ?: continue
            return normalized to ExtractionConfidence.MEDIUM
        }

        return null to ExtractionConfidence.NONE
    }

    private fun normalizePrice(raw: String): String? {
        val cleaned = raw.replace(",", ".").trim()
        val value = try {
            BigDecimal(cleaned)
        } catch (_: Exception) {
            return null
        }
        if (value <= BigDecimal.ZERO || value > BigDecimal("500000")) return null
        return value.setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }

    private data class BrandNameResult(
        val brand: String?,
        val brandConfidence: ExtractionConfidence,
        val productName: String?,
        val nameConfidence: ExtractionConfidence
    )

    private fun extractBrandAndName(lines: List<OcrLine>): BrandNameResult {
        val candidateLines = lines.filter { isLikelyTitleLine(it.text) }
        if (candidateLines.isEmpty()) {
            return BrandNameResult(null, ExtractionConfidence.NONE, null, ExtractionConfidence.NONE)
        }

        // Detect known Indian brand match first
        var detectedBrand: String? = null
        var brandConf = ExtractionConfidence.NONE
        var brandLineText: String? = null

        val upperFull = candidateLines.joinToString("\n") { it.text.uppercase() }
        for (known in KNOWN_INDIAN_BRANDS) {
            val regex = Regex("(?<![A-Z0-9])${Regex.escape(known)}(?![A-Z0-9])")
            if (regex.containsMatchIn(upperFull)) {
                detectedBrand = known.split(" ").joinToString(" ") { w ->
                    w.lowercase().replaceFirstChar { it.uppercase() }
                }
                brandConf = ExtractionConfidence.HIGH
                brandLineText = candidateLines.firstOrNull {
                    regex.containsMatchIn(it.text.uppercase())
                }?.text
                break
            }
        }

        // Score candidate lines by visual height (if bounds exist) and clean title characteristics
        val hasBounds = candidateLines.any { it.height > 0f }
        val maxHeight = if (hasBounds) candidateLines.maxOf { it.height }.coerceAtLeast(1f) else 1f
        val minTop = if (hasBounds) candidateLines.minOf { it.top } else 0f
        val maxBottom = if (hasBounds) candidateLines.maxOf { it.bottom }.coerceAtLeast(minTop + 1f) else 1f
        val spanY = (maxBottom - minTop).coerceAtLeast(1f)

        val scored = candidateLines.mapIndexed { idx, line ->
            val heightScore = if (hasBounds) (line.height / maxHeight) * 50f else (1f - idx * 0.08f).coerceAtLeast(0.1f) * 35f
            val positionScore = if (hasBounds) (1f - ((line.top - minTop) / spanY)).coerceIn(0f, 1f) * 20f else 10f
            val lengthScore = when (line.text.length) {
                in 4..32 -> 20f
                in 3..45 -> 12f
                else -> 4f
            }
            val letterRatio = line.text.count { it.isLetter() }.toFloat() / line.text.length.coerceAtLeast(1)
            val cleanScore = letterRatio * 15f
            val isSameAsKnownBrand = brandLineText != null && line.text.equals(brandLineText, ignoreCase = true)
            val penalty = if (isSameAsKnownBrand) -25f else 0f
            line to (heightScore + positionScore + lengthScore + cleanScore + penalty)
        }.sortedByDescending { it.second }

        val bestNameLine = scored.firstOrNull()?.first?.text
        val nameConf = when {
            bestNameLine == null -> ExtractionConfidence.NONE
            hasBounds && scored.first().second >= 65f -> ExtractionConfidence.MEDIUM
            else -> ExtractionConfidence.LOW
        }

        // Fallback brand guess: if no known brand matched, check if second-best prominent short line differs from name
        if (detectedBrand == null && bestNameLine != null && scored.size >= 2) {
            val topLine = scored[0].first
            val secondLine = scored[1].first
            val shortCandidate = listOf(topLine, secondLine)
                .firstOrNull { it.text != bestNameLine && it.text.split(" ").size <= 2 && it.text.length in 3..18 }
            if (shortCandidate != null) {
                detectedBrand = shortCandidate.text
                brandConf = ExtractionConfidence.LOW
            }
        }

        val cleanedProductName = bestNameLine?.take(120)
        return BrandNameResult(
            brand = detectedBrand?.take(80),
            brandConfidence = brandConf,
            productName = cleanedProductName,
            nameConfidence = if (cleanedProductName != null) nameConf else ExtractionConfidence.NONE
        )
    }

    private fun isLikelyTitleLine(text: String): Boolean {
        if (text.length < 3 || text.length > 60) return false
        if (NOISE_LINE_REGEX.containsMatchIn(text)) return false
        // Reject lines that are mostly digits/punctuation (barcodes, phone numbers, dates)
        val letterCount = text.count { it.isLetter() }
        val digitCount = text.count { it.isDigit() }
        if (letterCount < 3) return false
        if (digitCount > letterCount) return false
        // Reject bare weight/volume tags like "500 g", "1L", "250ml"
        if (Regex("^\\d+(\\.\\d+)?\\s*(g|gm|gms|kg|ml|l|ltr|pcs|tab|tabs|caps|units?)$", RegexOption.IGNORE_CASE).matches(text)) {
            return false
        }
        return true
    }
}
