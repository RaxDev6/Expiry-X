package com.expiryx.ui.consumer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import com.expiryx.data.remote.dto.ConsumerProductDto
import com.expiryx.data.remote.dto.ConsumerProductRequest
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsumerHomeScreen(
    onAddProduct: () -> Unit,
    onScanBarcode: () -> Unit,
    onOpenProduct: (String) -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenCalendar: () -> Unit,
    viewModel: ConsumerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadDashboard() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.dashboard?.let { "Hello, ${it.greetingName}" } ?: "ExpiryX",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(onClick = onOpenCalendar) {
                        Icon(Icons.Outlined.CalendarMonth, contentDescription = "Expiry calendar")
                    }
                    IconButton(onClick = onOpenAnalytics) {
                        Icon(Icons.Outlined.Analytics, contentDescription = "Analytics")
                    }
                    IconButton(onClick = onScanBarcode) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan barcode")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddProduct,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add product")
            }
        }
    ) { padding ->
        val dash = state.dashboard
        when {
            state.isLoading && dash == null -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && dash == null -> ErrorStateView(
                message = state.error!!,
                onRetry = { viewModel.loadDashboard() },
                modifier = Modifier.padding(padding)
            )
            dash != null -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Tracked", dash.totalTracked.toString(), Modifier.weight(1f))
                        MetricTile(
                            "Expiring soon",
                            dash.expiringSoon.toString(),
                            Modifier.weight(1f),
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                        MetricTile(
                            "Expired",
                            dash.expired.toString(),
                            Modifier.weight(1f),
                            accentColor = if (dash.expired > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (dash.upcomingReminders.isNotEmpty()) {
                    item {
                        Text("Upcoming reminders", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                    }
                    items(dash.upcomingReminders, key = { it.productId }) { rem ->
                        ExpiryXCard(onClick = { onOpenProduct(rem.productId) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rem.productName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${rem.expiryDate} · ${DateUtils.formatDaysLabel(rem.daysUntilExpiry)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                ExpiryStatusBadge(rem.expiryStatus)
                            }
                        }
                    }
                }
                item {
                    Text("Recently added", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                }
                if (dash.recentlyAdded.isEmpty()) {
                    item {
                        ExpiryXCard {
                            Text("No products tracked yet", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Tap + to add your first item or scan a barcode.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(dash.recentlyAdded, key = { it.id }) { prod ->
                        ProductRowCard(product = prod, onClick = { onOpenProduct(prod.id) })
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
private fun ProductRowCard(product: ConsumerProductDto, onClick: () -> Unit) {
    ExpiryXCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProductImage(
                name = product.name,
                category = product.category?.name,
                imageUrl = product.imageUrl,
                modifier = Modifier.size(56.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(product.name, style = MaterialTheme.typography.titleMedium)
                val subtitle = listOfNotNull(
                    product.category?.name,
                    "${product.quantity} ${product.unit}",
                    product.storageLocation
                ).joinToString(" · ")
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Expires ${product.expiryDate} (${DateUtils.formatDaysLabel(product.daysUntilExpiry)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ExpiryStatusBadge(product.expiryStatus)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyProductsScreen(
    onAddProduct: () -> Unit,
    onScanBarcode: () -> Unit,
    onOpenProduct: (String) -> Unit,
    viewModel: ConsumerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var gridMode by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadProducts() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My Products") },
                actions = {
                    IconButton(onClick = { gridMode = !gridMode }) {
                        Icon(
                            if (gridMode) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                            contentDescription = "Toggle layout"
                        )
                    }
                    IconButton(onClick = onScanBarcode) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan barcode")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddProduct,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add product")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                ExpiryXTextField(
                    value = search,
                    onValueChange = {
                        search = it
                        viewModel.loadProducts(search = it.ifBlank { null }, categoryId = selectedCategoryId)
                    },
                    label = "Search products",
                    trailingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    item {
                        FilterChip(
                            selected = selectedCategoryId == null,
                            onClick = {
                                selectedCategoryId = null
                                viewModel.loadProducts(search = search.ifBlank { null })
                            },
                            label = { Text("All") }
                        )
                    }
                    items(state.categories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = selectedCategoryId == cat.id,
                            onClick = {
                                selectedCategoryId = cat.id
                                viewModel.loadProducts(search = search.ifBlank { null }, categoryId = cat.id)
                            },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            when {
                state.isLoading && state.products.isEmpty() -> LoadingStateView()
                state.error != null && state.products.isEmpty() -> ErrorStateView(
                    message = state.error!!,
                    onRetry = { viewModel.loadProducts() }
                )
                state.products.isEmpty() -> EmptyStateView(
                    title = "No products found",
                    subtitle = "Add your groceries, medicines, or cosmetics to get timely expiry alerts.",
                    actionLabel = "Add product",
                    onAction = onAddProduct
                )
                gridMode -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(Spacing.screenHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    items(state.products, key = { it.id }) { prod ->
                        ExpiryXCard(onClick = { onOpenProduct(prod.id) }) {
                            ExpiryStatusBadge(prod.expiryStatus)
                            Spacer(Modifier.height(Spacing.sm))
                            Text(prod.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                            Text(
                                "${prod.quantity} ${prod.unit}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                prod.expiryDate,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    items(state.products, key = { it.id }) { prod ->
                        ProductRowCard(product = prod, onClick = { onOpenProduct(prod.id) })
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductFormScreen(
    productId: String? = null,
    prefilledBarcode: String? = null,
    onBack: () -> Unit,
    onScanBarcode: () -> Unit,
    viewModel: ConsumerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var categoryName by remember { mutableStateOf("Food") }
    var purchaseDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var expiryDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var quantity by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("unit") }
    var storageLocation by remember { mutableStateOf("") }
    var estimatedValue by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf(prefilledBarcode ?: "") }
    var notes by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(productId) {
        if (productId != null) viewModel.loadProduct(productId)
    }
    LaunchedEffect(prefilledBarcode) {
        if (!prefilledBarcode.isNullOrBlank()) {
            barcode = prefilledBarcode
            viewModel.lookupBarcode(prefilledBarcode)
        }
    }
    LaunchedEffect(state.scannedLookup) {
        val lookup = state.scannedLookup
        if (lookup != null && lookup.found) {
            if (name.isBlank()) name = lookup.name ?: ""
            if (brand.isBlank()) brand = lookup.brand ?: ""
            lookup.categoryName?.let { categoryName = it }
            lookup.defaultUnit?.let { unit = it }
        }
    }
    LaunchedEffect(state.selectedProduct) {
        val p = state.selectedProduct
        if (productId != null && p != null) {
            name = p.name
            brand = p.brand ?: ""
            categoryName = p.category?.name ?: "Food"
            purchaseDate = p.purchaseDate ?: ""
            expiryDate = p.expiryDate
            quantity = p.quantity
            unit = p.unit
            storageLocation = p.storageLocation ?: ""
            estimatedValue = p.estimatedValue ?: ""
            barcode = p.barcode ?: ""
            notes = p.notes ?: ""
        }
    }
    LaunchedEffect(state.savedSuccess) {
        if (state.savedSuccess) {
            viewModel.consumeSavedFlag()
            onBack()
        }
    }

    val categories = listOf("Food", "Beverages", "Medicines", "Cosmetics", "Personal care", "Household", "Other")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (productId == null) "Add Product" else "Edit Product") },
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
            ExpiryXTextField(name, { name = it }, "Product name *")
            ExpiryXTextField(brand, { brand = it }, "Brand")
            Text("Category", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = categoryName.equals(cat, ignoreCase = true),
                        onClick = { categoryName = cat },
                        label = { Text(cat) }
                    )
                }
            }
            ExpiryXTextField(expiryDate, { expiryDate = it }, "Expiry date (YYYY-MM-DD) *")
            ExpiryXTextField(purchaseDate, { purchaseDate = it }, "Purchase date (YYYY-MM-DD)")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ExpiryXTextField(quantity, { quantity = it }, "Quantity", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                ExpiryXTextField(unit, { unit = it }, "Unit", Modifier.weight(1f))
            }
            ExpiryXTextField(storageLocation, { storageLocation = it }, "Storage location (e.g. Fridge)")
            ExpiryXTextField(estimatedValue, { estimatedValue = it }, "Estimated value", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(
                value = barcode,
                onValueChange = { barcode = it },
                label = "Barcode",
                trailingIcon = {
                    IconButton(onClick = onScanBarcode) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan")
                    }
                }
            )
            ExpiryXTextField(notes, { notes = it }, "Notes", singleLine = false, maxLines = 3)

            (formError ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            ExpiryXPrimaryButton(
                text = "Save product",
                loading = state.isLoading,
                onClick = {
                    when {
                        name.isBlank() -> formError = "Product name is required"
                        !Validators.isValidDateIso(expiryDate) -> formError = "Enter expiry date as YYYY-MM-DD"
                        !Validators.isPositiveNumber(quantity) -> formError = "Quantity must be greater than zero"
                        else -> {
                            formError = null
                            viewModel.saveProduct(
                                ConsumerProductRequest(
                                    name = name.trim(),
                                    brand = brand.ifBlank { null },
                                    categoryName = categoryName,
                                    purchaseDate = purchaseDate.ifBlank { null },
                                    expiryDate = expiryDate.trim(),
                                    quantity = quantity.trim(),
                                    unit = unit.ifBlank { "unit" },
                                    storageLocation = storageLocation.ifBlank { null },
                                    estimatedValue = estimatedValue.ifBlank { null },
                                    barcode = barcode.ifBlank { null },
                                    notes = notes.ifBlank { null }
                                ),
                                existingId = productId
                            )
                        }
                    }
                }
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductDetailScreen(
    productId: String,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    viewModel: ConsumerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(productId) { viewModel.loadProduct(productId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Product details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { onEdit(productId) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit")
                    }
                    IconButton(onClick = { viewModel.deleteProduct(productId, onBack) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
                    }
                }
            )
        }
    ) { padding ->
        val p = state.selectedProduct
        when {
            state.isLoading && p == null -> LoadingStateView(modifier = Modifier.padding(padding))
            p != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                ExpiryXCard {
                    ProductImage(
                        name = p.name,
                        category = p.category?.name,
                        imageUrl = p.imageUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                    )
                    Spacer(Modifier.height(Spacing.md))
                    ExpiryStatusBadge(p.expiryStatus)
                    Spacer(Modifier.height(Spacing.sm))
                    Text(p.name, style = MaterialTheme.typography.headlineSmall)
                    p.brand?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Spacer(Modifier.height(Spacing.md))
                    DetailRow("Expiry date", "${p.expiryDate} (${DateUtils.formatDaysLabel(p.daysUntilExpiry)})")
                    DetailRow("Quantity", "${p.quantity} ${p.unit}")
                    p.category?.name?.let { DetailRow("Category", it) }
                    p.storageLocation?.let { DetailRow("Storage", it) }
                    p.purchaseDate?.let { DetailRow("Purchased", it) }
                    p.barcode?.let { DetailRow("Barcode", it) }
                    p.notes?.let { DetailRow("Notes", it) }
                }
                if (p.outcome == "active") {
                    ExpiryXPrimaryButton(
                        text = "Mark as consumed",
                        onClick = { viewModel.markProductOutcome(p, "consumed") }
                    )
                    ExpiryXSecondaryButton(
                        text = "Mark as expired / discarded",
                        onClick = { viewModel.markProductOutcome(p, "expired_discarded") }
                    )
                }
            }
        }
    }
}

@Composable
internal fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsumerAnalyticsScreen(
    onBack: () -> Unit,
    viewModel: ConsumerViewModel = hiltViewModel()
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
                title = { Text("Consumer analytics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val analytics = state.analytics
        when {
            state.isLoading && analytics == null -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && analytics == null -> ErrorStateView(state.error!!, { viewModel.loadAnalytics() }, Modifier.padding(padding))
            analytics != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.screenHorizontal),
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
                    MetricTile("Tracked", analytics.totalTracked.toString(), Modifier.weight(1f))
                    MetricTile("Consumed", analytics.consumedBeforeExpiry.toString(), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricTile("Money saved", "$${analytics.moneySavedOnDeals}", Modifier.weight(1f), accentColor = MaterialTheme.colorScheme.primary)
                    MetricTile("Expired", analytics.expiredCount.toString(), Modifier.weight(1f), accentColor = if (analytics.expiredCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricTile("Est. wastage", "$${analytics.estimatedWastage}", Modifier.weight(1f))
                    MetricTile("Expiring soon", analytics.activeExpiringSoon.toString(), Modifier.weight(1f))
                }
                ExpiryXCard {
                    val rate = (analytics.wasteReductionRatePct.toFloatOrNull() ?: 0f).coerceIn(0f, 100f)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Waste-reduction progress", style = MaterialTheme.typography.titleMedium)
                        Text("${analytics.wasteReductionRatePct}%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    LinearProgressIndicator(
                        progress = { rate / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "${analytics.discountedOrdersCount} discounted reservation(s) · $${analytics.estimatedValueConsumed} consumed before expiry",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ExpiryXCard {
                    val health = analytics.pantryHealthScore.coerceIn(0, 100)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pantry health score", style = MaterialTheme.typography.titleMedium)
                        Text("$health / 100", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    LinearProgressIndicator(
                        progress = { health / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    analytics.monthlyComparison?.let { mc ->
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            "This month (${mc.currentMonth}): ${mc.consumedCurrentMonth} saved, ${mc.expiredCurrentMonth} expired, $${mc.savingsCurrentMonth} saved on deals",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (analytics.expiryDistribution.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Expiry distribution", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = analytics.expiryDistribution.map {
                                ChartBarItem(it.label, it.count.toFloat())
                            }
                        )
                    }
                }
                if (analytics.monthlyTrends.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Monthly consumption trends", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = analytics.monthlyTrends.map {
                                ChartBarItem(it.month, it.consumedCount.toFloat())
                            }
                        )
                    }
                }
                if (analytics.categoryDistribution.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Category distribution", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = analytics.categoryDistribution.map {
                                ChartBarItem(it.category, it.count.toFloat())
                            }
                        )
                    }
                }
                if (analytics.monthlyTrends.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Monthly expiry trends", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        SimpleBarChart(
                            items = analytics.monthlyTrends.map {
                                ChartBarItem(it.month, (it.expiringCount + it.expiredCount).toFloat())
                            }
                        )
                    }
                }
            }
        }
    }
}
