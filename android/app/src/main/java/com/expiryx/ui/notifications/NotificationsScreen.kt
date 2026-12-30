package com.expiryx.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.data.remote.dto.NotificationDto
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationsUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val items: List<NotificationDto> = emptyList(),
    val unreadOnly: Boolean = false,
    val typeFilter: String? = null
)

@HiltViewModel
class NotificationViewModel @Inject constructor(
    private val repo: NotificationRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()

    fun load(
        unreadOnly: Boolean = _uiState.value.unreadOnly,
        typeFilter: String? = _uiState.value.typeFilter
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                error = null,
                unreadOnly = unreadOnly,
                typeFilter = typeFilter
            )
            when (val res = repo.getNotifications(unreadOnly = unreadOnly, type = typeFilter)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    items = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun markRead(id: String) {
        viewModelScope.launch {
            repo.markRead(id)
            _uiState.value = _uiState.value.copy(
                items = _uiState.value.items.map { if (it.id == id) it.copy(isRead = true) else it }
            )
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            repo.markAllRead()
            _uiState.value = _uiState.value.copy(
                items = _uiState.value.items.map { it.copy(isRead = true) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    onOpenSettings: () -> Unit = {},
    onOpenReference: (referenceType: String?, referenceId: String?) -> Unit = { _, _ -> },
    viewModel: NotificationViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }

    val filters = listOf(
        Triple("All", false, null),
        Triple("Unread", true, null),
        Triple("Expiry", false, "expiry_reminder"),
        Triple("Expired", false, "expired_alert"),
        Triple("Deals", false, "deal_deactivated"),
        Triple("Stock", false, "system")
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                actions = {
                    if (state.items.any { !it.isRead }) {
                        TextButton(onClick = { viewModel.markAllRead() }) { Text("Mark all read") }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Notification settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                items(filters) { (label, unreadFlag, typeVal) ->
                    val selected = state.unreadOnly == unreadFlag && state.typeFilter == typeVal
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.load(unreadOnly = unreadFlag, typeFilter = typeVal) },
                        label = { Text(label) }
                    )
                }
            }
            when {
                state.isLoading && state.items.isEmpty() -> LoadingStateView()
                state.error != null && state.items.isEmpty() -> ErrorStateView(state.error!!, { viewModel.load() })
                state.items.isEmpty() -> EmptyStateView(
                    title = "All caught up",
                    subtitle = "Expiry reminders, low-stock alerts, saved deals, and updates will appear here.",
                    icon = Icons.Outlined.NotificationsNone
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    items(state.items, key = { it.id }) { notif ->
                        val icon = when (notif.type) {
                            "expired_alert" -> Icons.Outlined.WarningAmber
                            "expiry_reminder" -> Icons.Outlined.Schedule
                            "deal_deactivated" -> Icons.Outlined.LocalOffer
                            "order_update" -> Icons.Outlined.ReceiptLong
                            "system" -> Icons.Outlined.Inventory2
                            else -> Icons.Outlined.Notifications
                        }
                        ExpiryXCard(
                            onClick = {
                                if (!notif.isRead) viewModel.markRead(notif.id)
                                if (notif.referenceType != null && notif.referenceId != null) {
                                    onOpenReference(notif.referenceType, notif.referenceId)
                                }
                            },
                            containerColor = if (notif.isRead) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (notif.type == "expired_alert") {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            notif.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (!notif.isRead) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                        }
                                    }
                                    Text(
                                        notif.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        notif.createdAt.take(16).replace("T", " "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
