package com.stilted.secretaryllm.network

data class RegisterRequest(
    val email: String,
    val password: String,
    val name: String? = null
)

data class LoginRequest(
    val email: String,
    val password: String
)

data class RefreshRequest(
    val refreshToken: String
)

data class UserDto(
    val id: Int,
    val email: String,
    val name: String?
)

data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val user: UserDto
)

// Debug models
data class ValidateTokenRequest(
    val token: String
)

data class ValidateTokenResponse(
    val valid: Boolean,
    val error: String? = null,
    val tokenInfo: TokenInfo? = null
)

data class TokenInfo(
    val issuer: String?,
    val audience: String?,
    val validFrom: String?,
    val validTo: String?,
    val serverTimeUtc: String?,
    val isExpired: Boolean?,
    val isNotYetValid: Boolean?,
    val expectedIssuer: String?,
    val expectedAudience: String?,
    val issuerMatch: Boolean?,
    val audienceMatch: Boolean?
)

data class DebugHeadersResponse(
    val serverTimeUtc: String?,
    val hasAuthHeader: Boolean?,
    val authHeaderLength: Int?,
    val authHeaderPreview: String?,
    val hasCustomAuthHeader: Boolean?,
    val customAuthHeaderLength: Int?,
    val customAuthHeaderPreview: String?,
    val totalHeaderCount: Int?,
    val allHeaderNames: List<String>?,
    val allHeaders: Map<String, String>?
)
