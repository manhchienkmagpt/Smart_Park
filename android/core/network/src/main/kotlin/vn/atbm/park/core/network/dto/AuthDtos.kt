package vn.atbm.park.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    @SerialName("full_name") val fullName: String,
    val phone: String? = null,
)

@Serializable data class LoginRequest(val email: String, val password: String)

@Serializable data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable data class ForgotPasswordRequest(val email: String)

@Serializable data class VerifyOtpRequest(val email: String, val otp: String)

@Serializable
data class ResetPasswordRequest(
    val email: String,
    val otp: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class ChangePasswordRequest(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class UpdateProfileRequest(
    @SerialName("full_name") val fullName: String? = null,
    val phone: String? = null,
)

@Serializable
data class UserDto(
    val id: Long,
    val email: String,
    @SerialName("full_name") val fullName: String,
    val phone: String? = null,
    val role: String,
    @SerialName("created_at") val createdAt: String,
    val permissions: List<String> = emptyList(),
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("locked_until") val lockedUntil: String? = null,
    @SerialName("assigned_station_type") val assignedStationType: String? = null,
    @SerialName("assigned_ride_id") val assignedRideId: Long? = null,
)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int,
    val user: UserDto,
)

@Serializable data class MessageResponse(val message: String)

@Serializable data class ErrorEnvelope(val error: ErrorBody)

@Serializable data class ErrorBody(val code: String, val message: String)
