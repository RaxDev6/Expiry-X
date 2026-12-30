package com.expiryx.ui.seller

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.core.DateUtils
import com.expiryx.core.Validators
import com.expiryx.data.remote.dto.InventoryCreateRequest
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.theme.Spacing

private data class QuickBulkRow(
    val id: Int,
    val name: String = "",
    val category: String = "Food",
    val batchNumber: String = "B-001",
    val expiryDate: String = DateUtils.todayIso(),
    val quantity: String = "10",
    val sellingPrice: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkImportScreen(
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var rows by remember { mutableStateOf(listOf(QuickBulkRow(1), QuickBulkRow(2))) }
    var nextId by remember { mutableIntStateOf(3) }
    var localError by remember { mutableStateOf<String?>(null) }

    val csvPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "inventory.csv"
                viewModel.importCsv(fileName, bytes)
            } else {
                localError = "Unable to read the selected CSV file."
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bulk Import") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            // CSV Import section
            ExpiryXCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Import from CSV", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    "Columns supported: name, brand, category, sku, barcode, unit, batch_number, manufacturing_date, expiry_date (YYYY-MM-DD or DD/MM/YYYY), quantity, purchase_price, selling_price.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Spacing.md))
                ExpiryXSecondaryButton(
                    text = if (state.isLoading) "Uploading CSV..." else "Select CSV file",
                    icon = Icons.Outlined.FolderOpen,
                    enabled = !state.isLoading,
                    onClick = {
                        csvPicker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                    }
                )
            }

            // Bulk result summary card
            state.bulkResult?.let { res ->
                ExpiryXCard {
                    Text("Import summary", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "Created: ${res.createdCount} · Skipped / errors: ${res.skippedCount}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (res.errors.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.sm))
                        res.errors.take(10).forEach { err ->
                            Text(
                                "• Row ${err.row}${err.name?.let { " ($it)" } ?: ""}: ${err.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // Quick multi-row manual entry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Quick Bulk Entry", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = {
                    rows = rows + QuickBulkRow(id = nextId)
                    nextId++
                }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add row")
                }
            }

            rows.forEachIndexed { idx, row ->
                ExpiryXCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Item #${idx + 1}", style = MaterialTheme.typography.labelLarge)
                        if (rows.size > 1) {
                            IconButton(
                                onClick = { rows = rows.filterNot { it.id == row.id } },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove row", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ExpiryXTextField(
                            value = row.name,
                            onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(name = v) else it } },
                            label = "Product name *"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            ExpiryXTextField(
                                value = row.batchNumber,
                                onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(batchNumber = v) else it } },
                                label = "Batch",
                                modifier = Modifier.weight(1f)
                            )
                            ExpiryXTextField(
                                value = row.expiryDate,
                                onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(expiryDate = v) else it } },
                                label = "Expiry (YYYY-MM-DD)",
                                modifier = Modifier.weight(1.4f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            ExpiryXTextField(
                                value = row.quantity,
                                onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(quantity = v) else it } },
                                label = "Qty",
                                modifier = Modifier.weight(1f),
                                keyboardType = KeyboardType.Decimal
                            )
                            ExpiryXTextField(
                                value = row.sellingPrice,
                                onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(sellingPrice = v) else it } },
                                label = "Selling price",
                                modifier = Modifier.weight(1f),
                                keyboardType = KeyboardType.Decimal
                            )
                        }
                    }
                }
            }

            (localError ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            ExpiryXPrimaryButton(
                text = "Submit ${rows.count { it.name.isNotBlank() }} item(s)",
                loading = state.isLoading,
                onClick = {
                    val validRows = rows.filter { it.name.isNotBlank() }
                    when {
                        validRows.isEmpty() -> localError = "Enter at least one product name."
                        validRows.any { !Validators.isValidDateIso(it.expiryDate) } ->
                            localError = "Use YYYY-MM-DD format for all expiry dates."
                        validRows.any { !Validators.isPositiveNumber(it.quantity) } ->
                            localError = "All quantities must be greater than zero."
                        else -> {
                            localError = null
                            val items = validRows.map { r ->
                                InventoryCreateRequest(
                                    name = r.name.trim(),
                                    categoryName = r.category.ifBlank { "Food" },
                                    unit = "unit",
                                    initialBatchNumber = r.batchNumber.ifBlank { "B-001" },
                                    initialExpiryDate = r.expiryDate.trim(),
                                    initialQuantity = r.quantity.trim(),
                                    initialPurchasePrice = "0",
                                    initialSellingPrice = r.sellingPrice.ifBlank { "1" }
                                )
                            }
                            viewModel.bulkCreateInventory(items)
                        }
                    }
                }
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}
