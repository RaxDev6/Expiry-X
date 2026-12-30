package com.expiryx.ui.consumer

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.expiryx.core.DateUtils
import com.expiryx.data.remote.dto.ConsumerPreferenceDto
import com.expiryx.data.remote.dto.DealDto
import com.expiryx.data.remote.dto.NearbyShopDto
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverDealsScreen(
    onOpenDeal: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenOrders: () -> Unit,
    onOpenPreferences: () -> Unit = {},
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("discount") }
    var activeTab by remember { mutableIntStateOf(0) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var selectedShop by remember { mutableStateOf<NearbyShopDto?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) {
            viewModel.refreshDeviceLocation()
        }
    }

    LaunchedEffect(Unit) { viewModel.loadInitialMarketplace() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Smart Deals")
                        state.locationLabel?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showLocationDialog = true }) {
                        Icon(Icons.Outlined.MyLocation, contentDescription = "Location")
                    }
                    IconButton(onClick = onOpenPreferences) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Preferences")
                    }
                    IconButton(onClick = onOpenFavorites) {
                        Icon(Icons.Outlined.FavoriteBorder, contentDescription = "Favorites")
                    }
                    IconButton(onClick = onOpenOrders) {
                        Icon(Icons.Outlined.ReceiptLong, contentDescription = "Orders")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = activeTab) {
                listOf("Deals", "For You", "Nearby Shops").forEachIndexed { idx, label ->
                    Tab(
                        selected = activeTab == idx,
                        onClick = {
                            activeTab = idx
                            if (idx == 1) viewModel.loadRecommendations()
                            if (idx == 2) viewModel.loadNearbyShops()
                        },
                        text = { Text(label, maxLines = 1) }
                    )
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            AnimatedContent(targetState = activeTab, label = "discover_tab") { tab ->
                when (tab) {
                    0 -> AllDealsTab(
                        state = state,
                        search = search,
                        sortBy = sortBy,
                        onSearchChange = {
                            search = it
                            viewModel.loadDeals(search = it.ifBlank { null }, sortBy = sortBy)
                        },
                        onCategorySelect = { catId ->
                            viewModel.loadDeals(
                                search = search.ifBlank { null },
                                categoryId = if (state.selectedCategoryId == catId) null else catId,
                                sortBy = sortBy
                            )
                        },
                        onSortChange = { key ->
                            sortBy = key
                            if (key == "distance" && !viewModel.hasLocationPermission() && state.preferences.manualLatitude == null) {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    )
                                )
                            } else {
                                viewModel.loadDeals(search = search.ifBlank { null }, sortBy = key)
                            }
                        },
                        onOpenDeal = onOpenDeal,
                        onToggleFav = viewModel::toggleFavorite,
                        onRetry = { viewModel.loadDeals() }
                    )
                    1 -> PersonalizedTab(
                        state = state,
                        onOpenDeal = onOpenDeal,
                        onToggleFav = viewModel::toggleFavorite,
                        onOpenPreferences = onOpenPreferences
                    )
                    else -> NearbyShopsTab(
                        shops = state.shops,
                        onSelectShop = { shop ->
                            selectedShop = shop
                            viewModel.loadShopDeals(shop.sellerUserId)
                        },
                        onUseLocation = {
                            if (viewModel.hasLocationPermission()) {
                                viewModel.refreshDeviceLocation()
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    )
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    if (showLocationDialog) {
        ManualLocationDialog(
            initialPrefs = state.preferences,
            onDismiss = { showLocationDialog = false },
            onUseGps = {
                showLocationDialog = false
                if (viewModel.hasLocationPermission()) {
                    viewModel.refreshDeviceLocation()
                } else {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        )
                    )
                }
            },
            onSaveManual = { name, lat, lon, radius ->
                showLocationDialog = false
                viewModel.savePreferences(
                    state.preferences.copy(
                        manualLocationName = name,
                        manualLatitude = lat,
                        manualLongitude = lon,
                        searchRadiusKm = radius
                    )
                )
            }
        )
    }

    selectedShop?.let { shop ->
        ModalBottomSheet(onDismissRequest = { selectedShop = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Text(shop.businessName, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${shop.businessCategory} · ${shop.businessAddress}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                if (state.shopDeals.isEmpty()) {
                    Text(
                        "Loading active deals from this shop...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        modifier = Modifier.heightIn(max = 380.dp)
                    ) {
                        items(state.shopDeals, key = { it.id }) { deal ->
                            DealListCard(
                                deal = deal,
                                onClick = {
                                    selectedShop = null
                                    onOpenDeal(deal.id)
                                },
                                onToggleFav = { viewModel.toggleFavorite(deal.id) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }
}

@Composable
private fun AllDealsTab(
    state: DiscoverUiState,
    search: String,
    sortBy: String,
    onSearchChange: (String) -> Unit,
    onCategorySelect: (String) -> Unit,
    onSortChange: (String) -> Unit,
    onOpenDeal: (String) -> Unit,
    onToggleFav: (String) -> Unit,
    onRetry: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            ExpiryXTextField(
                value = search,
                onValueChange = onSearchChange,
                label = "Search near-expiry deals",
                trailingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) }
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val sortOptions = listOf(
                    "discount" to "Best discount",
                    "distance" to "Nearest",
                    "price_asc" to "Lowest price",
                    "expiry" to "Expiring soon"
                )
                items(sortOptions) { (key, label) ->
                    FilterChip(
                        selected = sortBy == key,
                        onClick = { onSortChange(key) },
                        label = { Text(label) }
                    )
                }
            }
            if (state.categories.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(state.categories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = state.selectedCategoryId == cat.id,
                            onClick = { onCategorySelect(cat.id) },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        when {
            state.isLoading && state.deals.isEmpty() -> LoadingStateView()
            state.error != null && state.deals.isEmpty() -> ErrorStateView(state.error, onRetry)
            state.deals.isEmpty() -> EmptyStateView(
                title = "No active deals right now",
                subtitle = "Verified sellers publish discounted near-expiry products here as stock approaches expiry."
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.deals, key = { it.id }) { deal ->
                    DealListCard(
                        deal = deal,
                        onClick = { onOpenDeal(deal.id) },
                        onToggleFav = { onToggleFav(deal.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonalizedTab(
    state: DiscoverUiState,
    onOpenDeal: (String) -> Unit,
    onToggleFav: (String) -> Unit,
    onOpenPreferences: () -> Unit
) {
    val feed = state.personalized
    if (feed == null || (feed.recommendedForYou.isEmpty() && feed.budgetFriendly.isEmpty() && feed.recentlyViewed.isEmpty())) {
        EmptyStateView(
            title = "Personalize your deals",
            subtitle = "Choose preferred categories, budget cap, and search area to unlock tailored near-expiry offers.",
            actionLabel = "Set preferences",
            onAction = onOpenPreferences
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (feed.recommendedForYou.isNotEmpty()) {
            item { Text("Recommended for you", style = MaterialTheme.typography.titleMedium) }
            items(feed.recommendedForYou, key = { "rec_${it.id}" }) { deal ->
                DealListCard(deal, { onOpenDeal(deal.id) }, { onToggleFav(deal.id) })
            }
        }
        if (feed.nearbyDeals.isNotEmpty()) {
            item { Text("Nearby offers", style = MaterialTheme.typography.titleMedium) }
            items(feed.nearbyDeals, key = { "near_${it.id}" }) { deal ->
                DealListCard(deal, { onOpenDeal(deal.id) }, { onToggleFav(deal.id) })
            }
        }
        if (feed.budgetFriendly.isNotEmpty()) {
            item { Text("Budget-friendly picks", style = MaterialTheme.typography.titleMedium) }
            items(feed.budgetFriendly, key = { "bud_${it.id}" }) { deal ->
                DealListCard(deal, { onOpenDeal(deal.id) }, { onToggleFav(deal.id) })
            }
        }
        if (feed.recentlyViewed.isNotEmpty()) {
            item { Text("Recently viewed", style = MaterialTheme.typography.titleMedium) }
            items(feed.recentlyViewed, key = { "view_${it.id}" }) { deal ->
                DealListCard(deal, { onOpenDeal(deal.id) }, { onToggleFav(deal.id) })
            }
        }
    }
}

@Composable
private fun NearbyShopsTab(
    shops: List<NearbyShopDto>,
    onSelectShop: (NearbyShopDto) -> Unit,
    onUseLocation: () -> Unit
) {
    val context = LocalContext.current
    if (shops.isEmpty()) {
        EmptyStateView(
            title = "No participating shops found",
            subtitle = "Enable location or pick an area manually to discover nearby stores with active offers.",
            actionLabel = "Use my location",
            onAction = onUseLocation
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        items(shops, key = { it.sellerUserId }) { shop ->
            ExpiryXCard(onClick = { onSelectShop(shop) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(shop.businessName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            shop.businessCategory + if (shop.verificationStatus == "approved") " · Verified" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            shop.businessAddress,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusPill(
                        label = "${shop.activeDealsCount} deals",
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer
                    )
                }
                Spacer(Modifier.height(Spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        buildString {
                            append("Up to ${shop.maxDiscountPct.toDouble().toInt()}% off")
                            shop.distanceKm?.let { append(" · $it km") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (shop.latitude != null && shop.longitude != null) {
                        TextButton(
                            onClick = {
                                val uri = Uri.parse(
                                    "geo:${shop.latitude},${shop.longitude}?q=${shop.latitude},${shop.longitude}(${Uri.encode(shop.businessName)})"
                                )
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }
                        ) {
                            Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Directions")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualLocationDialog(
    initialPrefs: ConsumerPreferenceDto,
    onDismiss: () -> Unit,
    onUseGps: () -> Unit,
    onSaveManual: (String?, Double?, Double?, Double) -> Unit
) {
    var name by remember { mutableStateOf(initialPrefs.manualLocationName ?: "") }
    var latText by remember { mutableStateOf(initialPrefs.manualLatitude?.toString() ?: "") }
    var lonText by remember { mutableStateOf(initialPrefs.manualLongitude?.toString() ?: "") }
    var radiusText by remember { mutableStateOf(initialPrefs.searchRadiusKm.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Discovery location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    "Your exact location is never shared with sellers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ExpiryXSecondaryButton(text = "Use device GPS", onClick = onUseGps)
                HorizontalDivider()
                ExpiryXTextField(name, { name = it }, "Area / city label")
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ExpiryXTextField(latText, { latText = it }, "Latitude", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                    ExpiryXTextField(lonText, { lonText = it }, "Longitude", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                }
                ExpiryXTextField(radiusText, { radiusText = it }, "Search radius (km)", keyboardType = KeyboardType.Decimal)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSaveManual(
                    name.ifBlank { null },
                    latText.toDoubleOrNull(),
                    lonText.toDoubleOrNull(),
                    (radiusText.toDoubleOrNull() ?: 10.0).coerceIn(1.0, 200.0)
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DealListCard(
    deal: DealDto,
    onClick: () -> Unit,
    onToggleFav: () -> Unit
) {
    ExpiryXCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!deal.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = deal.imageUrl,
                        contentDescription = deal.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Outlined.LocalOffer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        label = "${deal.discountPercentage.toDouble().toInt()}% OFF",
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer
                    )
                    deal.categoryName?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(deal.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    deal.sellerName + if (deal.sellerVerified) " · Verified" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Spacing.xs))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("$${deal.discountedPrice}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "$${deal.originalPrice}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough
                    )
                }
                Text(
                    "${deal.availableQuantity} left · Expires ${deal.expiryDate} (${DateUtils.formatDaysLabel(deal.daysUntilExpiry)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                deal.distanceKm?.let {
                    Text("$it km away · ${deal.sellerAddress}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onToggleFav) {
                Icon(
                    imageVector = if (deal.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Save deal",
                    tint = if (deal.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DealDetailScreen(
    dealId: String,
    onBack: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var qty by remember { mutableStateOf("1") }
    LaunchedEffect(dealId) {
        viewModel.startRealtimeSync()
        viewModel.loadDeal(dealId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Deal details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val deal = state.selectedDeal
        when {
            state.isLoading && deal == null -> LoadingStateView(modifier = Modifier.padding(padding))
            deal != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                if (!deal.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = deal.imageUrl,
                        contentDescription = deal.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(MaterialTheme.shapes.large)
                    )
                }
                ExpiryXCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            label = "${deal.discountPercentage.toDouble().toInt()}% OFF",
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
                            bg = MaterialTheme.colorScheme.primaryContainer
                        )
                        ExpiryStatusBadge(deal.status)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(deal.title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "${deal.sellerName}${if (deal.sellerVerified) " · Verified" else ""} · ${deal.sellerAddress}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(Spacing.md))
                    DetailRow("Original price", "$${deal.originalPrice}")
                    DetailRow("Deal price", "$${deal.discountedPrice}")
                    deal.savingsAmount?.let { DetailRow("You save", "$$it") }
                    DetailRow("Available", deal.availableQuantity)
                    DetailRow("Expiry date", "${deal.expiryDate} (${DateUtils.formatDaysLabel(deal.daysUntilExpiry)})")
                    DetailRow("Offer valid until", deal.validUntil.take(10))
                    DetailRow("Fulfillment", deal.fulfillmentType.replaceFirstChar { it.uppercase() })
                    deal.distanceKm?.let { DetailRow("Distance", "$it km") }
                    deal.description?.let {
                        Spacer(Modifier.height(Spacing.sm))
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (deal.sellerLatitude != null && deal.sellerLongitude != null) {
                        Spacer(Modifier.height(Spacing.sm))
                        OutlinedButton(onClick = {
                            val uri = Uri.parse(
                                "geo:${deal.sellerLatitude},${deal.sellerLongitude}?q=${deal.sellerLatitude},${deal.sellerLongitude}(${Uri.encode(deal.sellerName)})"
                            )
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }) {
                            Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Get directions")
                        }
                    }
                }
                ExpiryXTextField(qty, { qty = it }, "Reservation quantity", keyboardType = KeyboardType.Decimal)
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                ExpiryXPrimaryButton(
                    text = "Reserve for pickup (no payment yet)",
                    loading = state.isLoading,
                    enabled = deal.status == "active" && deal.daysUntilExpiry >= 0,
                    onClick = { viewModel.placeOrder(deal.id, qty.ifBlank { "1" }) }
                )
                ExpiryXSecondaryButton(
                    text = if (deal.isFavorite) "Remove from favorites" else "Save to favorites",
                    onClick = { viewModel.toggleFavorite(deal.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConsumerPreferencesScreen(
    onBack: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedCats by remember { mutableStateOf<Set<String>>(emptySet()) }
    var budget by remember { mutableStateOf("") }
    var locName by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("10") }

    LaunchedEffect(Unit) { viewModel.loadPreferences() }
    LaunchedEffect(state.preferences) {
        selectedCats = state.preferences.preferredCategoryIds.toSet()
        budget = state.preferences.maxBudget ?: ""
        locName = state.preferences.manualLocationName ?: ""
        radius = state.preferences.searchRadiusKm.toString()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Deal preferences") },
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
            Text(
                "Basic recommendations never require sensitive personal information.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ExpiryXCard {
                Text("Preferred categories", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.sm))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    state.categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCats.contains(cat.id),
                            onClick = {
                                selectedCats = if (selectedCats.contains(cat.id)) selectedCats - cat.id else selectedCats + cat.id
                            },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
            ExpiryXTextField(budget, { budget = it }, "Max budget per deal (optional)", keyboardType = KeyboardType.Decimal)
            ExpiryXTextField(locName, { locName = it }, "Preferred area / city label")
            ExpiryXTextField(radius, { radius = it }, "Nearby radius (km)", keyboardType = KeyboardType.Decimal)
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            ExpiryXPrimaryButton(
                text = "Save preferences",
                loading = state.isLoading,
                onClick = {
                    viewModel.savePreferences(
                        state.preferences.copy(
                            preferredCategoryIds = selectedCats.toList(),
                            maxBudget = budget.ifBlank { null },
                            manualLocationName = locName.ifBlank { null },
                            searchRadiusKm = (radius.toDoubleOrNull() ?: 10.0).coerceIn(1.0, 200.0)
                        ),
                        onSaved = onBack
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    onOpenDeal: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadFavorites() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved deals") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                }
            )
        }
    ) { padding ->
        if (state.favorites.isEmpty()) {
            EmptyStateView("No saved deals", "Tap the heart icon on any deal to save it here.", modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.favorites, key = { it.id }) { deal ->
                    DealListCard(deal, { onOpenDeal(deal.id) }, { viewModel.toggleFavorite(deal.id) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsumerOrdersScreen(
    onBack: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadOrders() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My reservations") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                }
            )
        }
    ) { padding ->
        if (state.orders.isEmpty()) {
            EmptyStateView("No orders yet", "Your near-expiry reservations will appear here.", modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.orders, key = { it.id }) { order ->
                    ExpiryXCard {
                        Text(order.itemName, style = MaterialTheme.typography.titleMedium)
                        Text("${order.sellerName ?: "Store"} · Qty ${order.quantity}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DetailRow("Total", "$${order.totalPrice}")
                        DetailRow("Status", order.status.replace("_", " ").replaceFirstChar { it.uppercase() })
                    }
                }
            }
        }
    }
}
