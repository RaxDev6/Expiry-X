package com.expiryx.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LiveFrameOutput(
    val barcode: BarcodeResult? = null,
    val label: LabelExtractionResult? = null,
    val rawBarcodeCount: Int = 0
)

/**
 * Free, offline-first, bundled ML Kit vision processor:
 * - Barcode Scanning (`com.google.mlkit:barcode-scanning`, bundled)
 * - Text Recognition v2 (`com.google.mlkit:text-recognition`, bundled)
 *
 * Designed for real Android devices:
 * - Zero-copy InputImage.fromMediaImage for live CameraX frames
 * - Atomic processing gate prevents frame queue pile-up
 * - Throttled live OCR avoids overheating and battery drain
 * - EXIF-aware downsampling for high-MP gallery images
 */
class ExpiryXImageProcessor(
    private val ocrIntervalMillis: Long = 550L
) : Closeable {

    private val barcodeScanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_ITF
            )
            .build()
    )

    private val textRecognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val isBusy = AtomicBoolean(false)
    private val lastOcrTimestamp = AtomicLong(0L)
    private val isClosed = AtomicBoolean(false)

    @OptIn(ExperimentalGetImage::class)
    fun analyzeLiveFrame(
        imageProxy: ImageProxy,
        captureMode: ScannerCaptureMode,
        onResult: (LiveFrameOutput) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        if (isClosed.get()) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val inputImage = try {
            InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        } catch (t: Throwable) {
            isBusy.set(false)
            imageProxy.close()
            onError(t)
            return
        }

        val now = System.currentTimeMillis()
        val shouldRunBarcode = captureMode == ScannerCaptureMode.AUTO || captureMode == ScannerCaptureMode.BARCODE
        val shouldRunOcr = (captureMode == ScannerCaptureMode.AUTO || captureMode == ScannerCaptureMode.LABEL) &&
            (now - lastOcrTimestamp.get() >= ocrIntervalMillis)

        when {
            shouldRunBarcode && shouldRunOcr -> {
                lastOcrTimestamp.set(now)
                var barcodeOut: BarcodeResult? = null
                var barcodeCount = 0
                var labelOut: LabelExtractionResult? = null
                val pending = AtomicInteger(2)

                fun finishOne() {
                    if (pending.decrementAndGet() == 0) {
                        isBusy.set(false)
                        imageProxy.close()
                        if (barcodeOut != null || labelOut != null) {
                            onResult(LiveFrameOutput(barcodeOut, labelOut, barcodeCount))
                        }
                    }
                }

                barcodeScanner.process(inputImage)
                    .addOnSuccessListener { barcodes ->
                        barcodeCount = barcodes.size
                        barcodeOut = selectBestBarcode(barcodes)
                    }
                    .addOnFailureListener { onError(it) }
                    .addOnCompleteListener { finishOne() }

                textRecognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val lines = visionText.toOcrLines()
                        if (lines.isNotEmpty()) {
                            labelOut = LabelTextExtractor.extract(lines)
                        }
                    }
                    .addOnFailureListener { onError(it) }
                    .addOnCompleteListener { finishOne() }
            }

            shouldRunBarcode -> {
                barcodeScanner.process(inputImage)
                    .addOnSuccessListener { barcodes ->
                        val best = selectBestBarcode(barcodes)
                        if (best != null) {
                            onResult(LiveFrameOutput(barcode = best, rawBarcodeCount = barcodes.size))
                        }
                    }
                    .addOnFailureListener { onError(it) }
                    .addOnCompleteListener {
                        isBusy.set(false)
                        imageProxy.close()
                    }
            }

            shouldRunOcr -> {
                lastOcrTimestamp.set(now)
                textRecognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val lines = visionText.toOcrLines()
                        if (lines.isNotEmpty()) {
                            onResult(LiveFrameOutput(label = LabelTextExtractor.extract(lines)))
                        }
                    }
                    .addOnFailureListener { onError(it) }
                    .addOnCompleteListener {
                        isBusy.set(false)
                        imageProxy.close()
                    }
            }

            else -> {
                isBusy.set(false)
                imageProxy.close()
            }
        }
    }

    suspend fun processGalleryImage(
        context: Context,
        uri: Uri,
        targetMode: ScanTargetMode
    ): ScanSessionResult = withContext(Dispatchers.IO) {
        val bitmap = decodeSampledBitmap(context, uri, maxDimension = 1920)
            ?: throw IllegalStateException("Unable to decode selected image. Please try another photo.")
        try {
            val savedPath = savePreviewThumbnail(context, bitmap)
            processBitmapInternal(bitmap, targetMode, savedPath)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun processCapturedImageProxy(
        context: Context,
        imageProxy: ImageProxy,
        targetMode: ScanTargetMode
    ): ScanSessionResult = withContext(Dispatchers.IO) {
        try {
            val bitmap = imageProxy.toRotatedBitmap(maxDimension = 1920)
            try {
                val savedPath = savePreviewThumbnail(context, bitmap)
                processBitmapInternal(bitmap, targetMode, savedPath)
            } finally {
                bitmap.recycle()
            }
        } finally {
            imageProxy.close()
        }
    }

    private suspend fun processBitmapInternal(
        bitmap: Bitmap,
        targetMode: ScanTargetMode,
        previewPath: String?
    ): ScanSessionResult {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val barcodes = try {
            barcodeScanner.process(inputImage).awaitTask()
        } catch (_: Exception) {
            emptyList()
        }
        val visionText = try {
            textRecognizer.process(inputImage).awaitTask()
        } catch (_: Exception) {
            null
        }
        val bestBarcode = selectBestBarcode(barcodes)
        val ocrLines = visionText?.toOcrLines().orEmpty()
        val labelResult = if (ocrLines.isNotEmpty()) LabelTextExtractor.extract(ocrLines) else null

        return ScanSessionResult(
            targetMode = targetMode,
            barcode = bestBarcode,
            label = labelResult,
            capturedImagePath = previewPath
        )
    }

    private fun selectBestBarcode(barcodes: List<Barcode>): BarcodeResult? {
        if (barcodes.isEmpty()) return null
        val parsed = barcodes.mapNotNull { bc ->
            val raw = bc.rawValue?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!BarcodeValidator.isAcceptableScan(raw, bc.format)) return@mapNotNull null
            BarcodeValidator.parseBarcode(raw, bc.format)
        }
        if (parsed.isEmpty()) return null
        // Prioritize GS1 barcodes containing expiry dates, then valid EAN/UPC product codes, then others
        return parsed.sortedWith(
            compareByDescending<BarcodeResult> { it.gs1ExpiryDate != null }
                .thenByDescending { it.isChecksumValid }
                .thenByDescending {
                    it.format in setOf(
                        BarcodeValidator.FORMAT_EAN_13,
                        BarcodeValidator.FORMAT_EAN_8,
                        BarcodeValidator.FORMAT_UPC_A,
                        BarcodeValidator.FORMAT_UPC_E,
                        BarcodeValidator.FORMAT_DATA_MATRIX
                    )
                }
        ).firstOrNull()
    }

    private fun Text.toOcrLines(): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        for (block in textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                out.add(
                    OcrLine(
                        text = line.text,
                        left = box?.left?.toFloat() ?: 0f,
                        top = box?.top?.toFloat() ?: 0f,
                        right = box?.right?.toFloat() ?: 0f,
                        bottom = box?.bottom?.toFloat() ?: 0f
                    )
                )
            }
        }
        return out
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDimension || boundsOpts.outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotationDegrees = readExifRotation(context, uri)
        return if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            if (rotated != rawBitmap) rawBitmap.recycle()
            rotated
        } else {
            rawBitmap
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Float {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }
    }

    private fun ImageProxy.toRotatedBitmap(maxDimension: Int): Bitmap {
        val rawBitmap = this.toBitmap()
        val rotation = this.imageInfo.rotationDegrees.toFloat()
        val scale = (maxDimension.toFloat() / maxOf(rawBitmap.width, rawBitmap.height).coerceAtLeast(1))
            .coerceAtMost(1f)
        if (rotation == 0f && scale >= 0.99f) return rawBitmap

        val matrix = Matrix().apply {
            if (scale < 0.99f) postScale(scale, scale)
            if (rotation != 0f) postRotate(rotation)
        }
        val transformed = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (transformed != rawBitmap) rawBitmap.recycle()
        return transformed
    }

    private fun savePreviewThumbnail(context: Context, bitmap: Bitmap): String? {
        return try {
            val dir = File(context.cacheDir, "scan_previews").apply { mkdirs() }
            // Keep cache tidy — remove previews older than 1 hour
            val cutoff = System.currentTimeMillis() - 3_600_000L
            dir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoff) file.delete()
            }
            val scale = (960f / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)).coerceAtMost(1f)
            val thumb = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            val outFile = File(dir, "scan_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                thumb.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            if (thumb !== bitmap) thumb.recycle()
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    override fun close() {
        if (isClosed.compareAndSet(false, true)) {
            try {
                barcodeScanner.close()
            } catch (_: Exception) {
            }
            try {
                textRecognizer.close()
            } catch (_: Exception) {
            }
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { error ->
        if (cont.isActive) cont.resumeWithException(error)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
