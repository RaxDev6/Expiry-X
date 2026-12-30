package com.expiryx.ui.consumer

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
import androidx.compose.ui.text.style.TextDecoration
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.core.DateUtils
import com.expiryx.data.remote.dto.DealDto
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverDealsScreen(
    onOpenDeal: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenOrders: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("discount") }

    LaunchedEffect(Unit) { viewModel.loadDeals(sortBy = sortBy) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Discover deals") },
                actions = {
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
            Column(
                modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                ExpiryXTextField(
                    value = search,
                    onValueChange = {
                        search = it
                        viewModel.loadDeals(search = it.ifBlank { null }, sortBy = sortBy)
                    },
                    label = "Search near-expiry deals",
                    trailingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    val sortOptions = listOf("discount" to "Best discount", "price_asc" to "Lowest price", "expiry" to "Expiring soon")
                    items(sortOptions) { (key, label) ->
                        FilterChip(
                            selected = sortBy == key,
                            onClick = {
                                sortBy = key
                                viewModel.loadDeals(search = search.ifBlank { null }, sortBy = key)
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            when {
                state.isLoading && state.deals.isEmpty() -> LoadingStateView()
                state.error != null && state.deals.isEmpty() -> ErrorStateView(state.error!!, { viewModel.loadDeals() })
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
                            onToggleFav = { viewModel.toggleFavorite(deal.id) }
                        )
                    }
                }
            }
        }
    }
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                StatusPill(
                    label = "${deal.discountPercentage.toDouble().toInt()}% OFF",
                    fg = MaterialTheme.colorScheme.onPrimaryContainer,
                    bg = MaterialTheme.colorScheme.primaryContainer
                )
                Spacer(Modifier.height(Spacing.sm))
                Text(deal.title, style = MaterialTheme.typography.titleMedium)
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
                    Text("$it km away · ${deal.sellerAddress}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    var qty by remember { mutableStateOf("1") }
    LaunchedEffect(dealId) { viewModel.loadDeal(dealId) }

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
                ExpiryXCard {
                    Text(deal.title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(Spacing.xs))
                    Text("${deal.sellerName} · ${deal.sellerAddress}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Spacing.md))
                    DetailRow("Original price", "$${deal.originalPrice}")
                    DetailRow("Discount", "${deal.discountPercentage}% off")
                    DetailRow("Deal price", "$${deal.discountedPrice}")
                    DetailRow("Available", deal.availableQuantity)
                    DetailRow("Expiry date", "${deal.expiryDate} (${DateUtils.formatDaysLabel(deal.daysUntilExpiry)})")
                    DetailRow("Fulfillment", deal.fulfillmentType.replaceFirstChar { it.uppercase() })
                    deal.description?.let {
                        Spacer(Modifier.height(Spacing.sm))
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                ExpiryXTextField(qty, { qty = it }, "Reservation quantity")
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                ExpiryXPrimaryButton(
                    text = "Reserve for pickup",
                    loading = state.isLoading,
                    enabled = deal.status == "active",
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
