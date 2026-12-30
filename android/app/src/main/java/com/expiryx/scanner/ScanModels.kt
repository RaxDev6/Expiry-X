package com.expiryx.scanner

import java.time.LocalDate

enum class ScanTargetMode {
    CONSUMER,
    SELLER_INVENTORY,
    SELLER_BATCH
}

enum class ScannerCaptureMode {
    AUTO,
    BARCODE,
    LABEL
}

enum class ExtractionConfidence {
    HIGH,
    MEDIUM,
    LOW,
    NONE
}

enum class DateLabelRole {
    EXPIRY,
    MANUFACTURING,
    UNLABELED
}

data class OcrLine(
    val text: String,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class BarcodeResult(
    val rawValue: String,
    val normalizedValue: String,
    val format: Int,
    val formatLabel: String,
    val isChecksumValid: Boolean = true,
    val gs1Gtin: String? = null,
    val gs1ExpiryDate: LocalDate? = null,
    val gs1ManufacturingDate: LocalDate? = null,
    val gs1BatchNumber: String? = null
)

data class ExtractedDateCandidate(
    val date: LocalDate,
    val rawToken: String,
    val role: DateLabelRole,
    val sourceLabel: String?,
    val confidence: ExtractionConfidence,
    val isMonthYearOnly: Boolean = false,
    val isComputedFromShelfLife: Boolean = false
)

data class LabelExtractionResult(
    val productName: String? = null,
    val productNameConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val brand: String? = null,
    val brandConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val mrp: String? = null,
    val mrpConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val manufacturingDate: LocalDate? = null,
    val manufacturingDateSource: String? = null,
    val manufacturingConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val expiryDate: LocalDate? = null,
    val expiryDateSource: String? = null,
    val expiryConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val batchNumber: String? = null,
    val netQuantity: String? = null,
    val netQuantityValue: String? = null,
    val netQuantityUnit: String? = null,
    val suggestedCategory: String? = null,
    val suggestedCategoryConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val bestBeforeDate: LocalDate? = null,
    val isExpiryComputedFromShelfLife: Boolean = false,
    val dateConflictWarning: String? = null,
    val isAlreadyExpired: Boolean = false,
    val hasAmbiguousDates: Boolean = false,
    val overallConfidenceScore: Float = 0f,
    val needsExpiryLabelConfirmation: Boolean = false,
    val unlabeledDateCandidates: List<ExtractedDateCandidate> = emptyList(),
    val allDateCandidates: List<ExtractedDateCandidate> = emptyList(),
    val warnings: List<String> = emptyList(),
    val rawText: String = ""
)

data class ScanSessionResult(
    val targetMode: ScanTargetMode,
    val barcode: BarcodeResult? = null,
    val label: LabelExtractionResult? = null,
    val capturedImagePath: String? = null,
    val existingInventoryId: String? = null,
    val scannedAtMillis: Long = System.currentTimeMillis()
) {
    val effectiveBarcode: String?
        get() = barcode?.gs1Gtin?.takeIf { it.isNotBlank() } ?: barcode?.normalizedValue?.takeIf { it.isNotBlank() }

    val effectiveExpiryDate: LocalDate?
        get() = barcode?.gs1ExpiryDate ?: label?.expiryDate

    val effectiveManufacturingDate: LocalDate?
        get() = barcode?.gs1ManufacturingDate ?: label?.manufacturingDate

    val effectiveBatchNumber: String?
        get() = barcode?.gs1BatchNumber?.takeIf { it.isNotBlank() } ?: label?.batchNumber?.takeIf { it.isNotBlank() }
}

data class DuplicateWarning(
    val isHardConflict: Boolean = false,
    val existingId: String? = null,
    val existingName: String? = null,
    val existingExpiryDate: String? = null,
    val existingQuantity: String? = null,
    val existingBatches: List<String> = emptyList(),
    val message: String,
    val source: String = "server" // server | local_cache | seller_inventory
)
