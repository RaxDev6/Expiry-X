package com.expiryx.scanner

/**
 * Prevents jittery duplicate scans and spurious single-frame 1D barcode misreads
 * during live CameraX frame streaming.
 */
class DuplicateScanGuard(
    private val required1DConfirmations: Int = 2,
    private val cooldownMillis: Long = 2_500L
) {
    private var lastCandidateValue: String? = null
    private var consecutiveHits: Int = 0
    private var lastEmittedValue: String? = null
    private var lastEmittedAtMillis: Long = 0L

    @Synchronized
    fun shouldAcceptBarcode(
        result: BarcodeResult,
        nowMillis: Long = System.currentTimeMillis(),
        isStillImage: Boolean = false
    ): Boolean {
        val key = result.gs1Gtin ?: result.normalizedValue
        if (key.isBlank()) return false

        // Suppress rapid repeat emission of the exact same barcode
        if (!isStillImage && key == lastEmittedValue && (nowMillis - lastEmittedAtMillis) < cooldownMillis) {
            return false
        }

        // Still/gallery images and 2D codes (with built-in Reed-Solomon ECC) accept immediately
        if (isStillImage || !BarcodeValidator.is1DFormat(result.format)) {
            lastEmittedValue = key
            lastEmittedAtMillis = nowMillis
            lastCandidateValue = key
            consecutiveHits = required1DConfirmations
            return true
        }

        // 1D barcodes require consecutive matching frames to guard against motion blur misreads
        if (key == lastCandidateValue) {
            consecutiveHits++
        } else {
            lastCandidateValue = key
            consecutiveHits = 1
        }

        if (consecutiveHits >= required1DConfirmations) {
            lastEmittedValue = key
            lastEmittedAtMillis = nowMillis
            return true
        }
        return false
    }

    @Synchronized
    fun reset() {
        lastCandidateValue = null
        consecutiveHits = 0
        lastEmittedValue = null
        lastEmittedAtMillis = 0L
    }
}
