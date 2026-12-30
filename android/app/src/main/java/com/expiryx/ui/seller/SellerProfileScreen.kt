package com.expiryx.ui.seller

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.expiryx.core.Constants
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.NetworkResult
import com.expiryx.core.SessionManager
import com.expiryx.data.remote.dto.NotificationPreferenceDto
import com.expiryx.data.remote.dto.ProfileUpdateRequest
import com.expiryx.data.remote.dto.UserDto
import com.expiryx.data.repository.AuthRepository
import com.expiryx.data.repository.NotificationRepository
import com.expiryx.data.repository.SellerRepository
import com.expiryx.ui.components.ExpiryXCard
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXSecondaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.StatusPill
import com.expiryx.ui.theme.Spacing
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SellerProfileUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isUploadingLogo: Boolean = false,
    val user: UserDto? = null,
    val prefs: NotificationPreferenceDto? = null,
    val error: String? = null,
    val message: String? = null
)

@HiltViewModel
class SellerProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val sellerRepository: SellerRepository,
    private val notificationRepository: NotificationRepository,
    private val sessionManager: SessionManager,
    private val firebaseAuthManager: FirebaseAuthManager
) : ViewModel() {

    val themeModeFlow = sessionManager.themeModeFlow

    private val _uiState = MutableStateFlow(SellerProfileUiState())
    val uiState: StateFlow<SellerProfileUiState> = _uiState.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val meRes = authRepository.getMe()
            val prefsRes = notificationRepository.getPreferences()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                user = if (meRes is NetworkResult.Success) meRes.data else _uiState.value.user,
                prefs = if (prefsRes is NetworkResult.Success) prefsRes.data else _uiState.value.prefs,
                error = if (meRes is NetworkResult.Error) meRes.message else null
            )
        }
    }

    fun uploadLogo(fileName: String, mimeType: String, bytes: ByteArray) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUploadingLogo = true, error = null, message = null)
            when (val uploadRes = sellerRepository.uploadStoreLogo(fileName, mimeType, bytes)) {
                is NetworkResult.Success -> {
                    when (val upd = authRepository.updateProfile(ProfileUpdateRequest(logoUrl = uploadRes.data.url))) {
                        is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                            isUploadingLogo = false,
                            user = upd.data,
                            message = "Shop logo updated"
                        )
                        is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                            isUploadingLogo = false,
                            error = upd.message
                        )
                    }
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isUploadingLogo = false,
                    error = uploadRes.message
                )
            }
        }
    }

    fun saveBusinessProfile(
        businessName: String,
        ownerName: String,
        phone: String,
        businessCategory: String,
        businessAddress: String
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null, message = null)
            val req = ProfileUpdateRequest(
                businessName = businessName.trim(),
                ownerName = ownerName.trim(),
                phone = phone.trim().ifBlank { null },
                businessCategory = businessCategory.trim(),
                businessAddress = businessAddress.trim()
            )
            when (val res = authRepository.updateProfile(req)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    user = res.data,
                    message = "Business profile saved"
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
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
        val cur = _uiState.value.prefs ?: return
        val updated = cur.copy(pushEnabled = enabled)
        _uiState.value = _uiState.value.copy(prefs = updated)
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
fun SellerProfileScreen(
    onOpenActivity: () -> Unit = {},
    onOpenBulkImport: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onLoggedOut: () -> Unit,
    viewModel: SellerProfileViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val context = LocalContext.current

    var businessName by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var businessCategory by remember { mutableStateOf("Grocery") }
    var businessAddress by remember { mutableStateOf("") }
    var hydrated by remember { mutableStateOf(false) }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                viewModel.uploadLogo("shop_logo.$ext", mime, bytes)
            }
        }
    }

    LaunchedEffect(Unit) { viewModel.load() }

    LaunchedEffect(state.user) {
        val u = state.user ?: return@LaunchedEffect
        val sp = u.sellerProfile
        if (!hydrated && sp != null) {
            businessName = sp.businessName
            ownerName = sp.ownerName
            phone = u.phone ?: ""
            businessCategory = sp.businessCategory
            businessAddress = sp.businessAddress
            hydrated = true
        }
    }

    val categories = listOf("Grocery", "Supermarket", "Bakery", "Pharmacy", "Dairy", "Cosmetics", "Restaurant", "Other")
    val baseOrigin = remember { Constants.API_BASE_URL.substringBefore("/api/") }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Business Profile") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            // Header card with shop logo upload
            ExpiryXCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val logoUrl = state.user?.sellerProfile?.logoUrl?.let { raw ->
                        if (raw.startsWith("http")) raw else "$baseOrigin$raw"
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable(enabled = !state.isUploadingLogo) {
                                logoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (logoUrl != null) {
                            AsyncImage(
                                model = logoUrl,
                                contentDescription = "Shop logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                Icons.Outlined.Storefront,
                                contentDescription = "Upload logo",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            state.user?.sellerProfile?.businessName ?: "Your Store",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            state.user?.email ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val verStatus = state.user?.sellerProfile?.verificationStatus ?: "pending"
                        StatusPill(
                            label = "Verification: ${verStatus.replaceFirstChar { it.uppercase() }}",
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
                            bg = MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                TextButton(
                    onClick = {
                        logoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !state.isUploadingLogo,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(Icons.Outlined.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.isUploadingLogo) "Uploading logo..." else "Change shop logo")
                }
            }

            // Business details form
            ExpiryXCard {
                Text("Business Details", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.sm))
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ExpiryXTextField(businessName, { businessName = it }, "Business / Shop name *")
                    ExpiryXTextField(ownerName, { ownerName = it }, "Owner name *")
                    ExpiryXTextField(phone, { phone = it }, "Contact phone", keyboardType = KeyboardType.Phone)
                    Text("Business category", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(categories) { cat ->
                            FilterChip(
                                selected = businessCategory.equals(cat, ignoreCase = true),
                                onClick = { businessCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                    ExpiryXTextField(
                        businessAddress,
                        { businessAddress = it },
                        "Shop address *",
                        singleLine = false,
                        maxLines = 3
                    )
                }
                state.error?.let {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                state.message?.let {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(Spacing.md))
                ExpiryXPrimaryButton(
                    text = "Save business profile",
                    loading = state.isSaving,
                    onClick = {
                        viewModel.saveBusinessProfile(
                            businessName,
                            ownerName,
                            phone,
                            businessCategory,
                            businessAddress
                        )
                    }
                )
            }

            // Quick business tools
            ExpiryXCard {
                Text("Business Tools", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.xs))
                ListItem(
                    headlineContent = { Text("Bulk Import & CSV Upload") },
                    supportingContent = { Text("Add multiple products or import a spreadsheet") },
                    leadingContent = { Icon(Icons.Outlined.UploadFile, contentDescription = null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onOpenBulkImport)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Stock Movement History") },
                    supportingContent = { Text("View additions, sales, wastage & deal activity") },
                    leadingContent = { Icon(Icons.Outlined.History, contentDescription = null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onOpenActivity)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Alerts & Notifications") },
                    supportingContent = { Text("Expiry warnings, order updates & deal alerts") },
                    leadingContent = { Icon(Icons.Outlined.Notifications, contentDescription = null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onOpenNotifications)
                )
            }

            // Theme & Notification preferences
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

            state.prefs?.let { p ->
                ExpiryXCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Expiry & low-stock alerts", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Schedule: ${p.reminderDays.joinToString(", ")} days before expiry",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = p.pushEnabled, onCheckedChange = viewModel::togglePush)
                    }
                }
            }

            ExpiryXSecondaryButton(
                text = "Sign out",
                onClick = { viewModel.logout(onLoggedOut) }
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}
