package com.expiryx.ui.scanner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.expiryx.scanner.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Full-screen, offline-first ExpiryX camera scanner using:
 * - CameraX (live preview, tap-to-focus, pinch-to-zoom, torch, ImageCapture)
 * - Bundled ML Kit Barcode Scanning (EAN-13, EAN-8, UPC, QR, DataMatrix, Code128/39, ITF)
 * - Bundled ML Kit Text Recognition v2 (Indian dates, EXP/MFG/PKD, MRP, Name/Brand, Batch)
 * - Gallery import via Android Photo Picker (zero storage permissions needed)
 */
@Composable
fun ExpiryXScannerScreen(
    targetMode: ScanTargetMode,
    existingInventoryId: String? = null,
    onScanReady: (ScanSessionResult) -> Unit,
    onEnterManually: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedPermanently by remember { mutableStateOf(false) }

    var captureMode by remember { mutableStateOf(ScannerCaptureMode.AUTO) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var isZoomed2x by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRetryTrigger by remember { mutableIntStateOf(0) }
    var isProcessingStill by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var focusRingPosition by remember { mutableStateOf<Offset?>(null) }

    // Accumulated live session detections (merges barcode + label OCR across frames)
    var detectedBarcode by remember { mutableStateOf<BarcodeResult?>(null) }
    var detectedLabel by remember { mutableStateOf<LabelExtractionResult?>(null) }
    var hasNavigated by remember { mutableStateOf(false) }

    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var activeCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var activeImageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val imageProcessor = remember { ExpiryXImageProcessor(ocrIntervalMillis = 550L) }
    val duplicateGuard = remember { DuplicateScanGuard(required1DConfirmations = 2, cooldownMillis = 2_500L) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val currentCaptureMode by rememberUpdatedState(captureMode)

    // Dispose camera, ML Kit models, and executor cleanly
    DisposableEffect(Unit) {
        onDispose {
            try {
                activeCamera?.cameraControl?.enableTorch(false)
            } catch (_: Exception) {
            }
            try {
                activeCameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
            imageProcessor.close()
            analysisExecutor.shutdown()
        }
    }

    // Re-check camera permission when returning from system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                hasCameraPermission = granted
                if (granted) permissionDeniedPermanently = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Turn off focus ring after brief animation
    LaunchedEffect(focusRingPosition) {
        if (focusRingPosition != null) {
            delay(850)
            focusRingPosition = null
        }
    }

    fun finishWithResult(result: ScanSessionResult) {
        if (hasNavigated) return
        hasNavigated = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        try {
            activeCamera?.cameraControl?.enableTorch(false)
        } catch (_: Exception) {
        }
        onScanReady(result.copy(existingInventoryId = existingInventoryId))
    }

    fun mergeLabel(incoming: LabelExtractionResult) {
        val prev = detectedLabel
        if (prev == null) {
            val hasUseful = incoming.expiryDate != null ||
                incoming.manufacturingDate != null ||
                incoming.mrp != null ||
                incoming.batchNumber != null
            if (hasUseful) {
                detectedLabel = incoming
            }
            return
        }

        // Keep highest-confidence extracted fields across frames
        fun pickBetter(
            oldConf: ExtractionConfidence,
            newConf: ExtractionConfidence
        ): Boolean = newConf.ordinal < oldConf.ordinal // HIGH=0, MEDIUM=1, LOW=2, NONE=3

        val nextExpiry = if (incoming.expiryDate != null &&
            (prev.expiryDate == null || pickBetter(prev.expiryConfidence, incoming.expiryConfidence))
        ) incoming else prev

        val nextMfg = if (incoming.manufacturingDate != null &&
            (prev.manufacturingDate == null || pickBetter(prev.manufacturingConfidence, incoming.manufacturingConfidence))
        ) incoming else prev

        val nextMrp = if (incoming.mrp != null &&
            (prev.mrp == null || pickBetter(prev.mrpConfidence, incoming.mrpConfidence))
        ) incoming else prev

        val nextName = if (!incoming.productName.isNullOrBlank() &&
            (prev.productName.isNullOrBlank() || pickBetter(prev.productNameConfidence, incoming.productNameConfidence))
        ) incoming else prev

        val nextBrand = if (!incoming.brand.isNullOrBlank() &&
            (prev.brand.isNullOrBlank() || pickBetter(prev.brandConfidence, incoming.brandConfidence))
        ) incoming else prev

        detectedLabel = prev.copy(
            productName = nextName.productName,
            productNameConfidence = nextName.productNameConfidence,
            brand = nextBrand.brand,
            brandConfidence = nextBrand.brandConfidence,
            mrp = nextMrp.mrp,
            mrpConfidence = nextMrp.mrpConfidence,
            manufacturingDate = nextMfg.manufacturingDate,
            manufacturingDateSource = nextMfg.manufacturingDateSource,
            manufacturingConfidence = nextMfg.manufacturingConfidence,
            expiryDate = nextExpiry.expiryDate,
            expiryDateSource = nextExpiry.expiryDateSource,
            expiryConfidence = nextExpiry.expiryConfidence,
            batchNumber = prev.batchNumber ?: incoming.batchNumber,
            netQuantity = prev.netQuantity ?: incoming.netQuantity,
            netQuantityValue = prev.netQuantityValue ?: incoming.netQuantityValue,
            netQuantityUnit = prev.netQuantityUnit ?: incoming.netQuantityUnit,
            suggestedCategory = if (incoming.suggestedCategory != null &&
                (prev.suggestedCategory == null || pickBetter(prev.suggestedCategoryConfidence, incoming.suggestedCategoryConfidence))
            ) incoming.suggestedCategory else prev.suggestedCategory,
            suggestedCategoryConfidence = if (incoming.suggestedCategory != null &&
                (prev.suggestedCategory == null || pickBetter(prev.suggestedCategoryConfidence, incoming.suggestedCategoryConfidence))
            ) incoming.suggestedCategoryConfidence else prev.suggestedCategoryConfidence,
            bestBeforeDate = prev.bestBeforeDate ?: incoming.bestBeforeDate,
            isExpiryComputedFromShelfLife = nextExpiry.isExpiryComputedFromShelfLife,
            dateConflictWarning = nextExpiry.dateConflictWarning ?: incoming.dateConflictWarning,
            isAlreadyExpired = nextExpiry.isAlreadyExpired,
            hasAmbiguousDates = nextExpiry.hasAmbiguousDates || incoming.hasAmbiguousDates,
            overallConfidenceScore = maxOf(prev.overallConfidenceScore, incoming.overallConfidenceScore),
            needsExpiryLabelConfirmation = nextExpiry.needsExpiryLabelConfirmation,
            unlabeledDateCandidates = (prev.unlabeledDateCandidates + incoming.unlabeledDateCandidates)
                .distinctBy { it.date },
            allDateCandidates = (prev.allDateCandidates + incoming.allDateCandidates)
                .distinctBy { Triple(it.date, it.role, it.rawToken) },
            warnings = (prev.warnings + incoming.warnings).distinct(),
            rawText = if (incoming.rawText.length > prev.rawText.length) incoming.rawText else prev.rawText
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            val activity = context as? Activity
            permissionDeniedPermanently = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isProcessingStill = true
                statusBanner = "Reading barcode & product label..."
                try {
                    val result = imageProcessor.processGalleryImage(context, uri, targetMode)
                    if (result.barcode == null && result.label == null) {
                        statusBanner = "No barcode or readable label found. Try a clearer, well-lit photo."
                    } else {
                        finishWithResult(result)
                    }
                } catch (e: Exception) {
                    statusBanner = e.message ?: "Failed to read selected photo."
                } finally {
                    isProcessingStill = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun triggerStillCapture() {
        val imageCapture = activeImageCapture ?: run {
            statusBanner = "Camera is still initializing..."
            return
        }
        if (isProcessingStill) return
        isProcessingStill = true
        statusBanner = "Capturing high-detail label..."

        imageCapture.takePicture(
            analysisExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    scope.launch {
                        try {
                            val stillResult = imageProcessor.processCapturedImageProxy(
                                context,
                                image,
                                targetMode
                            )
                            val mergedBarcode = stillResult.barcode ?: detectedBarcode
                            stillResult.label?.let { mergeLabel(it) }
                            val mergedLabel = detectedLabel ?: stillResult.label

                            if (mergedBarcode == null && mergedLabel == null) {
                                statusBanner = "Could not read text or barcode. Move closer or turn on flashlight."
                            } else {
                                finishWithResult(
                                    ScanSessionResult(
                                        targetMode = targetMode,
                                        barcode = mergedBarcode,
                                        label = mergedLabel,
                                        capturedImagePath = stillResult.capturedImagePath
                                    )
                                )
                            }
                        } catch (e: Exception) {
                            statusBanner = e.message ?: "Failed to analyze captured photo."
                        } finally {
                            isProcessingStill = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    scope.launch {
                        imageCaptureErrorMessage(exception)?.let { statusBanner = it }
                        isProcessingStill = false
                    }
                }
            }
        )
    }

    fun toggleTorch() {
        val cam = activeCamera ?: return
        if (!hasFlashUnit) return
        val next = !torchEnabled
        torchEnabled = next
        try {
            cam.cameraControl.enableTorch(next)
        } catch (_: Exception) {
            torchEnabled = false
        }
    }

    fun toggleZoom() {
        val cam = activeCamera ?: return
        val maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
        val nextZoomed = !isZoomed2x
        isZoomed2x = nextZoomed
        val targetRatio = if (nextZoomed) minOf(2.0f, maxZoom) else 1.0f
        cam.cameraControl.setZoomRatio(targetRatio)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when {
            !hasCameraPermission -> {
                ScannerPermissionFallback(
                    permanentlyDenied = permissionDeniedPermanently,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    },
                    onImportGallery = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onEnterManually = onEnterManually,
                    onBack = onBack
                )
            }

            cameraError != null -> {
                ScannerCameraErrorFallback(
                    message = cameraError!!,
                    onRetry = {
                        cameraError = null
                        cameraRetryTrigger++
                    },
                    onImportGallery = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onEnterManually = onEnterManually,
                    onBack = onBack
                )
            }

            else -> {
                // Live CameraX preview
                key(cameraRetryTrigger) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val pv = previewViewRef ?: return@detectTapGestures
                                    val cam = activeCamera ?: return@detectTapGestures
                                    focusRingPosition = offset
                                    try {
                                        val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                            .build()
                                        cam.cameraControl.startFocusAndMetering(action)
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, _, zoomChange, _ ->
                                    val cam = activeCamera ?: return@detectTransformGestures
                                    if (zoomChange != 1f) {
                                        val state = cam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                                        val target = (state.zoomRatio * zoomChange)
                                            .coerceIn(state.minZoomRatio, state.maxZoomRatio)
                                        cam.cameraControl.setZoomRatio(target)
                                        isZoomed2x = target >= 1.7f
                                    }
                                }
                            },
                        factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                            previewViewRef = previewView

                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    activeCameraProvider = cameraProvider
                                    val preview = Preview.Builder()
                                        .build()
                                        .also { it.surfaceProvider = previewView.surfaceProvider }

                                    val resolutionSelector = ResolutionSelector.Builder()
                                        .setResolutionStrategy(
                                            ResolutionStrategy(
                                                Size(1280, 720),
                                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                            )
                                        )
                                        .build()

                                    val imageCapture = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                        .setResolutionSelector(resolutionSelector)
                                        .build()
                                    activeImageCapture = imageCapture

                                    val analysis = ImageAnalysis.Builder()
                                        .setResolutionSelector(resolutionSelector)
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                        .also { imgAnalysis ->
                                            imgAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                                if (hasNavigated || isProcessingStill) {
                                                    imageProxy.close()
                                                    return@setAnalyzer
                                                }
                                                imageProcessor.analyzeLiveFrame(
                                                    imageProxy = imageProxy,
                                                    captureMode = currentCaptureMode,
                                                    onResult = { output ->
                                                        output.barcode?.let { bc ->
                                                            if (duplicateGuard.shouldAcceptBarcode(bc)) {
                                                                val isFirstBarcode = detectedBarcode == null
                                                                detectedBarcode = bc
                                                                if (isFirstBarcode) {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                }
                                                                if (currentCaptureMode == ScannerCaptureMode.BARCODE) {
                                                                    finishWithResult(
                                                                        ScanSessionResult(
                                                                            targetMode = targetMode,
                                                                            barcode = bc,
                                                                            label = detectedLabel
                                                                        )
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        output.label?.let { lbl ->
                                                            val hadExp = detectedLabel?.expiryDate != null
                                                            mergeLabel(lbl)
                                                            if (!hadExp && detectedLabel?.expiryDate != null) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                        }
                                                    },
                                                    onError = {
                                                        // Keep live scanning resilient to transient frame failures
                                                    }
                                                )
                                            }
                                        }

                                    val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                                        CameraSelector.DEFAULT_BACK_CAMERA
                                    } else {
                                        CameraSelector.DEFAULT_FRONT_CAMERA
                                    }

                                    cameraProvider.unbindAll()
                                    val camera = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        preview,
                                        imageCapture,
                                        analysis
                                    )
                                    activeCamera = camera
                                    hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                                    cameraError = null
                                } catch (e: Exception) {
                                    cameraError = e.message ?: "Unable to start camera preview."
                                }
                            }, ContextCompat.getMainExecutor(ctx))

                            previewView
                        }
                    )
                }

                // Animated viewfinder frame overlay
                val hasLock = detectedBarcode != null || detectedLabel?.expiryDate != null
                ScannerViewfinderOverlay(
                    mode = captureMode,
                    isLocked = hasLock,
                    isProcessing = isProcessingStill
                )

                // Tap-to-focus visual ring
                focusRingPosition?.let { pos ->
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset((pos.x - 30.dp.toPx()).roundToInt(), (pos.y - 30.dp.toPx()).roundToInt())
                            }
                            .size(60.dp)
                            .border(2.dp, Color(0xFF5EC2B2), CircleShape)
                    )
                }

                // Top overlay bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScannerCircleIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when (targetMode) {
                                ScanTargetMode.CONSUMER -> "Scan Product"
                                ScanTargetMode.SELLER_INVENTORY -> "Scan Inventory"
                                ScanTargetMode.SELLER_BATCH -> "Scan Batch"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.OfflinePin,
                                    contentDescription = null,
                                    tint = Color(0xFF5EC2B2),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    "On-device · Offline ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScannerCircleIconButton(
                            icon = Icons.Outlined.ZoomIn,
                            contentDescription = "Toggle zoom",
                            isActive = isZoomed2x,
                            onClick = ::toggleZoom
                        )
                        ScannerCircleIconButton(
                            icon = if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                            contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight",
                            isActive = torchEnabled,
                            enabled = hasFlashUnit,
                            onClick = ::toggleTorch
                        )
                    }
                }

                // Guidance hint + Live detected chips + Controls at bottom
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Status / guidance banner
                    val hint = statusBanner ?: when {
                        detectedBarcode != null && detectedLabel?.expiryDate != null ->
                            "Barcode & expiry captured! Tap Review to edit & save."
                        detectedBarcode != null ->
                            "Barcode ready. Flip to expiry date label or tap Review."
                        detectedLabel?.expiryDate != null ->
                            "Expiry detected. Point at barcode or tap Review."
                        captureMode == ScannerCaptureMode.BARCODE ->
                            "Align EAN, UPC, QR, or DataMatrix barcode inside the frame"
                        captureMode == ScannerCaptureMode.LABEL ->
                            "Align EXP, USE BY, BEST BEFORE, MFG or MRP clearly — tap shutter for sharp capture"
                        else ->
                            "Point at barcode or expiry label · tap shutter for crisp dot-matrix text"
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = hint,
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }

                    // Live extracted chips row
                    val chips = buildDetectedChips(detectedBarcode, detectedLabel)
                    AnimatedVisibility(visible = chips.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            items(chips) { chip ->
                                Surface(
                                    color = chip.color.copy(alpha = 0.92f),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = chip.text,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Mode selector pill
                    ScannerModeSelector(
                        selected = captureMode,
                        onSelect = { captureMode = it }
                    )

                    // Action bar: Gallery | Capture Shutter | Review / Manual
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ScannerLabeledAction(
                            icon = Icons.Outlined.PhotoLibrary,
                            label = "Gallery",
                            onClick = {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        )

                        // Shutter button for crisp still capture
                        Box(
                            modifier = Modifier
                                .size(74.dp)
                                .clip(CircleShape)
                                .border(3.dp, Color.White, CircleShape)
                                .padding(5.dp)
                                .clip(CircleShape)
                                .background(if (isProcessingStill) Color(0xFF5EC2B2) else Color.White)
                                .clickable(enabled = !isProcessingStill) { triggerStillCapture() },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isProcessingStill) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.5.dp,
                                    color = Color(0xFF082723)
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.DocumentScanner,
                                    contentDescription = "Capture label",
                                    tint = Color(0xFF111817),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        if (detectedBarcode != null || detectedLabel != null) {
                            ScannerLabeledAction(
                                icon = Icons.Outlined.CheckCircle,
                                label = "Review",
                                highlight = true,
                                onClick = {
                                    finishWithResult(
                                        ScanSessionResult(
                                            targetMode = targetMode,
                                            barcode = detectedBarcode,
                                            label = detectedLabel
                                        )
                                    )
                                }
                            )
                        } else {
                            ScannerLabeledAction(
                                icon = Icons.Outlined.EditNote,
                                label = "Manual",
                                onClick = onEnterManually
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class DetectedChip(val text: String, val color: Color)

private fun buildDetectedChips(
    barcode: BarcodeResult?,
    label: LabelExtractionResult?
): List<DetectedChip> {
    val chips = mutableListOf<DetectedChip>()
    barcode?.let {
        val code = it.gs1Gtin ?: it.normalizedValue
        chips.add(DetectedChip("${it.formatLabel}: $code", Color(0xFF134E4A)))
        it.gs1ExpiryDate?.let { exp ->
            chips.add(DetectedChip("GS1 EXP: $exp", Color(0xFF156B45)))
        }
    }
    label?.expiryDate?.let {
        chips.add(DetectedChip("EXP: $it", Color(0xFF156B45)))
    }
    label?.manufacturingDate?.let {
        chips.add(DetectedChip("MFG: $it", Color(0xFF3F5452)))
    }
    label?.mrp?.let {
        chips.add(DetectedChip("MRP: ₹$it", Color(0xFF7C4D06)))
    }
    label?.batchNumber?.let {
        chips.add(DetectedChip("Batch: $it", Color(0xFF334155)))
    }
    label?.netQuantity?.let {
        chips.add(DetectedChip("Qty: $it", Color(0xFF0F766E)))
    }
    label?.suggestedCategory?.let {
        chips.add(DetectedChip(it, Color(0xFF475569)))
    }
    return chips
}

private fun imageCaptureErrorMessage(exception: ImageCaptureException): String? =
    exception.message ?: "Failed to capture frame. Please try again."

@Composable
private fun ScannerCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isActive: Boolean = false,
    enabled: Boolean = true
) {
    Surface(
        modifier = Modifier.size(42.dp),
        shape = CircleShape,
        color = when {
            isActive -> Color(0xFF5EC2B2)
            else -> Color.Black.copy(alpha = 0.55f)
        },
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.25f else 0.1f)),
        onClick = onClick,
        enabled = enabled
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    !enabled -> Color.White.copy(alpha = 0.35f)
                    isActive -> Color(0xFF082723)
                    else -> Color.White
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ScannerLabeledAction(
    icon: ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            color = if (highlight) Color(0xFF34D399) else Color.Black.copy(alpha = 0.6f),
            border = BorderStroke(1.dp, if (highlight) Color.Transparent else Color.White.copy(alpha = 0.28f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (highlight) Color(0xFF06281E) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun ScannerModeSelector(
    selected: ScannerCaptureMode,
    onSelect: (ScannerCaptureMode) -> Unit
) {
    Surface(
        color = Color.Black.copy(alpha = 0.58f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val items = listOf(
                ScannerCaptureMode.AUTO to "Smart",
                ScannerCaptureMode.BARCODE to "Barcode",
                ScannerCaptureMode.LABEL to "Label OCR"
            )
            items.forEach { (mode, title) ->
                val isSelected = selected == mode
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) Color(0xFF5EC2B2) else Color.Transparent,
                    onClick = { onSelect(mode) }
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) Color(0xFF082723) else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerPermissionFallback(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportGallery: () -> Unit,
    onEnterManually: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1312))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            ScannerCircleIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                onClick = onBack
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(72.dp),
                shape = CircleShape,
                color = Color(0xFF163D38)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = Color(0xFF5EC2B2),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Text(
                text = "Camera access required",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (permanentlyDenied) {
                    "Camera permission was disabled. Enable it in Settings to scan barcodes and expiry labels live, or import a photo from your gallery."
                } else {
                    "Allow camera permission to scan barcodes, MRP, manufacturing, and expiry dates entirely on-device and offline."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF9AA8A6),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = if (permanentlyDenied) onOpenSettings else onRequestPermission,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF5EC2B2),
                    contentColor = Color(0xFF082723)
                )
            ) {
                Text(if (permanentlyDenied) "Open App Settings" else "Grant Camera Permission")
            }
            OutlinedButton(
                onClick = onImportGallery,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, Color(0xFF2F3A38))
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Import from Gallery", color = Color.White)
            }
            TextButton(onClick = onEnterManually) {
                Text("Enter details manually", color = Color(0xFF5EC2B2))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ScannerCameraErrorFallback(
    message: String,
    onRetry: () -> Unit,
    onImportGallery: () -> Unit,
    onEnterManually: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1312))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            ScannerCircleIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                onClick = onBack
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Outlined.NoPhotography,
                contentDescription = null,
                tint = Color(0xFFF97A70),
                modifier = Modifier.size(48.dp)
            )
            Text("Camera unavailable", style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF9AA8A6), textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5EC2B2), contentColor = Color(0xFF082723))
            ) { Text("Retry Camera") }
            OutlinedButton(
                onClick = onImportGallery,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, Color(0xFF2F3A38))
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Import from Gallery", color = Color.White)
            }
            TextButton(onClick = onEnterManually) {
                Text("Enter details manually", color = Color(0xFF5EC2B2))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
