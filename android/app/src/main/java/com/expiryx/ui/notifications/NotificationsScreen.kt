package com.expiryx.ui.notifications

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SyncEventTypes
import com.expiryx.data.remote.dto.NotificationDto
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationsUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val items: List<NotificationDto> = emptyList()
)

@OptIn(FlowPreview::class)
@HiltViewModel
class NotificationViewModel @Inject constructor(
    private val repo: NotificationRepository,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {
    private val _uiState = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()
    private var hasLoaded = false

    init {
        viewModelScope.launch {
            realtimeSyncClient.events
                .filter { it.eventType == SyncEventTypes.NOTIFICATION_CREATED }
                .debounce(250L)
                .collect {
                    if (hasLoaded) load()
                }
        }
        viewModelScope.launch {
            realtimeSyncClient.reconnected.collect {
                if (hasLoaded) load()
            }
        }
    }

    fun load() {
        hasLoaded = true
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = repo.getNotifications()) {
                is NetworkResult.Success -> _uiState.value = NotificationsUiState(items = res.data)
                is NetworkResult.Error -> _uiState.value = NotificationsUiState(error = res.message)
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
            _uiState.value = _uiState.value.copy(items = _uiState.value.items.map { it.copy(isRead = true) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    onOpenNotification: ((referenceType: String?, referenceId: String?) -> Unit)? = null,
    viewModel: NotificationViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                actions = {
                    if (state.items.any { !it.isRead }) {
                        TextButton(onClick = { viewModel.markAllRead() }) { Text("Mark all read") }
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.isLoading && state.items.isEmpty() -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && state.items.isEmpty() -> ErrorStateView(state.error!!, { viewModel.load() }, Modifier.padding(padding))
            state.items.isEmpty() -> EmptyStateView(
                title = "All caught up",
                subtitle = "Expiry reminders, batch alerts, and order updates will appear here.",
                icon = Icons.Outlined.NotificationsNone,
                modifier = Modifier.padding(padding)
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.items, key = { it.id }) { notif ->
                    ExpiryXCard(
                        onClick = {
                            if (!notif.isRead) viewModel.markRead(notif.id)
                            if (notif.referenceType != null) {
                                onOpenNotification?.invoke(notif.referenceType, notif.referenceId)
                            }
                        },
                        containerColor = if (notif.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Text(notif.title, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(Spacing.xs))
                        Text(notif.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
