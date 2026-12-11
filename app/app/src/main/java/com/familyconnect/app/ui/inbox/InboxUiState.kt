package com.familyconnect.app.ui.inbox

import java.time.Instant

internal data class InboxItem(
    val id: String,
    val title: String,
    val detail: String?,
    val latestAt: Instant,
    val unread: Boolean,
    /** A family member asked for help (F20): the row carries its own icon so it stands out. */
    val isHelp: Boolean = false,
)

/** The screen a row opens. */
internal sealed interface InboxTarget {
    data class FamilyMembers(val familyId: String) : InboxTarget
    data class Moment(val momentId: String, val familyId: String) : InboxTarget
    /** The chat screen opens a family's group conversation by family id, not by conversation id. */
    data class GroupChat(val familyId: String) : InboxTarget
    /** The chat screen opens a direct conversation by the other member, not by conversation id. */
    data class DirectChat(val familyId: String, val peerUserId: String, val peerName: String?) : InboxTarget
    /** The family's check-in timeline. */
    data class CheckIns(val familyId: String) : InboxTarget
}

/** A one-off message for a toast; [retry] repeats the request that failed. */
internal data class InboxNotice(val text: String, val retry: (() -> Unit)? = null)

internal sealed interface InboxUiState {
    data object Loading : InboxUiState
    data object Empty : InboxUiState
    data class Error(val message: String) : InboxUiState
    data class Content(val items: List<InboxItem>, val canLoadMore: Boolean, val loadingMore: Boolean = false) : InboxUiState {
        val hasUnread: Boolean get() = items.any { it.unread }
    }
}
