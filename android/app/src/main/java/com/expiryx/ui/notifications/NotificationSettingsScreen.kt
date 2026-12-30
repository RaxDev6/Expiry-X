package com.expiryx.ui.notifications

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.data.remote.dto.DeviceTokenDto
import com.expiryx.data.remote.dto.NotificationPreferenceDto
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.LoadingStateView
import com.expiryx.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationSettingsUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val prefs: NotificationPreferenceDto? = null,
    val devices: List<DeviceTokenDto> = emptyList(),
    val error: String? = null,
    val message: String? = null
)

@HiltViewModel
class NotificationSettingsViewModel @Inject constructor(
    private val repo: NotificationRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(NotificationSettingsUiState())
    val uiState: StateFlow<NotificationSettingsUiState> = _uiState.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val prefRes = repo.getPreferences()
            val devRes = repo.getDevices()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                prefs = if (prefRes is NetworkResult.Success) prefRes.data else _uiState.value.prefs,
                devices = if (devRes is NetworkResult.Success) devRes.data else emptyList(),
                error = if (prefRes is NetworkResult.Error) prefRes.message else null
            )
        }
    }

    fun updateLocal(transform: (NotificationPreferenceDto) -> NotificationPreferenceDto) {
        val current = _uiState.value.prefs ?: return
        _uiState.value = _uiState.value.copy(prefs = transform(current), message = null, error = null)
    }

    fun save() {
        val current = _uiState.value.prefs ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null, message = null)
            when (val res = repo.updatePreferences(current)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    prefs = res.data,
                    message = "Notification preferences saved"
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = res.message
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    viewModel: NotificationSettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotificationPermission = granted }

    LaunchedEffect(Unit) { viewModel.load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notification Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val prefs = state.prefs
        if (state.isLoading && prefs == null) {
            LoadingStateView(modifier = Modifier.padding(padding))
        } else if (prefs != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                // Android system permission card (Android 13+)
                if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ExpiryXCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                        ) {
                            Icon(Icons.Outlined.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Column(Modifier.weight(1f)) {
                                Text("System notifications disabled", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Allow Android notifications to receive expiry alerts on time.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedButton(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                Text("Allow")
                            }
                            TextButton(onClick = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                    )
                                }
                            }) { Text("Settings") }
                        }
                    }
                }

                // Channels & Categories
                ExpiryXCard {
                    Text("Notification Channels", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.xs))
                    PrefSwitchRow("Push notifications", "Receive alerts on this device", prefs.pushEnabled) { v ->
                        viewModel.updateLocal { it.copy(pushEnabled = v) }
                    }
                    PrefSwitchRow("Expiry alerts", "Upcoming expiry & expired product reminders", prefs.expiryAlertsEnabled) { v ->
                        viewModel.updateLocal { it.copy(expiryAlertsEnabled = v) }
                    }
                    PrefSwitchRow("Low-stock alerts", "Inventory below your configured threshold", prefs.lowStockAlertsEnabled) { v ->
                        viewModel.updateLocal { it.copy(lowStockAlertsEnabled = v) }
                    }
                    PrefSwitchRow("Deal & offer alerts", "Saved deals or offers ending soon", prefs.dealAlertsEnabled) { v ->
                        viewModel.updateLocal { it.copy(dealAlertsEnabled = v) }
                    }
                    PrefSwitchRow("Daily digest", "Single summary of items needing attention", prefs.dailyDigestEnabled) { v ->
                        viewModel.updateLocal { it.copy(dailyDigestEnabled = v) }
                    }
                    PrefSwitchRow("Email notifications", "Receive summaries via registered email", prefs.emailEnabled) { v ->
                        viewModel.updateLocal { it.copy(emailEnabled = v) }
                    }
                    PrefSwitchRow("Promotional updates", "Optional platform announcements & tips", prefs.promotionalEnabled) { v ->
                        viewModel.updateLocal { it.copy(promotionalEnabled = v) }
                    }
                }

                // Reminder intervals
                ExpiryXCard {
                    Text("Reminder Intervals", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "Choose how many days before expiry you want reminders:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    val availableDays = listOf(0, 1, 3, 7, 14, 30)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(availableDays) { day ->
                            val selected = prefs.reminderDays.contains(day)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    viewModel.updateLocal { cur ->
                                        val next = cur.reminderDays.toMutableSet()
                                        if (selected && next.size > 1) next.remove(day) else next.add(day)
                                        cur.copy(reminderDays = next.sortedDescending())
                                    }
                                },
                                label = { Text(if (day == 0) "Same day" else "${day}d") }
                            )
                        }
                    }
                }

                // Quiet hours
                ExpiryXCard {
                    PrefSwitchRow(
                        "Quiet hours",
                        "Pause push notifications overnight (HH:MM, local time)",
                        prefs.quietHoursEnabled
                    ) { v ->
                        viewModel.updateLocal { it.copy(quietHoursEnabled = v) }
                    }
                    if (prefs.quietHoursEnabled) {
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            ExpiryXTextField(
                                value = prefs.quietHoursStart,
                                onValueChange = { v -> viewModel.updateLocal { it.copy(quietHoursStart = v) } },
                                label = "Start (HH:MM)",
                                modifier = Modifier.weight(1f)
                            )
                            ExpiryXTextField(
                                value = prefs.quietHoursEnd,
                                onValueChange = { v -> viewModel.updateLocal { it.copy(quietHoursEnd = v) } },
                                label = "End (HH:MM)",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Registered devices count
                if (state.devices.isNotEmpty()) {
                    ExpiryXCard {
                        Text("Registered Devices (${state.devices.size})", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(Spacing.xs))
                        state.devices.forEach { dev ->
                            Text(
                                "• ${dev.deviceLabel ?: dev.platform.replaceFirstChar { it.uppercase() }} (${dev.maskedToken})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                state.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                ExpiryXPrimaryButton(
                    text = "Save preferences",
                    loading = state.isSaving,
                    onClick = { viewModel.save() }
                )
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
}

@Composable
private fun PrefSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
