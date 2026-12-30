package com.expiryx.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.core.SessionManager
import com.expiryx.core.SessionState
import com.expiryx.data.remote.ConsumerSyncManager
import com.expiryx.data.remote.dto.NotificationPreferenceDto
import com.expiryx.data.remote.dto.ProfileUpdateRequest
import com.expiryx.data.repository.AuthRepository
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.theme.Spacing
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUiState(
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null,
    val fullName: String = "",
    val phone: String = "",
    val timezone: String = java.util.TimeZone.getDefault().id
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val authRepository: AuthRepository,
    private val notificationRepository: NotificationRepository,
    private val syncManager: ConsumerSyncManager
) : ViewModel() {

    val sessionFlow = sessionManager.sessionFlow
    val themeModeFlow = sessionManager.themeModeFlow

    private val _prefs = MutableStateFlow<NotificationPreferenceDto?>(null)
    val prefs: StateFlow<NotificationPreferenceDto?> = _prefs.asStateFlow()

    private val _profileState = MutableStateFlow(ProfileUiState())
    val profileState: StateFlow<ProfileUiState> = _profileState.asStateFlow()

    fun loadProfileAndPrefs() {
        viewModelScope.launch {
            val prefsRes = notificationRepository.getPreferences()
            if (prefsRes is NetworkResult.Success) _prefs.value = prefsRes.data

            val meRes = authRepository.getMe()
            if (meRes is NetworkResult.Success) {
                val u = meRes.data
                _profileState.value = _profileState.value.copy(
                    fullName = u.consumerProfile?.fullName ?: u.displayName,
                    phone = u.phone ?: "",
                    timezone = u.timezone
                )
            }
        }
    }

    fun updateProfileFields(fullName: String? = null, phone: String? = null, timezone: String? = null) {
        _profileState.value = _profileState.value.copy(
            fullName = fullName ?: _profileState.value.fullName,
            phone = phone ?: _profileState.value.phone,
            timezone = timezone ?: _profileState.value.timezone,
            statusMessage = null,
            error = null
        )
    }

    fun saveProfile() {
        val current = _profileState.value
        if (current.fullName.trim().length < 2) {
            _profileState.value = current.copy(error = "Full name must be at least 2 characters")
            return
        }
        viewModelScope.launch {
            _profileState.value = current.copy(isSaving = true, error = null, statusMessage = null)
            val res = authRepository.updateProfile(
                ProfileUpdateRequest(
                    fullName = current.fullName.trim(),
                    phone = current.phone.trim().ifBlank { null },
                    timezone = current.timezone.trim().ifBlank { null }
                )
            )
            when (res) {
                is NetworkResult.Success -> {
                    val u = res.data
                    _profileState.value = _profileState.value.copy(
                        isSaving = false,
                        fullName = u.consumerProfile?.fullName ?: u.displayName,
                        phone = u.phone ?: "",
                        timezone = u.timezone,
                        statusMessage = "Profile updated"
                    )
                }
                is NetworkResult.Error -> _profileState.value = _profileState.value.copy(
                    isSaving = false,
                    error = res.message
                )
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { sessionManager.setThemeMode(mode) }
    }

    fun togglePush(enabled: Boolean) {
        val current = _prefs.value ?: return
        val updated = current.copy(pushEnabled = enabled)
        _prefs.value = updated
        viewModelScope.launch { notificationRepository.updatePreferences(updated) }
    }

    fun toggleReminderDay(day: Int) {
        val current = _prefs.value ?: return
        val nextDays = current.reminderDays.toMutableSet().apply {
            if (!add(day)) remove(day)
        }.sorted()
        if (nextDays.isEmpty()) return
        val updated = current.copy(reminderDays = nextDays)
        _prefs.value = updated
        viewModelScope.launch { notificationRepository.updatePreferences(updated) }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            syncManager.disconnect()
            authRepository.logout()
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onLoggedOut: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val session by viewModel.sessionFlow.collectAsStateWithLifecycle(initialValue = SessionState())
    val themeMode by viewModel.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadProfileAndPrefs() }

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
                Text(
                    profileState.fullName.ifBlank { session.displayName ?: "ExpiryX User" },
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    session.email ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    "Role: ${session.role?.replaceFirstChar { it.uppercase() } ?: "-"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (session.role == "consumer") {
                ExpiryXCard {
                    Text("Profile details", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Spacing.sm))
                    ExpiryXTextField(
                        value = profileState.fullName,
                        onValueChange = { viewModel.updateProfileFields(fullName = it) },
                        label = "Full name"
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    ExpiryXTextField(
                        value = profileState.phone,
                        onValueChange = { viewModel.updateProfileFields(phone = it) },
                        label = "Phone number",
                        keyboardType = KeyboardType.Phone
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    ExpiryXTextField(
                        value = profileState.timezone,
                        onValueChange = { viewModel.updateProfileFields(timezone = it) },
                        label = "Timezone"
                    )
                    profileState.error?.let {
                        Spacer(Modifier.height(Spacing.xs))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    profileState.statusMessage?.let {
                        Spacer(Modifier.height(Spacing.xs))
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(Spacing.md))
                    ExpiryXPrimaryButton(
                        text = "Save profile",
                        loading = profileState.isSaving,
                        onClick = viewModel::saveProfile
                    )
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Push expiry reminders", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Notify me before items expire",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.pushEnabled, onCheckedChange = { viewModel.togglePush(it) })
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text("Reminder schedule (days before)", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(Spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        listOf(1, 3, 7, 14).forEach { day ->
                            FilterChip(
                                selected = day in p.reminderDays,
                                onClick = { viewModel.toggleReminderDay(day) },
                                label = { Text("${day}d") }
                            )
                        }
                    }
                }
            }

            ExpiryXSecondaryButton(
                text = "Sign out",
                onClick = { viewModel.logout(onLoggedOut) }
            )
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

