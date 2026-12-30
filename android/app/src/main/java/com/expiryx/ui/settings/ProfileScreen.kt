package com.expiryx.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.core.SessionManager
import com.expiryx.core.SessionState
import com.expiryx.data.remote.dto.NotificationPreferenceDto
import com.expiryx.data.repository.AuthRepository
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.theme.Spacing
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val authRepository: AuthRepository,
    private val notificationRepository: NotificationRepository
) : ViewModel() {

    val sessionFlow = sessionManager.sessionFlow
    val themeModeFlow = sessionManager.themeModeFlow

    private val _prefs = MutableStateFlow<NotificationPreferenceDto?>(null)
    val prefs: StateFlow<NotificationPreferenceDto?> = _prefs.asStateFlow()

    fun loadPrefs() {
        viewModelScope.launch {
            val res = notificationRepository.getPreferences()
            if (res is NetworkResult.Success) _prefs.value = res.data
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

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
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
                Text(session.displayName ?: "ExpiryX User", style = MaterialTheme.typography.headlineSmall)
                Text(session.email ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    "Role: ${session.role?.replaceFirstChar { it.uppercase() } ?: "-"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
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
                                "Default schedule: ${p.reminderDays.joinToString(", ")} days before",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.pushEnabled, onCheckedChange = { viewModel.togglePush(it) })
                    }
                }
            }
            ExpiryXSecondaryButton(
                text = "Sign out",
                onClick = { viewModel.logout(onLoggedOut) }
            )
        }
    }
}
