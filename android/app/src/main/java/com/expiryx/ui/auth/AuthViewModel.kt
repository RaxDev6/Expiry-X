package com.expiryx.ui.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.FirebaseSignInOutcome
import com.expiryx.core.FirebaseUserInfo
import com.expiryx.core.NetworkResult
import com.expiryx.core.Validators
import com.expiryx.data.remote.dto.ProfileCreateRequest
import com.expiryx.data.remote.dto.ProfileUpdateMultiRequest
import com.expiryx.data.remote.dto.RegisterRequest
import com.expiryx.data.remote.dto.UserProfileDto
import com.expiryx.data.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val infoMessage: String? = null,
    val devOtpHint: String? = null,
    val pendingVerificationEmail: String? = null,
    val authenticatedRole: String? = null,
    val needsRoleSelection: Boolean = false,
    val authState: String? = null,
    val activeProfileId: String? = null,
    val profiles: List<UserProfileDto> = emptyList(),
    val profileSwitched: Boolean = false,
    val profileSaved: Boolean = false,
    val roleSaved: Boolean = false,
    val resetCompleted: Boolean = false,
    val verificationCompleted: Boolean = false
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val firebaseAuthManager: FirebaseAuthManager
) : ViewModel() {

    val firebaseUser: StateFlow<FirebaseUserInfo?> = firebaseAuthManager.currentUser

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(error = null, infoMessage = null)
    }

    fun login(email: String, password: String) {
        if (!Validators.isValidEmail(email)) {
            _uiState.value = _uiState.value.copy(error = "Enter a valid email address")
            return
        }
        if (password.isBlank()) {
            _uiState.value = _uiState.value.copy(error = "Password is required")
            return
        }
        viewModelScope.launch {
            _uiState.value = AuthUiState(isLoading = true)
            when (val res = authRepository.login(email, password)) {
                is NetworkResult.Success -> _uiState.value = AuthUiState(
                    authenticatedRole = res.data.role,
                    needsRoleSelection = !res.data.roleSelected || !res.data.isSetupComplete
                )
                is NetworkResult.Error -> _uiState.value = AuthUiState(error = res.message)
            }
        }
    }

    fun signInWithGoogleFirebase(activityContext: Context) {
        viewModelScope.launch {
            _uiState.value = AuthUiState(isLoading = true)
            when (val outcome = firebaseAuthManager.signInWithGoogle(activityContext)) {
                is FirebaseSignInOutcome.Cancelled -> _uiState.value = AuthUiState()
                is FirebaseSignInOutcome.Error -> _uiState.value = AuthUiState(error = outcome.message)
                is FirebaseSignInOutcome.Success -> {
                    // Forward the Firebase ID token to FastAPI backend so role/profile state
                    // is loaded authoritatively from PostgreSQL against the Firebase UID.
                    when (val res = authRepository.googleSignIn(outcome.firebaseIdToken)) {
                        is NetworkResult.Success -> _uiState.value = AuthUiState(
                            authenticatedRole = res.data.user.role,
                            needsRoleSelection = res.data.needsRoleSelection || !res.data.user.isSetupComplete,
                            authState = res.data.authState,
                            activeProfileId = res.data.activeProfileId,
                            profiles = res.data.profiles
                        )
                        is NetworkResult.Error -> _uiState.value = AuthUiState(
                            error = res.message.ifBlank {
                                "Signed in with Google, but couldn't sync your account with the server. Please try again."
                            }
                        )
                    }
                }
            }
        }
    }

    fun googleSignIn(idToken: String) {
        if (idToken.isBlank()) {
            _uiState.value = _uiState.value.copy(error = "Google Sign-In did not return a valid token")
            return
        }
        viewModelScope.launch {
            _uiState.value = AuthUiState(isLoading = true)
            when (val res = authRepository.googleSignIn(idToken)) {
                is NetworkResult.Success -> _uiState.value = AuthUiState(
                    authenticatedRole = res.data.user.role,
                    needsRoleSelection = res.data.needsRoleSelection || !res.data.user.isSetupComplete,
                    authState = res.data.authState,
                    activeProfileId = res.data.activeProfileId,
                    profiles = res.data.profiles
                )
                is NetworkResult.Error -> _uiState.value = AuthUiState(error = res.message)
            }
        }
    }

    fun setError(message: String) {
        _uiState.value = _uiState.value.copy(isLoading = false, error = message)
    }

    fun loadProfiles() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.getAuthState()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    authState = res.data.authState,
                    activeProfileId = res.data.activeProfileId,
                    authenticatedRole = res.data.activeRole,
                    profiles = res.data.profiles
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun switchProfile(profileId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, profileSwitched = false)
            when (val res = authRepository.switchProfile(profileId)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    authenticatedRole = res.data.user.role,
                    activeProfileId = res.data.activeProfileId,
                    authState = res.data.authState,
                    profiles = res.data.profiles,
                    profileSwitched = true
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun createMultiProfile(req: ProfileCreateRequest) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, profileSaved = false)
            when (val res = authRepository.createProfile(req)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    authenticatedRole = res.data.user.role,
                    activeProfileId = res.data.activeProfileId,
                    authState = res.data.authState,
                    profiles = res.data.profiles,
                    profileSaved = true
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun updateMultiProfile(profileId: String, req: ProfileUpdateMultiRequest) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.updateMultiProfile(profileId, req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        infoMessage = "Profile updated",
                        profiles = _uiState.value.profiles.map { if (it.id == profileId) res.data else it }
                    )
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun completeOnboarding(
        role: String,
        profileName: String,
        phone: String? = null,
        businessName: String? = null,
        ownerName: String? = null,
        businessCategory: String? = null,
        businessAddress: String? = null
    ) {
        if (role != "consumer" && role != "seller") {
            _uiState.value = _uiState.value.copy(error = "Invalid account type selected.")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, profileSaved = false)

            // Ensure we have a backend session linked to the authenticated Firebase UID
            val authStateRes = authRepository.getAuthState()
            val refreshedState = if (authStateRes is NetworkResult.Success) {
                authStateRes.data
            } else {
                val freshToken = firebaseAuthManager.getIdToken(forceRefresh = false)
                if (freshToken.isNullOrBlank()) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = "Session expired. Please sign in with Google again."
                    )
                    return@launch
                }
                when (val gRes = authRepository.googleSignIn(freshToken)) {
                    is NetworkResult.Error -> {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            error = gRes.message.ifBlank {
                                "Unable to connect to the server to save your account type."
                            }
                        )
                        return@launch
                    }
                    is NetworkResult.Success ->
                        (authRepository.getAuthState() as? NetworkResult.Success)?.data
                }
            }

            // If user already has an incomplete profile matching this role, complete it in place
            val incompleteExisting = refreshedState?.profiles?.firstOrNull {
                !it.registrationComplete && it.role == role
            }

            if (incompleteExisting != null) {
                val updateReq = ProfileUpdateMultiRequest(
                    profileName = profileName.trim(),
                    phone = phone?.trim()?.ifBlank { null },
                    registrationComplete = true,
                    businessName = if (role == "seller") businessName?.trim() else null,
                    ownerName = if (role == "seller") ownerName?.trim() else null,
                    businessCategory = if (role == "seller") businessCategory?.trim() else null,
                    businessAddress = if (role == "seller") businessAddress?.trim() else null
                )
                when (val updateRes = authRepository.updateMultiProfile(incompleteExisting.id, updateReq)) {
                    is NetworkResult.Success -> {
                        when (val switchRes = authRepository.switchProfile(incompleteExisting.id)) {
                            is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                authenticatedRole = switchRes.data.user.role,
                                activeProfileId = switchRes.data.activeProfileId,
                                authState = switchRes.data.authState,
                                profiles = switchRes.data.profiles,
                                needsRoleSelection = false,
                                profileSaved = true
                            )
                            is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                error = switchRes.message
                            )
                        }
                    }
                    is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = updateRes.message
                    )
                }
                return@launch
            }

            val req = ProfileCreateRequest(
                role = role,
                profileName = profileName.trim(),
                phone = phone?.trim()?.ifBlank { null },
                registrationComplete = true,
                businessName = if (role == "seller") businessName?.trim() else null,
                ownerName = if (role == "seller") ownerName?.trim() else null,
                businessCategory = if (role == "seller") businessCategory?.trim() else null,
                businessAddress = if (role == "seller") businessAddress?.trim() else null
            )
            when (val res = authRepository.createProfile(req)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    authenticatedRole = res.data.user.role,
                    activeProfileId = res.data.activeProfileId,
                    authState = res.data.authState,
                    profiles = res.data.profiles,
                    needsRoleSelection = false,
                    profileSaved = true
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun selectRole(role: String) {
        if (role != "consumer" && role != "seller") {
            _uiState.value = _uiState.value.copy(error = "Invalid account type selected.")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.selectRole(role)) {
                is NetworkResult.Success -> _uiState.value = AuthUiState(
                    authenticatedRole = res.data.user.role,
                    needsRoleSelection = false,
                    roleSaved = true
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun registerConsumer(
        fullName: String,
        email: String,
        phone: String,
        password: String,
        confirmPassword: String
    ) {
        if (fullName.trim().length < 2) {
            _uiState.value = _uiState.value.copy(error = "Full name is required")
            return
        }
        if (!Validators.isValidEmail(email)) {
            _uiState.value = _uiState.value.copy(error = "Enter a valid email address")
            return
        }
        if (!Validators.isValidPassword(password)) {
            _uiState.value = _uiState.value.copy(error = "Password must be at least 8 characters")
            return
        }
        if (password != confirmPassword) {
            _uiState.value = _uiState.value.copy(error = "Passwords do not match")
            return
        }
        viewModelScope.launch {
            _uiState.value = AuthUiState(isLoading = true)
            val req = RegisterRequest(
                role = "consumer",
                email = email.trim(),
                password = password,
                confirmPassword = confirmPassword,
                phone = phone.trim().ifBlank { null },
                fullName = fullName.trim()
            )
            when (val res = authRepository.register(req)) {
                is NetworkResult.Success -> _uiState.value = AuthUiState(
                    pendingVerificationEmail = res.data.user.email,
                    devOtpHint = res.data.devVerificationOtp,
                    authenticatedRole = res.data.user.role
                )
                is NetworkResult.Error -> _uiState.value = AuthUiState(error = res.message)
            }
        }
    }

    fun registerSeller(
        businessName: String,
        ownerName: String,
        email: String,
        phone: String,
        category: String,
        address: String,
        password: String,
        confirmPassword: String
    ) {
        if (businessName.isBlank() || ownerName.isBlank() || phone.isBlank() || address.isBlank()) {
            _uiState.value = _uiState.value.copy(error = "All business fields are required")
            return
        }
        if (!Validators.isValidEmail(email)) {
            _uiState.value = _uiState.value.copy(error = "Enter a valid business email")
            return
        }
        if (!Validators.isValidPassword(password)) {
            _uiState.value = _uiState.value.copy(error = "Password must be at least 8 characters")
            return
        }
        if (password != confirmPassword) {
            _uiState.value = _uiState.value.copy(error = "Passwords do not match")
            return
        }
        viewModelScope.launch {
            _uiState.value = AuthUiState(isLoading = true)
            val req = RegisterRequest(
                role = "seller",
                email = email.trim(),
                password = password,
                confirmPassword = confirmPassword,
                phone = phone.trim(),
                businessName = businessName.trim(),
                ownerName = ownerName.trim(),
                businessCategory = category.trim().ifBlank { "Grocery" },
                businessAddress = address.trim()
            )
            when (val res = authRepository.register(req)) {
                is NetworkResult.Success -> _uiState.value = AuthUiState(
                    pendingVerificationEmail = res.data.user.email,
                    devOtpHint = res.data.devVerificationOtp,
                    authenticatedRole = res.data.user.role
                )
                is NetworkResult.Error -> _uiState.value = AuthUiState(error = res.message)
            }
        }
    }

    fun verifyEmail(email: String, otp: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.verifyEmail(email.trim(), otp.trim())) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    verificationCompleted = true,
                    authenticatedRole = res.data.role
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun requestPasswordReset(email: String) {
        if (!Validators.isValidEmail(email)) {
            _uiState.value = _uiState.value.copy(error = "Enter a valid email address")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.forgotPassword(email.trim())) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    infoMessage = res.data.message,
                    devOtpHint = res.data.devOtp
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun resetPassword(email: String, otp: String, newPassword: String) {
        if (!Validators.isValidPassword(newPassword)) {
            _uiState.value = _uiState.value.copy(error = "New password must be at least 8 characters")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = authRepository.resetPassword(email.trim(), otp.trim(), newPassword)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    infoMessage = res.data.message,
                    resetCompleted = true
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }
}
