package com.expiryx.ui.seller

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.core.DateUtils
import com.expiryx.data.remote.dto.*
import com.expiryx.ui.components.*
import com.expiryx.ui.consumer.DetailRow
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerIntelligenceScreen(
    onBack: () -> Unit,
    onCreateDeal: (String) -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Discounts", "Near-Expiry", "Offers", "Waste")

    LaunchedEffect(Unit) { viewModel.loadIntelligence() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Expiry Intelligence") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadIntelligence() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        val intel = state.intelligence
        when {
            state.isLoading && intel == null -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && intel == null -> ErrorStateView(state.error!!, { viewModel.loadIntelligence() }, Modifier.padding(padding))
            intel != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("At-risk value", "$${intel.nearExpiryValueAtRisk}", Modifier.weight(1f), accentColor = MaterialTheme.colorScheme.primary)
                        MetricTile("Potential recovery", "$${intel.potentialRecoveryValue}", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricTile("Critical / Urgent", "${intel.criticalCount + intel.urgentCount}", Modifier.weight(1f))
                        MetricTile("Expired value", "$${intel.expiredValue}", Modifier.weight(1f), accentColor = if (intel.expiredCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                TabRow(selectedTabIndex = activeTab) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = activeTab == idx,
                            onClick = { activeTab = idx },
                            text = { Text(label, maxLines = 1) }
                        )
                    }
                }
                AnimatedContent(targetState = activeTab, label = "intel_tab") { tab ->
                    when (tab) {
                        0 -> RecommendationsTab(intel.recommendations, onCreateDeal)
                        1 -> NearExpiryReportTab(intel.nearExpiryReport, intel.expiredReport, onCreateDeal) { batchId, qty ->
                            viewModel.applyBatchAction(batchId, "removed_expired", qty)
                        }
                        2 -> OfferPerformanceTab(intel.offerPerformance)
                        else -> WasteAndMovementTab(intel.wasteStats, intel.stockMovement)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendationsTab(
    items: List<DiscountRecommendationDto>,
    onCreateDeal: (String) -> Unit
) {
    if (items.isEmpty()) {
        EmptyStateView(
            title = "No discount suggestions",
            subtitle = "All active batches are either fresh or already protected. Expired or policy-blocked stock is never suggested."
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        items(items, key = { it.batchId }) { rec ->
            ExpiryXCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text(rec.productName, style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        label = "P${rec.priorityScore}",
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer
                    )
                }
                Text(
                    "Batch ${rec.batchNumber} · ${DateUtils.formatDaysLabel(rec.daysUntilExpiry)} · ${rec.quantity} units",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Spacing.sm))
                DetailRow("Suggested discount", "${rec.suggestedDiscountPct}% (range ${rec.recommendedDiscountMin}–${rec.recommendedDiscountMax}%)")
                DetailRow("Suggested price", "$${rec.suggestedPrice} (was $${rec.originalPrice})")
                DetailRow("Floor price", "$${rec.minimumPriceFloor}")
                DetailRow("Est. recovery / loss", "$${rec.estimatedRecoveryValue} / $${rec.estimatedLossIfUnsold}")
                rec.rationale.take(2).forEach { note ->
                    Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(Spacing.sm))
                ExpiryXPrimaryButton(
                    text = if (rec.hasActiveDeal) "Adjust offer" else "Review & publish deal",
                    enabled = rec.canPublishDeal,
                    onClick = { onCreateDeal(rec.batchId) }
                )
            }
        }
    }
}

@Composable
private fun NearExpiryReportTab(
    nearExpiry: List<BatchIntelligenceDto>,
    expired: List<BatchIntelligenceDto>,
    onCreateDeal: (String) -> Unit,
    onRemoveExpired: (String, String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (expired.isNotEmpty()) {
            item { Text("Expired (${expired.size}) — Do Not Sell", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error) }
            items(expired, key = { "exp_${it.batchId}" }) { b ->
                ExpiryXCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${b.productName} · ${b.batchNumber}", style = MaterialTheme.typography.titleSmall)
                        ExpiryStatusBadge("expired")
                    }
                    DetailRow("Qty / Value", "${b.quantity} / $${b.valueAtRisk}")
                    Text(b.recommendedAction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(Spacing.xs))
                    OutlinedButton(onClick = { onRemoveExpired(b.batchId, b.quantity) }) {
                        Text("Remove expired stock")
                    }
                }
            }
        }
        if (nearExpiry.isNotEmpty()) {
            item { Text("Near-Expiry Priority List (${nearExpiry.size})", style = MaterialTheme.typography.titleMedium) }
            items(nearExpiry, key = { "near_${it.batchId}" }) { b ->
                ExpiryXCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${b.productName} · ${b.batchNumber}", style = MaterialTheme.typography.titleSmall)
                        StatusPill(
                            label = b.riskLevel.replaceFirstChar { it.uppercase() },
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
                            bg = MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                    DetailRow("Remaining", "${b.daysUntilExpiry}d (sellable: ${b.effectiveSellableDays}d)")
                    DetailRow("Qty / Value at risk", "${b.quantity} / $${b.valueAtRisk}")
                    Text(b.recommendedAction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (b.isSafeToSell) {
                        Spacer(Modifier.height(Spacing.xs))
                        OutlinedButton(onClick = { onCreateDeal(b.batchId) }) {
                            Text(if (b.hasActiveDeal) "View offer" else "Create discount")
                        }
                    } else {
                        b.safetyBlockedReason?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (nearExpiry.isEmpty() && expired.isEmpty()) {
            item { EmptyStateView("Inventory healthy", "No near-expiry or expired batches detected.") }
        }
    }
}

@Composable
private fun OfferPerformanceTab(offers: List<OfferPerformanceDto>) {
    if (offers.isEmpty()) {
        EmptyStateView("No offer data yet", "Publish near-expiry offers to track views, saves, sell-through, and revenue.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        items(offers, key = { it.dealId }) { offer ->
            ExpiryXCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(offer.title, style = MaterialTheme.typography.titleMedium)
                    ExpiryStatusBadge(offer.status)
                }
                DetailRow("Discount / Suggested", "${offer.discountPercentage}% / ${offer.recommendedDiscountPct ?: "-"}%")
                DetailRow("Views / Saves / Orders", "${offer.viewsCount} / ${offer.savesCount} / ${offer.ordersCount}")
                DetailRow("Sold / Remaining", "${offer.unitsSold} / ${offer.availableQuantity}")
                DetailRow("Sell-through / Conv.", "${offer.sellThroughRatePct}% / ${offer.conversionRatePct}%")
                DetailRow("Revenue", "$${offer.revenueGenerated}")
            }
        }
    }
}

@Composable
private fun WasteAndMovementTab(
    waste: WasteStatsDto,
    movement: List<StockMovementDto>
) {
    LazyColumn(
        contentPadding = PaddingValues(Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        item {
            ExpiryXCard {
                Text("Waste statistics", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.xs))
                DetailRow("Waste rate", "${waste.wasteRatePct}%")
                DetailRow("Expired waste", "${waste.expiredUnits} units ($${waste.expiredValue})")
                DetailRow("Damaged waste", "${waste.damagedUnits} units ($${waste.damagedValue})")
                DetailRow("Removed expired", "${waste.removedUnits} units ($${waste.removedValue})")
                DetailRow("Recovered via deals", "$${waste.recoveredViaDealsValue}")
            }
        }
        if (waste.byCategory.isNotEmpty()) {
            item {
                ExpiryXCard {
                    Text("Waste value by category", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.sm))
                    SimpleBarChart(
                        items = waste.byCategory.map {
                            ChartBarItem(it.category, it.totalWasteValue.toFloatOrNull() ?: 0f)
                        }
                    )
                }
            }
        }
        item { Text("Stock movement (30 days)", style = MaterialTheme.typography.titleMedium) }
        items(movement, key = { it.inventoryId }) { m ->
            ExpiryXCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(m.productName, style = MaterialTheme.typography.titleSmall)
                    StatusPill(
                        label = m.movementStatus.replace("_", " ").replaceFirstChar { it.uppercase() },
                        fg = if (m.movementStatus == "at_risk") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = if (m.movementStatus == "at_risk") MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
                    )
                }
                DetailRow("Current stock", m.currentQuantity)
                DetailRow("Sold / Added / Wasted", "${m.unitsSold30d} / ${m.unitsAdded30d} / ${m.unitsWasted30d}")
                DetailRow("Avg daily sales", m.avgDailySales)
                m.estimatedDaysToSellOut?.let { DetailRow("Est. sell-out", "$it days") }
            }
        }
    }
}
