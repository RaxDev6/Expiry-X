package com.expiryx.ui.auth

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.expiryx.data.remote.dto.ProfileCreateRequest
import com.expiryx.data.remote.dto.UserProfileDto
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.LoadingStateView
import com.expiryx.ui.components.StatusPill
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSelectorScreen(
    onProfileSelected: (String) -> Unit,
    onAddProfile: () -> Unit,
    onSignOut: (() -> Unit)? = null,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.loadProfiles() }
    LaunchedEffect(state.activeProfileId, state.profiles) {
        if (selectedId == null) {
            selectedId = state.activeProfileId
                ?: state.profiles.firstOrNull { it.isDefault }?.id
                ?: state.profiles.firstOrNull()?.id
        }
    }
    LaunchedEffect(state.profileSwitched, state.authenticatedRole) {
        if (state.profileSwitched && state.authenticatedRole != null) {
            onProfileSelected(state.authenticatedRole!!)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Who's using ExpiryX?") },
                actions = {
                    if (onSignOut != null) {
                        TextButton(onClick = onSignOut) { Text("Sign out") }
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading && state.profiles.isEmpty()) {
            LoadingStateView(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                item {
                    Text(
                        "Choose a profile linked to your Google account. Each profile keeps its own data and settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(state.profiles, key = { it.id }) { profile ->
                    ProfileSelectCard(
                        profile = profile,
                        selected = selectedId == profile.id,
                        onClick = { selectedId = profile.id }
                    )
                }
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable(onClick = onAddProfile),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(Spacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Column {
                                Text("Add New Profile", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Create another Consumer or Seller profile without signing out.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(Spacing.sm))
            }
            ExpiryXPrimaryButton(
                text = "Continue",
                enabled = selectedId != null,
                loading = state.isLoading,
                onClick = { selectedId?.let { viewModel.switchProfile(it) } }
            )
        }
    }
}

@Composable
private fun ProfileSelectCard(
    profile: UserProfileDto,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = tween(180),
        label = "profileBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        animationSpec = tween(180),
        label = "profileBg"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (!profile.avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = profile.avatarUrl,
                        contentDescription = profile.profileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = profile.profileName.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(profile.profileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        label = profile.role.replaceFirstChar { it.uppercase() },
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer
                    )
                    if (!profile.registrationComplete) {
                        Text(
                            "Setup incomplete",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (selected) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddProfileScreen(
    onBack: () -> Unit,
    onProfileCreated: (String) -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var role by remember { mutableStateOf("consumer") }
    var profileName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var businessName by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Grocery") }
    var address by remember { mutableStateOf("") }
    var localErr by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.profileSaved, state.authenticatedRole) {
        if (state.profileSaved && state.authenticatedRole != null) {
            onProfileCreated(state.authenticatedRole!!)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add new profile") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text("Select profile type", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                FilterChip(
                    selected = role == "consumer",
                    onClick = { role = "consumer" },
                    label = { Text("Consumer") },
                    leadingIcon = { Icon(Icons.Outlined.ShoppingBag, contentDescription = null) }
                )
                FilterChip(
                    selected = role == "seller",
                    onClick = { role = "seller" },
                    label = { Text("Seller") },
                    leadingIcon = { Icon(Icons.Outlined.Storefront, contentDescription = null) }
                )
            }
            ExpiryXTextField(profileName, { profileName = it }, "Profile name *")
            ExpiryXTextField(phone, { phone = it }, "Phone number (optional)")
            if (role == "seller") {
                ExpiryXTextField(businessName, { businessName = it }, "Business name *")
                ExpiryXTextField(ownerName, { ownerName = it }, "Owner name *")
                ExpiryXTextField(category, { category = it }, "Business category")
                ExpiryXTextField(address, { address = it }, "Business address *", singleLine = false, maxLines = 2)
            }
            (localErr ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            ExpiryXPrimaryButton(
                text = "Save profile & continue",
                loading = state.isLoading,
                onClick = {
                    when {
                        profileName.trim().length < 2 -> localErr = "Enter a profile name"
                        role == "seller" && (businessName.isBlank() || ownerName.isBlank() || address.isBlank()) ->
                            localErr = "Complete all required seller fields"
                        else -> {
                            localErr = null
                            viewModel.createMultiProfile(
                                ProfileCreateRequest(
                                    role = role,
                                    profileName = profileName.trim(),
                                    phone = phone.ifBlank { null },
                                    registrationComplete = true,
                                    businessName = if (role == "seller") businessName.trim() else null,
                                    ownerName = if (role == "seller") ownerName.trim() else null,
                                    businessCategory = if (role == "seller") category.trim() else null,
                                    businessAddress = if (role == "seller") address.trim() else null
                                )
                            )
                        }
                    }
                }
            )
        }
    }
}
