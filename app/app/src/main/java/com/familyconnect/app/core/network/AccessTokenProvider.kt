package com.familyconnect.app.core.network

data class AccessToken(val value: String, val sessionId: Long, val generation: Long)

interface AccessTokenProvider {
    fun current(): AccessToken?
    suspend fun refresh(expired: AccessToken): AccessToken?
}
