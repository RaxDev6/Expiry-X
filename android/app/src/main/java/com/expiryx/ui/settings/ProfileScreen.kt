package com.expiryx.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.FirebaseUserInfo
import com.expiryx.core.NetworkResult
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SessionManager
import com.expiryx.core.SessionState
import com.expiryx.core.SyncEventTypes
import com.expiryx.data.remote.dto.NotificationPreferenceDto
import com.expiryx.data.repository.AuthRepository
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.theme.Spacing
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val authRepository: AuthRepository,
    private val firebaseAuthManager: FirebaseAuthManager,
    private val notificationRepository: NotificationRepository,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {

    val sessionFlow = sessionManager.sessionFlow
    val firebaseUserFlow: StateFlow<FirebaseUserInfo?> = firebaseAuthManager.currentUser
    val themeModeFlow = sessionManager.themeModeFlow

    private val _prefs = MutableStateFlow<NotificationPreferenceDto?>(null)
    val prefs: StateFlow<NotificationPreferenceDto?> = _prefs.asStateFlow()

    private val _privacyMessage = MutableStateFlow<String?>(null)
    val privacyMessage: StateFlow<String?> = _privacyMessage.asStateFlow()

    private val _activeSessionCount = MutableStateFlow<Int?>(null)
    val activeSessionCount: StateFlow<Int?> = _activeSessionCount.asStateFlow()

    private var hasLoadedPrefs = false

    init {
        viewModelScope.launch {
            realtimeSyncClient.events
                .filter { it.eventType == SyncEventTypes.PROFILE_UPDATED }
                .debounce(300L)
                .collect {
                    if (hasLoadedPrefs) loadPrefs()
                }
        }
        viewModelScope.launch {
            realtimeSyncClient.reconnected.collect {
                if (hasLoadedPrefs) loadPrefs()
            }
        }
    }

    fun loadPrefs() {
        hasLoadedPrefs = true
        viewModelScope.launch {
            val res = notificationRepository.getPreferences()
            if (res is NetworkResult.Success) _prefs.value = res.data
            val sessions = notificationRepository.getActiveSessions()
            if (sessions is NetworkResult.Success) _activeSessionCount.value = sessions.data.size
        }
    }

    fun exportData() {
        viewModelScope.launch {
            when (val res = notificationRepository.exportMyData()) {
                is NetworkResult.Success -> _privacyMessage.value = "Data export ready (${res.data.keys.size} sections exported via secure API)."
                is NetworkResult.Error -> _privacyMessage.value = res.message
            }
        }
    }

    fun revokeAllSessions() {
        viewModelScope.launch {
            when (val res = notificationRepository.revokeAllSessions()) {
                is NetworkResult.Success -> {
                    _privacyMessage.value = res.data.message
                    _activeSessionCount.value = 0
                }
                is NetworkResult.Error -> _privacyMessage.value = res.message
            }
        }
    }

    fun deleteAccount(confirmation: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            when (val res = notificationRepository.deleteAccount(confirmation)) {
                is NetworkResult.Success -> {
                    sessionManager.clearSession()
                    onDeleted()
                }
                is NetworkResult.Error -> _privacyMessage.value = res.message
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { sessionManager.setThemeMode(mode) }
    }

    fun togglePush(enabled: Boolean) {
        updatePref { it.copy(pushEnabled = enabled) }
    }

    fun toggleNearbyDeals(enabled: Boolean) {
        updatePref { it.copy(nearbyDealsEnabled = enabled) }
    }

    fun toggleSavedOfferAlerts(enabled: Boolean) {
        updatePref { it.copy(savedOfferAlertsEnabled = enabled) }
    }

    fun toggleInventoryWarnings(enabled: Boolean) {
        updatePref { it.copy(inventoryWarningsEnabled = enabled) }
    }

    fun toggleDailyDigest(enabled: Boolean) {
        updatePref { it.copy(dailyDigestEnabled = enabled) }
    }

    fun toggleDealUpdates(enabled: Boolean) {
        updatePref { it.copy(dealUpdatesEnabled = enabled) }
    }

    fun toggleReminderDay(day: Int) {
        val current = _prefs.value ?: return
        val next = current.reminderDays.toMutableSet()
        if (!next.remove(day)) next.add(day)
        if (next.isEmpty()) next.add(0)
        updatePref { it.copy(reminderDays = next.sortedDescending()) }
    }

    private fun updatePref(transform: (NotificationPreferenceDto) -> NotificationPreferenceDto) {
        val current = _prefs.value ?: return
        val updated = transform(current)
        _prefs.value = updated
        viewModelScope.launch { notificationRepository.updatePreferences(updated) }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            firebaseAuthManager.signOut()
            authRepository.logout()
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onLoggedOut: () -> Unit,
    onSwitchProfile: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val session by viewModel.sessionFlow.collectAsStateWithLifecycle(initialValue = SessionState())
    val fbUser by viewModel.firebaseUserFlow.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val privacyMessage by viewModel.privacyMessage.collectAsStateWithLifecycle()
    val sessionCount by viewModel.activeSessionCount.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.loadPrefs() }

    Scaffold(topBar = { TopAppBar(title = { Text("Profile & Settings") }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            ExpiryXCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    val photo = fbUser?.photoUrl
                    val displayName = fbUser?.displayName ?: session.displayName ?: "ExpiryX User"
                    val email = fbUser?.email?.ifBlank { null } ?: session.email.orEmpty()
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!photo.isNullOrBlank()) {
                            AsyncImage(
                                model = photo,
                                contentDescription = displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = displayName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(displayName, style = MaterialTheme.typography.headlineSmall)
                        if (email.isNotBlank()) {
                            Text(email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    "Active profile role: ${session.role?.replaceFirstChar { it.uppercase() } ?: "-"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(Spacing.sm))
                OutlinedButton(onClick = onSwitchProfile) {
                    Text("Switch Profile / Add Profile")
                }
            }
            ExpiryXCard {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }
            prefs?.let { p ->
                ExpiryXCard {
                    Text("Notification preferences", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Push expiry reminders", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Default schedule: ${p.reminderDays.joinToString(", ")} days before",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.pushEnabled, onCheckedChange = { viewModel.togglePush(it) })
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        listOf(7 to "7d", 3 to "3d", 1 to "1d", 0 to "Today").forEach { (day, label) ->
                            FilterChip(
                                selected = day in p.reminderDays,
                                onClick = { viewModel.toggleReminderDay(day) },
                                label = { Text(label) }
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Daily digest", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "One summary per day of items expiring within 7 days",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.dailyDigestEnabled, onCheckedChange = { viewModel.toggleDailyDigest(it) })
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Deal updates", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Deal expirations, deactivations and alerts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.dealUpdatesEnabled, onCheckedChange = { viewModel.toggleDealUpdates(it) })
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("New nearby deals", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Within ${p.dealRadiusKm.toInt()} km of selected area",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.nearbyDealsEnabled, onCheckedChange = { viewModel.toggleNearbyDeals(it) })
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Saved offer updates", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Price changes & expiration reminders",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.savedOfferAlertsEnabled, onCheckedChange = { viewModel.toggleSavedOfferAlerts(it) })
                    }
                    if (session.role == "seller") {
                        HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.sm))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Inventory warnings", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Critical near-expiry & undiscounted batch alerts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = p.inventoryWarningsEnabled, onCheckedChange = { viewModel.toggleInventoryWarnings(it) })
                        }
                    }
                }
            }
            ExpiryXCard {
                Text("Privacy & Account", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    "Active sessions: ${sessionCount ?: "-"}. Exact location is never exposed to sellers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                privacyMessage?.let {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(Spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(onClick = { viewModel.exportData() }) { Text("Export data") }
                    OutlinedButton(onClick = { viewModel.revokeAllSessions() }) { Text("Revoke sessions") }
                }
                Spacer(Modifier.height(Spacing.xs))
                TextButton(
                    onClick = { showDeleteDialog = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete account permanently")
                }
            }
            ExpiryXSecondaryButton(
                text = "Sign out",
                onClick = { viewModel.logout(onLoggedOut) }
            )
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text("This permanently deletes your account and data. Type DELETE to confirm.")
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it },
                        singleLine = true,
                        label = { Text("Confirmation") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deleteConfirmText.trim().equals("DELETE", ignoreCase = true),
                    onClick = {
                        showDeleteDialog = false
                        viewModel.deleteAccount(deleteConfirmText, onLoggedOut)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
    }
}
