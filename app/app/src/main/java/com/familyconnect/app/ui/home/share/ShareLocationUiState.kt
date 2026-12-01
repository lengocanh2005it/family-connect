package com.familyconnect.app.ui.home.share

import java.time.Instant
import java.time.LocalDateTime

internal enum class ShareDuration(val minutes: Long, val label: String) {
    M15(15, "15 min"),
    M30(30, "30 min"),
    H1(60, "1 hour");

    companion object {
        val Default = M30
    }
}

internal sealed interface ShareExpiry {
    data class After(val duration: ShareDuration) : ShareExpiry
    data class At(val dateTime: LocalDateTime) : ShareExpiry
}

internal data class ShareMember(val id: String, val name: String)

internal data class ShareRequest(
    val expiresAt: Instant,
    val recipientIds: List<String>,
    val everyone: Boolean,
)

internal sealed interface ShareLocationUiState {
    data object Loading : ShareLocationUiState
    data class Editing(
        val members: List<ShareMember>,
        val selectedIds: Set<String>,
        val expiry: ShareExpiry,
        val expiryError: String? = null,
        val starting: Boolean = false,
        val startError: String? = null,
    ) : ShareLocationUiState {
        val everyone: Boolean get() = members.isNotEmpty() && members.all { it.id in selectedIds }
        val canStart: Boolean get() = selectedIds.isNotEmpty() && expiryError == null && !starting
    }

    /** The share was created and the first fix sent; the screen closes. */
    data object Started : ShareLocationUiState
    data class Error(val message: String) : ShareLocationUiState
}
