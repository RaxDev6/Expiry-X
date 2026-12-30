package com.expiryx.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.ui.components.ExpiryXPasswordField
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.OfficialGoogleSignInButton
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onNavigateToRegister: () -> Unit,
    onNavigateToForgotPassword: () -> Unit,
    onAuthenticated: (role: String, authState: String) -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showEmailFallback by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(state.authenticatedRole, state.authState, state.needsRoleSelection) {
        val role = state.authenticatedRole ?: return@LaunchedEffect
        val resolved = state.authState
            ?: if (state.needsRoleSelection) "role_not_selected" else "ready"
        onAuthenticated(role, resolved)
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Inventory2,
                    contentDescription = "ExpiryX",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(Modifier.height(Spacing.lg))
            Text(
                text = "ExpiryX",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Track expiry dates before waste happens. Sign in securely with your Google account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(Spacing.xxl))

            OfficialGoogleSignInButton(
                text = "Continue with Google",
                loading = state.isLoading,
                onClick = {
                    viewModel.clearMessages()
                    viewModel.signInWithGoogleFirebase(context)
                }
            )

            state.error?.let {
                Spacer(Modifier.height(Spacing.md))
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(Spacing.xl))
            HorizontalDivider()
            Spacer(Modifier.height(Spacing.sm))

            TextButton(onClick = { showEmailFallback = !showEmailFallback }) {
                Text(
                    if (showEmailFallback) "Hide email sign-in" else "Have an existing email account?",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = showEmailFallback) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    ExpiryXTextField(
                        value = email,
                        onValueChange = { email = it; viewModel.clearMessages() },
                        label = "Email",
                        keyboardType = KeyboardType.Email
                    )
                    ExpiryXPasswordField(
                        value = password,
                        onValueChange = { password = it; viewModel.clearMessages() }
                    )
                    TextButton(onClick = onNavigateToForgotPassword, modifier = Modifier.fillMaxWidth()) {
                        Text("Forgot password?")
                    }
                    ExpiryXPrimaryButton(
                        text = "Sign in with email",
                        loading = state.isLoading,
                        onClick = { viewModel.login(email, password) }
                    )
                    TextButton(onClick = onNavigateToRegister, modifier = Modifier.fillMaxWidth()) {
                        Text("Create email account")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(
    role: String,
    onBack: () -> Unit,
    onRegistered: (email: String, role: String, devOtp: String?) -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isSeller = role == "seller"

    var fullName by remember { mutableStateOf("") }
    var businessName by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Grocery") }
    var address by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    LaunchedEffect(state.authenticatedRole, state.pendingVerificationEmail) {
        val r = state.authenticatedRole
        val e = state.pendingVerificationEmail
        if (r != null && e != null) {
            onRegistered(e, r, state.devOtpHint)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isSeller) "Seller Registration" else "Consumer Registration") },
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
            if (isSeller) {
                ExpiryXTextField(businessName, { businessName = it }, "Business name")
                ExpiryXTextField(ownerName, { ownerName = it }, "Owner name")
                ExpiryXTextField(category, { category = it }, "Business category")
                ExpiryXTextField(address, { address = it }, "Business address", singleLine = false, maxLines = 3)
            } else {
                ExpiryXTextField(fullName, { fullName = it }, "Full name")
            }
            ExpiryXTextField(email, { email = it }, if (isSeller) "Business email" else "Email", keyboardType = KeyboardType.Email)
            ExpiryXTextField(phone, { phone = it }, "Phone number", keyboardType = KeyboardType.Phone)
            ExpiryXPasswordField(password, { password = it })
            ExpiryXPasswordField(confirmPassword, { confirmPassword = it }, label = "Confirm password")

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(Spacing.xs))
            ExpiryXPrimaryButton(
                text = "Create ${if (isSeller) "seller" else "consumer"} account",
                loading = state.isLoading,
                onClick = {
                    if (isSeller) {
                        viewModel.registerSeller(businessName, ownerName, email, phone, category, address, password, confirmPassword)
                    } else {
                        viewModel.registerConsumer(fullName, email, phone, password, confirmPassword)
                    }
                }
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifyEmailScreen(
    email: String,
    role: String,
    devOtpHint: String?,
    onVerifiedOrSkip: (String) -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var otp by remember { mutableStateOf("") }

    LaunchedEffect(state.verificationCompleted) {
        if (state.verificationCompleted) onVerifiedOrSkip(role)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Verify email") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(
                "Enter the 6-digit verification code sent to $email.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            devOtpHint?.let {
                Text(
                    "Development OTP: $it",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            ExpiryXTextField(otp, { otp = it }, "Verification code", keyboardType = KeyboardType.Number)
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            ExpiryXPrimaryButton(
                text = "Verify email",
                loading = state.isLoading,
                onClick = { viewModel.verifyEmail(email, otp) }
            )
            TextButton(onClick = { onVerifiedOrSkip(role) }, modifier = Modifier.fillMaxWidth()) {
                Text("Continue to app and verify later")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var email by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }

    LaunchedEffect(state.resetCompleted) {
        if (state.resetCompleted) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reset password") },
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
                .padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            ExpiryXTextField(email, { email = it }, "Account email", keyboardType = KeyboardType.Email)
            if (!codeSent) {
                ExpiryXPrimaryButton(
                    text = "Send reset code",
                    loading = state.isLoading,
                    onClick = {
                        viewModel.requestPasswordReset(email)
                        codeSent = true
                    }
                )
            } else {
                state.devOtpHint?.let {
                    Text("Development OTP: $it", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
                ExpiryXTextField(otp, { otp = it }, "Reset code", keyboardType = KeyboardType.Number)
                ExpiryXPasswordField(newPassword, { newPassword = it }, label = "New password")
                ExpiryXPrimaryButton(
                    text = "Reset password",
                    loading = state.isLoading,
                    onClick = { viewModel.resetPassword(email, otp, newPassword) }
                )
            }
            state.infoMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
