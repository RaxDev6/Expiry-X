package com.expiryx.ui.seller

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.ui.components.EmptyStateView
import com.expiryx.ui.components.ErrorStateView
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.LoadingStateView
import com.expiryx.ui.components.StatusPill
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerActivityScreen(
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadActivity() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stock Movement History") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.isLoading && state.activityLog.isEmpty() -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && state.activityLog.isEmpty() -> ErrorStateView(
                message = state.error!!,
                onRetry = { viewModel.loadActivity() },
                modifier = Modifier.padding(padding)
            )
            state.activityLog.isEmpty() -> EmptyStateView(
                title = "No stock movement yet",
                subtitle = "Additions, sales, damaged write-offs, expired removals, and deal creation will appear here.",
                icon = Icons.Outlined.History,
                modifier = Modifier.padding(padding)
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                items(state.activityLog, key = { it.id }) { act ->
                    ExpiryXCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(act.inventoryName ?: "Inventory item", style = MaterialTheme.typography.titleSmall)
                            StatusPill(
                                label = act.eventType.replace("_", " ").replaceFirstChar { it.uppercase() },
                                fg = MaterialTheme.colorScheme.onPrimaryContainer,
                                bg = MaterialTheme.colorScheme.primaryContainer
                            )
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        val details = buildList {
                            act.batchNumber?.let { add("Batch $it") }
                            add("Delta: ${act.quantityDelta}")
                            if (act.revenueImpact != "0" && act.revenueImpact != "0.00") {
                                add("Impact: ₹${act.revenueImpact}")
                            }
                        }.joinToString(" · ")
                        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        act.note?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            act.createdAt.take(19).replace("T", " "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
