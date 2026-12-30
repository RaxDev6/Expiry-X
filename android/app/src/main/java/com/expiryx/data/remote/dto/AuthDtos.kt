package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class RegisterRequest(
    val role: String,
    val email: String,
    val password: String,
    @SerializedName("confirm_password") val confirmPassword: String,
    val phone: String? = null,
    val timezone: String = java.util.TimeZone.getDefault().id,
    @SerializedName("full_name") val fullName: String? = null,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null,
    @SerializedName("logo_url") val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class LoginRequest(val email: String, val password: String)

data class FirebaseAuthRequest(
    @SerializedName("id_token") val idToken: String,
    val timezone: String = java.util.TimeZone.getDefault().id
)

data class GoogleAuthRequest(
    @SerializedName("id_token") val idToken: String,
    val timezone: String = java.util.TimeZone.getDefault().id
)

data class SelectRoleRequest(val role: String)

data class RefreshTokenRequest(@SerializedName("refresh_token") val refreshToken: String)

data class LogoutRequest(@SerializedName("refresh_token") val refreshToken: String? = null)

data class ForgotPasswordRequest(val email: String)

data class ResetPasswordRequest(
    val email: String,
    @SerializedName("otp_code") val otpCode: String,
    @SerializedName("new_password") val newPassword: String
)

data class VerifyEmailRequest(
    val email: String,
    @SerializedName("otp_code") val otpCode: String
)

data class ResendOtpRequest(val email: String)

data class ProfileUpdateRequest(
    @SerializedName("full_name") val fullName: String? = null,
    val phone: String? = null,
    val timezone: String? = null,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null,
    @SerializedName("logo_url") val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class ConsumerProfileDto(
    @SerializedName("full_name") val fullName: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    @SerializedName("default_currency") val defaultCurrency: String = "USD"
)

data class SellerProfileDto(
    val id: String,
    @SerializedName("business_name") val businessName: String,
    @SerializedName("owner_name") val ownerName: String,
    @SerializedName("business_category") val businessCategory: String,
    @SerializedName("business_address") val businessAddress: String,
    @SerializedName("logo_url") val logoUrl: String? = null,
    @SerializedName("verification_status") val verificationStatus: String,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class AdminProfileDto(
    @SerializedName("full_name") val fullName: String,
    val department: String
)

data class UserDto(
    val id: String,
    @SerializedName("firebase_uid") val firebaseUid: String? = null,
    val email: String,
    val phone: String? = null,
    val role: String,
    val status: String,
    @SerializedName("email_verified") val emailVerified: Boolean,
    @SerializedName("auth_provider") val authProvider: String = "email",
    @SerializedName("role_selected") val roleSelected: Boolean = true,
    @SerializedName("is_setup_complete") val isSetupComplete: Boolean = true,
    @SerializedName("display_name") val rawDisplayName: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val timezone: String,
    @SerializedName("consumer_profile") val consumerProfile: ConsumerProfileDto? = null,
    @SerializedName("seller_profile") val sellerProfile: SellerProfileDto? = null,
    @SerializedName("admin_profile") val adminProfile: AdminProfileDto? = null
) {
    val displayName: String
        get() = consumerProfile?.fullName
            ?: sellerProfile?.businessName
            ?: adminProfile?.fullName
            ?: rawDisplayName
            ?: email
}

data class UserProfileDto(
    val id: String,
    @SerializedName("user_id") val userId: String,
    val role: String,
    @SerializedName("profile_name") val profileName: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val phone: String? = null,
    @SerializedName("registration_complete") val registrationComplete: Boolean = false,
    @SerializedName("is_default") val isDefault: Boolean = false,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null
)

data class ProfileCreateRequest(
    val role: String,
    @SerializedName("profile_name") val profileName: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val phone: String? = null,
    @SerializedName("registration_complete") val registrationComplete: Boolean = true,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null
)

data class ProfileUpdateMultiRequest(
    @SerializedName("profile_name") val profileName: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val phone: String? = null,
    @SerializedName("registration_complete") val registrationComplete: Boolean? = null,
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null
)

data class AuthStateResponse(
    @SerializedName("auth_state") val authState: String,
    @SerializedName("active_profile_id") val activeProfileId: String? = null,
    @SerializedName("active_role") val activeRole: String,
    val profiles: List<UserProfileDto> = emptyList(),
    val user: UserDto
)

data class AuthTokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("token_type") val tokenType: String,
    @SerializedName("expires_in") val expiresIn: Int,
    val user: UserDto,
    @SerializedName("needs_role_selection") val needsRoleSelection: Boolean = false,
    @SerializedName("active_profile_id") val activeProfileId: String? = null,
    @SerializedName("auth_state") val authState: String = "ready",
    val profiles: List<UserProfileDto> = emptyList(),
    @SerializedName("dev_verification_otp") val devVerificationOtp: String? = null
)

data class DevOtpResponse(
    val message: String,
    @SerializedName("dev_otp") val devOtp: String? = null
)
