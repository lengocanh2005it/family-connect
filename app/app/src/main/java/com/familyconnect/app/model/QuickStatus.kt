package com.familyconnect.app.model

import java.time.Instant

internal data class QuickStatus(
    val text: String,
    val emoji: String?,
    val expiresAt: Instant,
) {
    fun isActiveAt(now: Instant): Boolean = expiresAt.isAfter(now)

    companion object {
        const val MAX_TEXT_LENGTH = 40
        const val MAX_EMOJI_LENGTH = 32

        fun from(text: String?, emoji: String?, expiresAt: String?): QuickStatus? {
            val body = text?.takeIf { it.isNotBlank() } ?: return null
            val expiry = expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
            return QuickStatus(body, emoji?.takeIf { it.isNotBlank() }, expiry)
        }
    }
}

internal fun QuickStatus?.activeAt(now: Instant): QuickStatus? = this?.takeIf { it.isActiveAt(now) }
