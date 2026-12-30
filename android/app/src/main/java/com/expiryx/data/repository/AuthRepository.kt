package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.SessionManager
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import com.google.firebase.auth.FirebaseAuth
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val api: ExpiryXApi,
    private val sessionManager: SessionManager,
    private val dao: ExpiryXDao
) {
    suspend fun login(email: String, password: String): NetworkResult<UserDto> {
        return when (val res = safeApiCall { api.login(LoginRequest(email.trim(), password)) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = data.user.roleSelected,
                    setupComplete = data.user.isSetupComplete && !data.needsRoleSelection
                )
                NetworkResult.Success(data.user)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun googleSignIn(idToken: String): NetworkResult<AuthTokenResponse> {
        return when (val res = safeApiCall { api.googleSignIn(GoogleAuthRequest(idToken = idToken)) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = data.user.roleSelected,
                    setupComplete = data.authState == "ready" || data.authState == "multiple_profiles",
                    activeProfileId = data.activeProfileId
                )
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun getAuthState(): NetworkResult<AuthStateResponse> =
        safeApiCall { api.getAuthState() }

    suspend fun getProfiles(): NetworkResult<List<UserProfileDto>> =
        safeApiCall { api.getProfiles() }

    suspend fun createProfile(req: ProfileCreateRequest): NetworkResult<AuthTokenResponse> {
        return when (val res = safeApiCall { api.createProfile(req) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = true,
                    setupComplete = true,
                    activeProfileId = data.activeProfileId
                )
                dao.clearConsumerProducts()
                dao.clearInventory()
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun updateMultiProfile(id: String, req: ProfileUpdateMultiRequest): NetworkResult<UserProfileDto> =
        safeApiCall { api.updateMultiProfile(id, req) }

    suspend fun switchProfile(profileId: String): NetworkResult<AuthTokenResponse> {
        return when (val res = safeApiCall { api.switchProfile(profileId) }) {
            is NetworkResult.Success -> {
                val data = res.data
                val activeName = data.profiles.firstOrNull { it.id == data.activeProfileId }?.profileName
                    ?: data.user.displayName
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = activeName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = true,
                    setupComplete = true,
                    activeProfileId = data.activeProfileId
                )
                dao.clearConsumerProducts()
                dao.clearInventory()
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun selectRole(role: String): NetworkResult<AuthTokenResponse> {
        return when (val res = safeApiCall { api.selectRole(SelectRoleRequest(role = role)) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = data.user.roleSelected,
                    setupComplete = data.user.isSetupComplete && !data.needsRoleSelection
                )
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun register(request: RegisterRequest): NetworkResult<AuthTokenResponse> {
        return when (val res = safeApiCall { api.register(request) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified,
                    roleSelected = data.user.roleSelected,
                    setupComplete = data.user.isSetupComplete && !data.needsRoleSelection
                )
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun verifyEmail(email: String, otp: String): NetworkResult<UserDto> {
        return when (val res = safeApiCall { api.verifyEmail(VerifyEmailRequest(email, otp)) }) {
            is NetworkResult.Success -> {
                sessionManager.setEmailVerified(true)
                res
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun resendOtp(email: String): NetworkResult<DevOtpResponse> =
        safeApiCall { api.resendOtp(ResendOtpRequest(email)) }

    suspend fun forgotPassword(email: String): NetworkResult<DevOtpResponse> =
        safeApiCall { api.forgotPassword(ForgotPasswordRequest(email)) }

    suspend fun resetPassword(email: String, otp: String, newPassword: String): NetworkResult<MessageResponse> =
        safeApiCall { api.resetPassword(ResetPasswordRequest(email, otp, newPassword)) }

    suspend fun getMe(): NetworkResult<UserDto> = safeApiCall { api.getMe() }

    suspend fun updateProfile(request: ProfileUpdateRequest): NetworkResult<UserDto> =
        safeApiCall { api.updateProfile(request) }

    suspend fun signInWithFirebase(idToken: String): NetworkResult<UserDto> {
        return when (val res = safeApiCall { api.firebaseAuth(FirebaseAuthRequest(idToken)) }) {
            is NetworkResult.Success -> {
                val data = res.data
                sessionManager.saveSession(
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    userId = data.user.id,
                    email = data.user.email,
                    role = data.user.role,
                    displayName = data.user.displayName,
                    emailVerified = data.user.emailVerified
                )
                NetworkResult.Success(data.user)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun logout() {
        val refresh = sessionManager.getRefreshToken()
        safeApiCall { api.logout(LogoutRequest(refresh)) }
        try {
            FirebaseAuth.getInstance().signOut()
        } catch (_: Throwable) {
        }
        sessionManager.clearSession()
        dao.clearConsumerProducts()
        dao.clearDeals()
        dao.clearNotifications()
        dao.clearInventory()
    }
}
