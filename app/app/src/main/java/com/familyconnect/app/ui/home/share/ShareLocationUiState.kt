package com.familyconnect.app.ui.home.share

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import java.time.LocalDateTime

internal enum class ShareDuration(val minutes: Long, val labelRes: Int) {
    M15(15, R.string.share_duration_15_minutes),
    M30(30, R.string.share_duration_30_minutes),
    H1(60, R.string.share_duration_1_hour);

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
    val familyId: String,
    val expiresAt: Instant,
    val recipientIds: List<String>,
    val everyone: Boolean,
)

internal data class ShareStarted(val toast: UiText?)

internal sealed interface ShareLocationUiState {
    data object Loading : ShareLocationUiState
    data class Editing(
        val members: List<ShareMember>,
        val selectedIds: Set<String>,
        val expiry: ShareExpiry,
        val expiryError: UiText? = null,
        val familyId: String? = null,
        val isStarting: Boolean = false,
        val startError: UiText? = null,
        val keepInBackground: Boolean = false,
    ) : ShareLocationUiState {
        val everyone: Boolean get() = members.isNotEmpty() && members.all { it.id in selectedIds }
        val canStart: Boolean get() = familyId != null && selectedIds.isNotEmpty() && expiryError == null && !isStarting
    }
    data class Error(val message: UiText) : ShareLocationUiState
}
