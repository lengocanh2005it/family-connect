package com.familyconnect.app.core.session.tokenstore

data class AuthTokens(val accessToken: String, val refreshToken: String, val expiresAtMillis: Long)

interface TokenStore {
    suspend fun read(): AuthTokens?
    suspend fun write(tokens: AuthTokens)
    suspend fun clear()
}
