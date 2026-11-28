package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(val email: String, val password: String, val displayName: String)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class RefreshTokenRequest(val refreshToken: String)

@Serializable
data class RegisteredProfile(val id: String)

@Serializable
data class AuthTokensResponse(val accessToken: String, val refreshToken: String, val expiresIn: Long)
