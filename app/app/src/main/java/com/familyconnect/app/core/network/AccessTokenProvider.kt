package com.familyconnect.app.core.network

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class AccessToken(val value: String, val sessionId: Long, val generation: Long)

interface AccessTokenProvider {
    fun current(): AccessToken?
    suspend fun refresh(expired: AccessToken): AccessToken?
}

internal fun AccessToken.userId(): String? {
    val payload = value.split('.', limit = 3).getOrNull(1) ?: return null
    return try {
        val claims = Json.parseToJsonElement(Base64.getUrlDecoder().decode(payload).decodeToString()) as? JsonObject
        (claims?.get("sub") as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    } catch (_: IllegalArgumentException) {
        null
    }
}
