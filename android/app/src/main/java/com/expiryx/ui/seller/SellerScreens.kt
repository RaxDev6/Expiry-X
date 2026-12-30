package com.expiryx.ui.seller

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.core.DateUtils
import com.expiryx.core.Validators
import com.expiryx.data.remote.dto.*
import com.expiryx.ui.components.*
import com.expiryx.ui.consumer.DetailRow
import com.expiryx.ui.theme.Spacing
import java.time.Instant
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerDashboardScreen(
    onOpenAnalytics: () -> Unit,
    onOpenIntelligence: () -> Unit = {},
    onOpenOrders: () -> Unit,
    onAddInventory: () -> Unit,
    onScanInventory: () -> Unit = {},
    onOpenBulkImport: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenInventory: (String) -> Unit = {},
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.startRealtimeSync()
        viewModel.loadDashboard()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.dashboard?.businessName ?: "Seller Dashboard") },
                actions = {
                    IconButton(onClick = onOpenIntelligence) { Icon(Icons.Outlined.AutoAwesome, contentDescription = "Intelligence") }
                    IconButton(onClick = onOpenOrders) { Icon(Icons.Outlined.ReceiptLong, contentDescription = "Orders") }
                    IconButton(onClick = onOpenAnalytics) { Icon(Icons.Outlined.Analytics, contentDescription = "Analytics") }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddInventory,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) { Icon(Icons.Outlined.Add, contentDescription = "Add inventory") }
        }
    ) { padding ->
        val dash = state.dashboard
        when {
            state.isLoading && dash == null -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && dash == null -> ErrorStateView(state.error!!, { viewModel.loadDashboard() }, Modifier.padding(padding))
            dash != null -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                item {
                    StatusPill(
                        label = "Verification: ${dash.verificationStatus.replaceFirstChar { it.uppercase() }}",
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Products", dash.totalProducts.toString(), Modifier.weight(1f))
                        MetricTile("Total qty", dash.totalInventoryQuantity, Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Expiring batches", dash.expiringBatches.toString(), Modifier.weight(1f), accentColor = MaterialTheme.colorScheme.primary)
                        MetricTile("Expired", dash.expiredStockBatches.toString(), Modifier.weight(1f), accentColor = if (dash.expiredStockBatches > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Active deals", dash.activeListings.toString(), Modifier.weight(1f))
                        MetricTile("Low stock", dash.lowStockProducts.toString(), Modifier.weight(1f), accentColor = if (dash.lowStockProducts > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Inventory value", "₹${dash.estimatedInventoryValue}", Modifier.weight(1f))
                        MetricTile("Unread alerts", dash.unreadNotifications.toString(), Modifier.weight(1f), accentColor = if (dash.unreadNotifications > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        OutlinedButton(onClick = onScanInventory, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan")
                        }
                        OutlinedButton(onClick = onOpenBulkImport, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("CSV")
                        }
                        OutlinedButton(onClick = onOpenActivity, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Log")
                        }
                    }
                }
                if (dash.recentlyAdded.isNotEmpty()) {
                    item {
                        Text("Recently added inventory", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                    }
                    items(dash.recentlyAdded, key = { "recent_${it.id}" }) { inv ->
                        ExpiryXCard(onClick = { onOpenInventory(inv.id) }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(inv.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${inv.batchCount} batch(es) · ${inv.totalQuantity} ${inv.unit}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inv.earliestExpiryDate?.let {
                                    Text("Exp $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
                item {
                    Text("Recent inventory activity", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                }
                if (dash.recentActivity.isEmpty()) {
                    item {
                        ExpiryXCard {
                            Text("No inventory activity yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(dash.recentActivity, key = { it.id }) { act ->
                        ExpiryXCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(act.inventoryName ?: "Item", style = MaterialTheme.typography.titleSmall)
                                Text(act.eventType.replace("_", " ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(act.note ?: "Qty delta: ${act.quantityDelta}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerInventoryScreen(
    onAddInventory: () -> Unit,
    onOpenInventory: (String) -> Unit,
    onScanInventory: () -> Unit = {},
    onOpenBulkImport: () -> Unit = {},
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.loadInventory() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Inventory") },
                actions = {
                    IconButton(onClick = onOpenBulkImport) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = "Bulk import")
                    }
                    IconButton(onClick = onScanInventory) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan product")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddInventory, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Icon(Icons.Outlined.Add, contentDescription = "Add product")
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                ExpiryXTextField(
                    search,
                    {
                        search = it
                        viewModel.loadInventory(it.ifBlank { null }, selectedCategoryId)
                    },
                    "Search inventory, barcode, or SKU",
                    trailingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) }
                )
                if (state.categories.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        item {
                            FilterChip(
                                selected = selectedCategoryId == null,
                                onClick = {
                                    selectedCategoryId = null
                                    viewModel.loadInventory(search.ifBlank { null }, null)
                                },
                                label = { Text("All") }
                            )
                        }
                        items(state.categories, key = { it.id }) { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = {
                                    selectedCategoryId = cat.id
                                    viewModel.loadInventory(search.ifBlank { null }, cat.id)
                                },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            when {
                state.isLoading && state.inventory.isEmpty() -> LoadingStateView()
                state.inventory.isEmpty() -> EmptyStateView(
                    "No inventory yet",
                    "Add products with batch-level expiry dates to track stock accurately.",
                    actionLabel = "Add inventory",
                    onAction = onAddInventory
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    items(state.inventory, key = { it.id }) { item ->
                        ExpiryXCard(onClick = { onOpenInventory(item.id) }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${item.batchCount} batch(es) · Total ${item.totalQuantity} ${item.unit}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    item.earliestExpiryDate?.let {
                                        Text("Earliest expiry: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddInventoryScreen(
    onBack: () -> Unit,
    onScanInventory: () -> Unit = {},
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var sku by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("unit") }
    var batchNumber by remember { mutableStateOf("B-001") }
    var expiryDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var qty by remember { mutableStateOf("10") }
    var purchasePrice by remember { mutableStateOf("") }
    var sellingPrice by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.actionCompleted) {
        if (state.actionCompleted) {
            viewModel.consumeActionFlag()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add inventory item") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = onScanInventory) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan label")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            ExpiryXTextField(name, { name = it }, "Product name *")
            ExpiryXTextField(brand, { brand = it }, "Brand")
            ExpiryXTextField(category, { category = it }, "Category")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ExpiryXTextField(sku, { sku = it }, "SKU", Modifier.weight(1f))
                ExpiryXTextField(unit, { unit = it }, "Unit", Modifier.weight(1f))
            }
            HorizontalDivider()
            Text("Initial batch (optional)", style = MaterialTheme.typography.titleSmall)
            ExpiryXTextField(batchNumber, { batchNumber = it }, "Batch number")
            ExpiryXTextField(expiryDate, { expiryDate = it }, "Expiry date (YYYY-MM-DD)")
            ExpiryXTextField(qty, { qty = it }, "Quantity", keyboardType = KeyboardType.Decimal)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ExpiryXTextField(purchasePrice, { purchasePrice = it }, "Purchase price", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                ExpiryXTextField(sellingPrice, { sellingPrice = it }, "Selling price", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
            }
            (localError ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            ExpiryXPrimaryButton(
                text = "Save inventory",
                loading = state.isLoading,
                onClick = {
                    if (name.isBlank()) {
                        localError = "Product name is required"
                    } else if (batchNumber.isNotBlank() && !Validators.isValidDateIso(expiryDate)) {
                        localError = "Invalid expiry date format (YYYY-MM-DD)"
                    } else {
                        localError = null
                        viewModel.createInventory(
                            InventoryCreateRequest(
                                name = name.trim(),
                                brand = brand.ifBlank { null },
                                categoryName = category.ifBlank { null },
                                sku = sku.ifBlank { null },
                                unit = unit.ifBlank { "unit" },
                                initialBatchNumber = batchNumber.ifBlank { null },
                                initialExpiryDate = if (batchNumber.isNotBlank()) expiryDate.trim() else null,
                                initialQuantity = if (batchNumber.isNotBlank() && Validators.isPositiveNumber(qty)) qty.trim() else null,
                                initialPurchasePrice = purchasePrice.ifBlank { null },
                                initialSellingPrice = sellingPrice.ifBlank { null }
                            )
                        )
                    }
                }
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryDetailScreen(
    inventoryId: String,
    onBack: () -> Unit,
    onAddBatch: (String) -> Unit,
    onCreateDeal: (String) -> Unit,
    onScanBatch: (String) -> Unit = {},
    onEditInventory: (String) -> Unit = {},
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(inventoryId) { viewModel.loadInventoryDetail(inventoryId) }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete inventory item?") },
            text = { Text("All batches under this item will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteInventory(inventoryId, onBack)
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.selectedInventory?.name ?: "Inventory detail") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { onEditInventory(inventoryId) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit")
                    }
                    IconButton(onClick = { onScanBatch(inventoryId) }) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan batch")
                    }
                    IconButton(onClick = { onAddBatch(inventoryId) }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add batch")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
                    }
                }
            )
        }
    ) { padding ->
        val inv = state.selectedInventory
        when {
            state.isLoading && inv == null -> LoadingStateView(modifier = Modifier.padding(padding))
            inv != null -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                item {
                    ExpiryXCard {
                        Text(inv.name, style = MaterialTheme.typography.headlineSmall)
                        DetailRow("Total active stock", "${inv.totalQuantity} ${inv.unit}")
                        DetailRow("Batches", inv.batchCount.toString())
                        inv.sku?.let { DetailRow("SKU", it) }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Batches (expiry-ordered)", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { onAddBatch(inv.id) }) { Text("+ Add batch") }
                    }
                }
                items(inv.batches, key = { it.id }) { batch ->
                    ExpiryXCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Batch ${batch.batchNumber}", style = MaterialTheme.typography.titleSmall)
                            ExpiryStatusBadge(batch.expiryStatus)
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        DetailRow("Expiry", "${batch.expiryDate} (${DateUtils.formatDaysLabel(batch.daysUntilExpiry)})")
                        DetailRow("Remaining qty", batch.quantity)
                        DetailRow("Buy / Sell", "$${batch.purchasePrice} / $${batch.sellingPrice}")
                        if (batch.quantity.toDoubleOrNull()?.let { it > 0 } == true && batch.expiryStatus != "expired") {
                            Spacer(Modifier.height(Spacing.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                OutlinedButton(onClick = { viewModel.applyBatchAction(batch.id, "sold", "1", inv.id) }) { Text("Sell 1") }
                                OutlinedButton(onClick = { onCreateDeal(batch.id) }) { Text("Discount deal") }
                            }
                        } else if (batch.expiryStatus == "expired" && batch.quantity.toDoubleOrNull()?.let { it > 0 } == true) {
                            Spacer(Modifier.height(Spacing.sm))
                            OutlinedButton(onClick = { viewModel.applyBatchAction(batch.id, "removed_expired", batch.quantity, inv.id) }) {
                                Text("Remove expired stock")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBatchScreen(
    inventoryId: String,
    onBack: () -> Unit,
    onScanBatch: (String) -> Unit = {},
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var batchNumber by remember { mutableStateOf("") }
    var mfgDate by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var quantity by remember { mutableStateOf("") }
    var purchasePrice by remember { mutableStateOf("") }
    var sellingPrice by remember { mutableStateOf("") }
    var minSellingPrice by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.actionCompleted) {
        if (state.actionCompleted) {
            viewModel.consumeActionFlag()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add batch") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { onScanBatch(inventoryId) }) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan batch label")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text("Adding a new batch preserves all existing batch expiry dates.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExpiryXTextField(batchNumber, { batchNumber = it }, "Batch number *")
            ExpiryXTextField(mfgDate, { mfgDate = it }, "Manufacturing date (YYYY-MM-DD)")
            ExpiryXTextField(expiryDate, { expiryDate = it }, "Expiry date (YYYY-MM-DD) *")
            ExpiryXTextField(quantity, { quantity = it }, "Quantity *", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(purchasePrice, { purchasePrice = it }, "Purchase price *", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(sellingPrice, { sellingPrice = it }, "Selling price *", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(minSellingPrice, { minSellingPrice = it }, "Minimum selling price floor (optional)", keyboardType = KeyboardType.Decimal)
            (err ?: state.error)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            ExpiryXPrimaryButton(
                text = "Save batch",
                loading = state.isLoading,
                onClick = {
                    when {
                        batchNumber.isBlank() -> err = "Batch number is required"
                        !Validators.isValidDateIso(expiryDate) -> err = "Enter expiry date as YYYY-MM-DD"
                        !Validators.isPositiveNumber(quantity) -> err = "Quantity must be positive"
                        !Validators.isNonNegativeNumber(purchasePrice) -> err = "Enter valid purchase price"
                        !Validators.isPositiveNumber(sellingPrice) -> err = "Selling price must be positive"
                        else -> {
                            err = null
                            viewModel.createBatch(
                                BatchCreateRequest(
                                    inventoryId = inventoryId,
                                    batchNumber = batchNumber.trim(),
                                    manufacturingDate = mfgDate.ifBlank { null },
                                    expiryDate = expiryDate.trim(),
                                    quantity = quantity.trim(),
                                    purchasePrice = purchasePrice.trim(),
                                    sellingPrice = sellingPrice.trim(),
                                    minimumSellingPrice = minSellingPrice.ifBlank { null }
                                )
                            )
                        }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryManagementScreen(
    onCreateDeal: (String) -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadExpiryBuckets() }

    Scaffold(topBar = { TopAppBar(title = { Text("Expiry Management") }) }) { padding ->
        val buckets = state.expiryBuckets
        when {
            state.isLoading && buckets == null -> LoadingStateView(modifier = Modifier.padding(padding))
            buckets != null -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                val sections = listOf(
                    "Expired" to buckets.expired,
                    "Expiring today" to buckets.expiringToday,
                    "Within 3 days" to buckets.within3Days,
                    "Within 7 days" to buckets.within7Days,
                    "Within 30 days" to buckets.within30Days
                )
                sections.forEach { (title, list) ->
                    if (list.isNotEmpty()) {
                        item {
                            Text("$title (${list.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                        }
                        items(list, key = { it.id }) { batch ->
                            ExpiryXCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${batch.inventoryName ?: "Item"} · ${batch.batchNumber}", style = MaterialTheme.typography.titleSmall)
                                        Text("${batch.quantity} left · ${batch.expiryDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    ExpiryStatusBadge(batch.expiryStatus)
                                }
                                Spacer(Modifier.height(Spacing.sm))
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    if (title == "Expired") {
                                        OutlinedButton(onClick = { viewModel.applyBatchAction(batch.id, "removed_expired", batch.quantity) }) {
                                            Text("Remove expired")
                                        }
                                    } else {
                                        OutlinedButton(onClick = { onCreateDeal(batch.id) }) { Text("Create deal") }
                                        OutlinedButton(onClick = { viewModel.applyBatchAction(batch.id, "damaged", "1") }) { Text("Damaged 1") }
                                    }
                                }
                            }
                        }
                    }
                }
                if (sections.all { it.second.isEmpty() }) {
                    item {
                        EmptyStateView("All stock is healthy", "No batches are expired or expiring in the next 30 days.")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerDealsScreen(
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var statusFilter by remember { mutableStateOf("all") }
    LaunchedEffect(Unit) { viewModel.loadDeals() }

    val filtered = remember(state.deals, statusFilter) {
        if (statusFilter == "all") state.deals else state.deals.filter { it.status == statusFilter }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My Deals") },
                actions = {
                    if (state.deals.any { it.status == "expired" || it.status == "sold_out" }) {
                        TextButton(onClick = { viewModel.cleanupExpiredDeals() }) {
                            Text("Remove expired")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                items(listOf("all" to "All", "active" to "Active", "inactive" to "Inactive", "expired" to "Expired")) { (key, label) ->
                    FilterChip(
                        selected = statusFilter == key,
                        onClick = { statusFilter = key },
                        label = { Text(label) }
                    )
                }
            }
            if (filtered.isEmpty()) {
                EmptyStateView(
                    "No discounted deals yet",
                    "Open any non-expired batch in Inventory or Expiry to launch a near-expiry discount."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    items(filtered, key = { it.id }) { deal ->
                        ExpiryXCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(deal.title, style = MaterialTheme.typography.titleMedium)
                                ExpiryStatusBadge(deal.status)
                            }
                            DetailRow("Batch", deal.batchNumber)
                            DetailRow("Price", "₹${deal.originalPrice} → ₹${deal.discountedPrice} (${deal.discountPercentage}% off)")
                            DetailRow("Available", deal.availableQuantity)
                            DetailRow("Expires", deal.expiryDate)
                            Spacer(Modifier.height(Spacing.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                if (deal.status == "active" || deal.status == "inactive") {
                                    OutlinedButton(onClick = { viewModel.toggleDealActive(deal) }) {
                                        Text(if (deal.status == "active") "Disable" else "Enable")
                                    }
                                }
                                TextButton(onClick = { viewModel.deleteDeal(deal.id) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateDealScreen(
    batchId: String,
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var title by remember { mutableStateOf("") }
    var discountPct by remember { mutableStateOf("25") }
    var qty by remember { mutableStateOf("1") }
    var daysValid by remember { mutableStateOf("3") }
    var appliedRec by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(batchId) { viewModel.loadBatchRecommendation(batchId) }
    LaunchedEffect(state.batchRecommendation) {
        val rec = state.batchRecommendation
        if (rec != null && !appliedRec && rec.canPublishDeal) {
            discountPct = rec.suggestedDiscountPct
            qty = rec.quantity
            appliedRec = true
        }
    }

    LaunchedEffect(state.actionCompleted) {
        if (state.actionCompleted) {
            viewModel.consumeActionFlag()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create near-expiry deal") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            state.batchRecommendation?.let { rec ->
                ExpiryXCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Smart discount suggestion", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    if (rec.canPublishDeal) {
                        DetailRow("Suggested", "${rec.suggestedDiscountPct}% ($${rec.suggestedPrice})")
                        DetailRow("Range", "${rec.recommendedDiscountMin}% – ${rec.recommendedDiscountMax}%")
                        DetailRow("Floor price", "$${rec.minimumPriceFloor}")
                        rec.rationale.forEach { r ->
                            Text("• $r", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text(
                            rec.safetyBlockedReason ?: "This batch cannot be discounted or sold.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            Text(
                "You retain full control over final pricing. Server validates safety, floor, and stock.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ExpiryXTextField(title, { title = it }, "Listing title (optional)")
            ExpiryXTextField(discountPct, { discountPct = it }, "Discount percentage (1–95) *", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(qty, { qty = it }, "Available quantity *", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(daysValid, { daysValid = it }, "Listing validity (days) *", keyboardType = KeyboardType.Number)
            (err ?: state.error)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            ExpiryXPrimaryButton(
                text = "Publish deal",
                loading = state.isLoading,
                onClick = {
                    val days = daysValid.toLongOrNull() ?: 3L
                    when {
                        !Validators.isValidDiscount(discountPct) -> err = "Enter a valid discount between 1 and 99"
                        !Validators.isPositiveNumber(qty) -> err = "Quantity must be greater than zero"
                        else -> {
                            err = null
                            val validUntil = Instant.now().plus(days.coerceAtLeast(1), ChronoUnit.DAYS).toString()
                            viewModel.createDeal(
                                DealCreateRequest(
                                    batchId = batchId,
                                    title = title.ifBlank { null },
                                    discountPercentage = discountPct.trim(),
                                    availableQuantity = qty.trim(),
                                    validUntil = validUntil
                                )
                            )
                        }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerAnalyticsScreen(
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var rangeDays by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(rangeDays) {
        val start = rangeDays?.let { java.time.LocalDate.now().minusDays(it.toLong()).toString() }
        viewModel.loadAnalytics(startDate = start)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Seller analytics") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        val a = state.analytics
        when {
            state.isLoading && a == null -> LoadingStateView(modifier = Modifier.padding(padding))
            a != null -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(30 to "30 days", 90 to "90 days", null to "All time").forEach { (days, label) ->
                        FilterChip(
                            selected = rangeDays == days,
                            onClick = { rangeDays = days },
                            label = { Text(label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricTile("Inventory value", "$${a.inventoryValuation}", Modifier.weight(1f))
                    MetricTile("Losses prevented", "$${a.estimatedLossesPrevented}", Modifier.weight(1f), accentColor = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricTile("Near-expiry value", "$${a.approachingExpiryValue}", Modifier.weight(1f))
                    MetricTile("Expired value", "$${a.expiredStockValue}", Modifier.weight(1f), accentColor = if (a.expiredStockValue != "0.00") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricTile("Discount sold", a.discountUnitsSold, Modifier.weight(1f))
                    MetricTile("Sales", "$${a.monthlySalesTotal}", Modifier.weight(1f))
                }
                ExpiryXCard {
                    val health = a.inventoryHealthScore.coerceIn(0, 100)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Inventory health score", style = MaterialTheme.typography.titleMedium)
                        Text("$health / 100", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    LinearProgressIndicator(
                        progress = { health / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "${a.unsoldExpiredBatchesCount} unsold expired batch(es) · ${a.totalOrdersCount} order(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    a.monthlyComparison?.let { mc ->
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            "Month vs prev (${mc.currentMonth} vs ${mc.previousMonth}): $${mc.salesCurrentMonth} vs $${mc.salesPreviousMonth} (${mc.salesChangePct}%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ExpiryXCard {
                    Text("Discount performance", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.xs))
                    DetailRow("Discount revenue", "$${a.discountRevenue}")
                    DetailRow("Orders / Views / Saves", "${a.discountOrdersCount} / ${a.totalDealViews} / ${a.totalDealSaves}")
                    DetailRow("Conversion rate", "${a.discountConversionRatePct}%")
                    DetailRow("Active offers", a.activeDealsCount.toString())
                    DetailRow("Est. total wastage", "$${a.estimatedWastage}")
                }
                if (a.dealPerformance.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Top deals performance", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.xs))
                        a.dealPerformance.take(5).forEach { dp ->
                            DetailRow(
                                dp.title,
                                "${dp.ordersCount} orders · $${dp.revenue} · ${dp.conversionRatePct}%"
                            )
                        }
                    }
                }
                if (a.monthlySales.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Monthly inventory & sales trend", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = a.monthlySales.map {
                                ChartBarItem(it.month, it.salesRevenue.toFloatOrNull() ?: 0f)
                            }
                        )
                    }
                }
                if (a.categoryInventory.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Category stock value", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = a.categoryInventory.map {
                                ChartBarItem(it.category, it.value.toFloatOrNull() ?: 0f)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerOrdersScreen(
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadOrders() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Incoming orders") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        if (state.orders.isEmpty()) {
            EmptyStateView("No orders yet", "Customer reservations for your deals will appear here.", modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.orders, key = { it.id }) { order ->
                    ExpiryXCard {
                        Text(order.itemName, style = MaterialTheme.typography.titleMedium)
                        DetailRow("Buyer", order.consumerName ?: "Consumer")
                        DetailRow("Quantity / Total", "${order.quantity} / $${order.totalPrice}")
                        DetailRow("Status", order.status.replace("_", " ").replaceFirstChar { it.uppercase() })
                        if (order.status == "pending") {
                            Spacer(Modifier.height(Spacing.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                OutlinedButton(onClick = { viewModel.updateOrderStatus(order.id, "confirmed") }) { Text("Confirm") }
                                OutlinedButton(onClick = { viewModel.updateOrderStatus(order.id, "cancelled") }) { Text("Cancel") }
                            }
                        } else if (order.status == "confirmed") {
                            Spacer(Modifier.height(Spacing.sm))
                            OutlinedButton(onClick = { viewModel.updateOrderStatus(order.id, "completed") }) { Text("Mark completed") }
                        }
                    }
                }
            }
        }
    }
}
