package com.familyconnect.app.ui.inbox

import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant

internal data class InboxItem(
    val id: String,
    val title: UiText,
    val detail: UiText?,
    val latestAt: Instant,
    val unread: Boolean,
    val kind: NotificationType,
) {
    /** A family member asked for help (F20): the row is highlighted so it stands out. */
    val isHelp: Boolean get() = kind == NotificationType.HELP_REQUESTED
}

/** The Swagger enum `NotificationType`; [Unknown] keeps rows of a newer server readable. */
internal enum class NotificationType { MEMBER_JOINED, COMMENT_ADDED, CHECKIN_CREATED, DM_RECEIVED, GROUP_MESSAGES, HELP_REQUESTED, Unknown }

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
internal data class InboxNotice(val text: UiText, val retry: (() -> Unit)? = null)

internal sealed interface InboxUiState {
    data object Loading : InboxUiState
    data object Empty : InboxUiState
    data class Error(val message: UiText) : InboxUiState
    data class Content(val items: List<InboxItem>, val canLoadMore: Boolean, val loadingMore: Boolean = false) : InboxUiState {
        val hasUnread: Boolean get() = items.any { it.unread }
    }
}
