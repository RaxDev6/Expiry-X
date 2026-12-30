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
    @SerializedName("business_address") val businessAddress: String? = null
)

data class LoginRequest(val email: String, val password: String)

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
    @SerializedName("business_address") val businessAddress: String? = null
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
    val email: String,
    val phone: String? = null,
    val role: String,
    val status: String,
    @SerializedName("email_verified") val emailVerified: Boolean,
    val timezone: String,
    @SerializedName("consumer_profile") val consumerProfile: ConsumerProfileDto? = null,
    @SerializedName("seller_profile") val sellerProfile: SellerProfileDto? = null,
    @SerializedName("admin_profile") val adminProfile: AdminProfileDto? = null
) {
    val displayName: String
        get() = consumerProfile?.fullName
            ?: sellerProfile?.businessName
            ?: adminProfile?.fullName
            ?: email
}

data class AuthTokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("token_type") val tokenType: String,
    @SerializedName("expires_in") val expiresIn: Int,
    val user: UserDto,
    @SerializedName("dev_verification_otp") val devVerificationOtp: String? = null
)

data class DevOtpResponse(
    val message: String,
    @SerializedName("dev_otp") val devOtp: String? = null
)
