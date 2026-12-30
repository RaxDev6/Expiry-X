package com.expiryx.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountOnboardingScreen(
    role: String,
    onBack: (() -> Unit)? = null,
    onCompleted: (String) -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val safeRole = if (role == "seller") "seller" else "consumer"
    val isSeller = safeRole == "seller"

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()

    var fullName by remember(firebaseUser?.displayName) {
        mutableStateOf(firebaseUser?.displayName.orEmpty())
    }
    var phone by remember { mutableStateOf("") }
    var businessName by remember { mutableStateOf("") }
    var ownerName by remember(firebaseUser?.displayName) {
        mutableStateOf(firebaseUser?.displayName.orEmpty())
    }
    var businessCategory by remember { mutableStateOf("Grocery") }
    var businessAddress by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.profileSaved, state.authenticatedRole) {
        if (state.profileSaved && state.authenticatedRole != null) {
            onCompleted(state.authenticatedRole!!)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(if (isSeller) "Seller setup" else "Consumer setup")
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, enabled = !state.isLoading) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val isWide = maxWidth >= 600.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
                contentAlignment = if (isWide) Alignment.TopCenter else Alignment.TopStart
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.medium
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isSeller) Icons.Outlined.Storefront else Icons.Outlined.ShoppingBag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isSeller) "Set up your store" else "Complete your profile",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = if (isSeller) {
                                    "Add your business details to start managing inventory and deals."
                                } else {
                                    "Tell us a bit about yourself to personalize expiry alerts and nearby deals."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    firebaseUser?.email?.takeIf { it.isNotBlank() }?.let { email ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Signed in as",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = email,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(Spacing.xs))

                    if (isSeller) {
                        ExpiryXTextField(
                            value = businessName,
                            onValueChange = {
                                businessName = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Store / business name *"
                        )
                        ExpiryXTextField(
                            value = ownerName,
                            onValueChange = {
                                ownerName = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Owner name *"
                        )
                        ExpiryXTextField(
                            value = businessCategory,
                            onValueChange = {
                                businessCategory = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Business category *"
                        )
                        ExpiryXTextField(
                            value = businessAddress,
                            onValueChange = {
                                businessAddress = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Store address *",
                            singleLine = false,
                            maxLines = 3
                        )
                        ExpiryXTextField(
                            value = phone,
                            onValueChange = {
                                phone = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Business phone (optional)",
                            keyboardType = KeyboardType.Phone
                        )
                    } else {
                        ExpiryXTextField(
                            value = fullName,
                            onValueChange = {
                                fullName = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Full name *"
                        )
                        ExpiryXTextField(
                            value = phone,
                            onValueChange = {
                                phone = it
                                validationError = null
                                viewModel.clearMessages()
                            },
                            label = "Phone number (optional)",
                            keyboardType = KeyboardType.Phone
                        )
                    }

                    (validationError ?: state.error)?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(Spacing.sm))

                    ExpiryXPrimaryButton(
                        text = if (isSeller) "Finish seller setup" else "Finish consumer setup",
                        loading = state.isLoading,
                        onClick = {
                            if (isSeller) {
                                when {
                                    businessName.trim().length < 2 ->
                                        validationError = "Enter your store or business name."
                                    ownerName.trim().length < 2 ->
                                        validationError = "Enter the owner's full name."
                                    businessCategory.trim().length < 2 ->
                                        validationError = "Enter a business category."
                                    businessAddress.trim().length < 5 ->
                                        validationError = "Enter a valid store address."
                                    else -> {
                                        validationError = null
                                        viewModel.completeOnboarding(
                                            role = "seller",
                                            profileName = businessName.trim(),
                                            phone = phone.trim().ifBlank { null },
                                            businessName = businessName.trim(),
                                            ownerName = ownerName.trim(),
                                            businessCategory = businessCategory.trim(),
                                            businessAddress = businessAddress.trim()
                                        )
                                    }
                                }
                            } else {
                                if (fullName.trim().length < 2) {
                                    validationError = "Enter your full name to continue."
                                } else {
                                    validationError = null
                                    viewModel.completeOnboarding(
                                        role = "consumer",
                                        profileName = fullName.trim(),
                                        phone = phone.trim().ifBlank { null }
                                    )
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(Spacing.lg))
                }
            }
        }
    }
}
