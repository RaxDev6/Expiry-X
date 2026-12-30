package com.expiryx.ui.scanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.expiryx.core.DateUtils
import com.expiryx.scanner.ExtractionConfidence
import com.expiryx.scanner.ScanTargetMode
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.StatusPill
import com.expiryx.ui.theme.LocalIsDarkTheme
import com.expiryx.ui.theme.Spacing
import com.expiryx.ui.theme.StatusExpiredBg
import com.expiryx.ui.theme.StatusExpiredBgDark
import com.expiryx.ui.theme.StatusExpiredFg
import com.expiryx.ui.theme.StatusExpiredFgDark
import com.expiryx.ui.theme.StatusFreshBg
import com.expiryx.ui.theme.StatusFreshBgDark
import com.expiryx.ui.theme.StatusFreshFg
import com.expiryx.ui.theme.StatusFreshFgDark
import com.expiryx.ui.theme.StatusSoonBg
import com.expiryx.ui.theme.StatusSoonBgDark
import com.expiryx.ui.theme.StatusSoonFg
import com.expiryx.ui.theme.StatusSoonFgDark
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanConfirmationScreen(
    targetMode: ScanTargetMode,
    existingInventoryId: String? = null,
    onSaved: (ScanTargetMode, String?) -> Unit,
    onOpenExistingConsumerProduct: (String) -> Unit,
    onOpenExistingSellerInventory: (String) -> Unit,
    onRescan: () -> Unit,
    onBack: () -> Unit,
    viewModel: ScanConfirmationViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isDark = LocalIsDarkTheme.current

    var showRawOcr by remember { mutableStateOf(false) }
    var datePickerTarget by remember { mutableStateOf<DateFieldTarget?>(null) }

    LaunchedEffect(targetMode, existingInventoryId) {
        viewModel.initialize(targetMode, existingInventoryId)
    }

    LaunchedEffect(state.saveSucceeded) {
        if (state.saveSucceeded) {
            onSaved(state.savedTargetMode ?: state.targetMode, state.savedRecordId)
        }
    }

    // Material 3 DatePickerDialog for Expiry / MFG / Purchase
    datePickerTarget?.let { target ->
        val initialIso = when (target) {
            DateFieldTarget.EXPIRY -> state.expiryDate
            DateFieldTarget.MFG -> state.manufacturingDate
            DateFieldTarget.PURCHASE -> state.purchaseDate
        }
        val initialMillis = DateUtils.parseIso(initialIso)
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
            ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                            when (target) {
                                DateFieldTarget.EXPIRY -> viewModel.updateExpiryDate(picked, fromUnlabeledChip = true)
                                DateFieldTarget.MFG -> viewModel.updateManufacturingDate(picked)
                                DateFieldTarget.PURCHASE -> viewModel.updatePurchaseDate(picked)
                            }
                        }
                        datePickerTarget = null
                    }
                ) { Text("Select") }
            },
            dismissButton = {
                TextButton(onClick = { datePickerTarget = null }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    val categories = listOf("Food", "Beverages", "Medicines", "Cosmetics", "Personal care", "Household", "Other")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            state.addAsBatchToExisting -> "Confirm Batch Scan"
                            state.targetMode == ScanTargetMode.SELLER_INVENTORY -> "Confirm Inventory Scan"
                            else -> "Confirm Scanned Product"
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onRescan) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rescan")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            // Summary header with optional captured thumbnail + barcode pill
            ExpiryXCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.capturedImagePath?.let { path ->
                        val file = remember(path) { File(path) }
                        if (file.exists()) {
                            AsyncImage(
                                model = file,
                                contentDescription = "Captured packaging",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (state.barcode.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.QrCode2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    "${state.barcodeFormatLabel ?: "Barcode"} · ${state.barcode}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Text(
                                "Label OCR Scan",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (state.isLookupLoading) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    "Checking catalog & duplicates...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            state.lookupStatusLabel?.let { label ->
                                StatusPill(
                                    label = label,
                                    fg = if (isDark) StatusFreshFgDark else StatusFreshFg,
                                    bg = if (isDark) StatusFreshBgDark else StatusFreshBg
                                )
                            }
                        }

                        if (state.hasGs1Expiry) {
                            Text(
                                "GS1 expiry date decoded directly from barcode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Duplicate Warning Banner
            state.duplicateWarning?.let { dup ->
                val bg = if (isDark) StatusSoonBgDark else StatusSoonBg
                val fg = if (isDark) StatusSoonFgDark else StatusSoonFg
                Surface(
                    color = bg,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                            Text(
                                if (state.targetMode == ScanTargetMode.CONSUMER) "Possible duplicate product" else "Existing inventory matched",
                                style = MaterialTheme.typography.titleSmall,
                                color = fg
                            )
                        }
                        Text(dup.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (state.targetMode == ScanTargetMode.CONSUMER && dup.existingId != null) {
                                OutlinedButton(onClick = { onOpenExistingConsumerProduct(dup.existingId) }) {
                                    Text("Open existing")
                                }
                                TextButton(onClick = { viewModel.confirmAllowDuplicate() }) {
                                    Text("Save anyway")
                                }
                            } else if (state.targetMode != ScanTargetMode.CONSUMER && dup.existingId != null) {
                                OutlinedButton(onClick = { onOpenExistingSellerInventory(dup.existingId) }) {
                                    Text("View inventory")
                                }
                            }
                        }
                    }
                }
            }

            // Extraction / Date safety warnings
            if (state.extractionWarnings.isNotEmpty() || state.isAlreadyExpired) {
                val bg = if (state.isAlreadyExpired) {
                    if (isDark) StatusExpiredBgDark else StatusExpiredBg
                } else {
                    if (isDark) StatusSoonBgDark else StatusSoonBg
                }
                val fg = if (state.isAlreadyExpired) {
                    if (isDark) StatusExpiredFgDark else StatusExpiredFg
                } else {
                    if (isDark) StatusSoonFgDark else StatusSoonFg
                }
                Surface(
                    color = bg,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                            Text(
                                if (state.isAlreadyExpired) "Product appears already expired" else "Please double-check extracted dates",
                                style = MaterialTheme.typography.labelLarge,
                                color = fg
                            )
                        }
                        state.extractionWarnings.forEach { warning ->
                            Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            // Unlabeled date chips (never silently guessed as EXP!)
            if (state.unlabeledDates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Unlabeled dates detected — tap to assign as Expiry:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(state.unlabeledDates) { date: LocalDate ->
                            val iso = date.toString()
                            FilterChip(
                                selected = state.expiryDate == iso,
                                onClick = { viewModel.updateExpiryDate(iso, fromUnlabeledChip = true) },
                                label = { Text("EXP: $iso") }
                            )
                        }
                    }
                }
            }

            // Seller toggle: add batch to existing item vs view details
            if (state.targetMode != ScanTargetMode.CONSUMER && !state.existingInventoryId.isNullOrBlank()) {
                ExpiryXCard {
                    Text(
                        "Inventory item: ${state.existingInventoryName ?: state.name.ifBlank { "Existing item" }}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (state.existingBatches.isNotEmpty()) {
                        Text(
                            "Existing batches: ${state.existingBatches.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Saving will add a new batch without overwriting existing batch expiry dates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Section: Dates (STRICTLY separated MFG/PKD vs EXP)
            Text("Dates (verify against packaging)", style = MaterialTheme.typography.titleSmall)

            FieldWithConfidenceHeader(
                label = "Expiry / Use By / Best Before *",
                confidence = state.expiryConfidence,
                sourceNote = state.expirySourceLabel
            )
            ExpiryXTextField(
                value = state.expiryDate,
                onValueChange = { viewModel.updateExpiryDate(it) },
                label = "Expiry date (YYYY-MM-DD) *",
                placeholder = "e.g. 2027-08-31",
                isError = state.expiryDate.isNotBlank() && DateUtils.parseIso(state.expiryDate) == null,
                trailingIcon = {
                    IconButton(onClick = { datePickerTarget = DateFieldTarget.EXPIRY }) {
                        Icon(Icons.Outlined.CalendarToday, contentDescription = "Pick expiry date")
                    }
                }
            )

            FieldWithConfidenceHeader(
                label = "Manufacturing / Packing Date (MFG / PKD)",
                confidence = state.mfgConfidence,
                sourceNote = state.mfgSourceLabel
            )
            ExpiryXTextField(
                value = state.manufacturingDate,
                onValueChange = viewModel::updateManufacturingDate,
                label = "MFG / PKD date (optional, YYYY-MM-DD)",
                placeholder = "e.g. 2026-08-01",
                isError = state.manufacturingDate.isNotBlank() && DateUtils.parseIso(state.manufacturingDate) == null,
                trailingIcon = {
                    IconButton(onClick = { datePickerTarget = DateFieldTarget.MFG }) {
                        Icon(Icons.Outlined.EventNote, contentDescription = "Pick manufacturing date")
                    }
                }
            )

            if (state.targetMode == ScanTargetMode.CONSUMER) {
                ExpiryXTextField(
                    value = state.purchaseDate,
                    onValueChange = viewModel::updatePurchaseDate,
                    label = "Purchase date (YYYY-MM-DD)",
                    trailingIcon = {
                        IconButton(onClick = { datePickerTarget = DateFieldTarget.PURCHASE }) {
                            Icon(Icons.Outlined.ShoppingBag, contentDescription = "Pick purchase date")
                        }
                    }
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))

            // Section: Product Details
            if (!state.addAsBatchToExisting) {
                Text("Product details", style = MaterialTheme.typography.titleSmall)
                FieldWithConfidenceHeader("Product name *", state.nameConfidence, null)
                ExpiryXTextField(
                    value = state.name,
                    onValueChange = viewModel::updateName,
                    label = "Product name *"
                )
                FieldWithConfidenceHeader("Brand", state.brandConfidence, null)
                ExpiryXTextField(
                    value = state.brand,
                    onValueChange = viewModel::updateBrand,
                    label = "Brand"
                )
                Text("Category", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = state.categoryName.equals(cat, ignoreCase = true),
                            onClick = { viewModel.updateCategory(cat) },
                            label = { Text(cat) }
                        )
                    }
                }
            }

            // Section: Quantity, Pricing / MRP & Batch
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ExpiryXTextField(
                    value = state.quantity,
                    onValueChange = viewModel::updateQuantity,
                    label = "Quantity *",
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.Decimal
                )
                ExpiryXTextField(
                    value = state.unit,
                    onValueChange = viewModel::updateUnit,
                    label = "Unit",
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.targetMode == ScanTargetMode.CONSUMER) {
                FieldWithConfidenceHeader("MRP / Estimated value (₹)", state.mrpConfidence, null)
                ExpiryXTextField(
                    value = state.mrp,
                    onValueChange = viewModel::updateMrp,
                    label = "MRP / Price (₹)",
                    keyboardType = KeyboardType.Decimal
                )
                ExpiryXTextField(
                    value = state.storageLocation,
                    onValueChange = viewModel::updateStorageLocation,
                    label = "Storage location (e.g. Fridge, Pantry, Medicine Box)"
                )
            } else {
                ExpiryXTextField(
                    value = state.batchNumber,
                    onValueChange = viewModel::updateBatchNumber,
                    label = if (state.addAsBatchToExisting) "Batch number *" else "Batch number (auto if blank)"
                )
                FieldWithConfidenceHeader("MRP / Selling price (₹)", state.mrpConfidence, null)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    ExpiryXTextField(
                        value = state.purchasePrice,
                        onValueChange = viewModel::updatePurchasePrice,
                        label = "Purchase price (₹)",
                        modifier = Modifier.weight(1f),
                        keyboardType = KeyboardType.Decimal
                    )
                    ExpiryXTextField(
                        value = state.sellingPrice,
                        onValueChange = viewModel::updateSellingPrice,
                        label = "Selling price / MRP *",
                        modifier = Modifier.weight(1f),
                        keyboardType = KeyboardType.Decimal
                    )
                }
                if (!state.addAsBatchToExisting) {
                    ExpiryXTextField(
                        value = state.sku,
                        onValueChange = viewModel::updateSku,
                        label = "SKU (optional)"
                    )
                }
            }

            if (!state.addAsBatchToExisting) {
                ExpiryXTextField(
                    value = state.barcode,
                    onValueChange = viewModel::updateBarcode,
                    label = "Barcode (EAN / UPC / QR)"
                )
            }

            if (state.targetMode == ScanTargetMode.CONSUMER) {
                ExpiryXTextField(
                    value = state.notes,
                    onValueChange = viewModel::updateNotes,
                    label = "Notes",
                    singleLine = false,
                    maxLines = 3
                )
            }

            // Collapsible Raw OCR text viewer for transparent verification
            if (state.rawOcrText.isNotBlank()) {
                TextButton(
                    onClick = { showRawOcr = !showRawOcr },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(
                        if (showRawOcr) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showRawOcr) "Hide raw OCR text" else "View raw OCR text read from label")
                }
                AnimatedVisibility(visible = showRawOcr) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.rawOcrText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.md)
                        )
                    }
                }
            }

            state.error?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            ExpiryXPrimaryButton(
                text = when {
                    state.addAsBatchToExisting -> "Save batch"
                    state.targetMode == ScanTargetMode.SELLER_INVENTORY -> "Save inventory & batch"
                    else -> "Save product"
                },
                loading = state.isSaving,
                onClick = { viewModel.save() }
            )
            ExpiryXSecondaryButton(
                text = "Rescan packaging",
                icon = Icons.Outlined.QrCodeScanner,
                onClick = onRescan
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

private enum class DateFieldTarget { EXPIRY, MFG, PURCHASE }

@Composable
private fun FieldWithConfidenceHeader(
    label: String,
    confidence: ExtractionConfidence,
    sourceNote: String?
) {
    val isDark = LocalIsDarkTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (!sourceNote.isNullOrBlank()) "$label · $sourceNote" else label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        when (confidence) {
            ExtractionConfidence.HIGH -> StatusPill(
                label = "High",
                fg = if (isDark) StatusFreshFgDark else StatusFreshFg,
                bg = if (isDark) StatusFreshBgDark else StatusFreshBg
            )
            ExtractionConfidence.MEDIUM -> StatusPill(
                label = "Verify",
                fg = if (isDark) StatusSoonFgDark else StatusSoonFg,
                bg = if (isDark) StatusSoonBgDark else StatusSoonBg
            )
            ExtractionConfidence.LOW -> StatusPill(
                label = "Check",
                fg = if (isDark) StatusExpiredFgDark else StatusExpiredFg,
                bg = if (isDark) StatusExpiredBgDark else StatusExpiredBg
            )
            ExtractionConfidence.NONE -> Unit
        }
    }
}
