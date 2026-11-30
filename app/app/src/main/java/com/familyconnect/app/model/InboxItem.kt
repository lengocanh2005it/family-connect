package com.familyconnect.app.model

import java.time.Instant

/** One Inbox row (F19). A GROUP_MESSAGES row collapses [count] chat messages. */
data class InboxItem(
    val id: String,
    val type: InboxEventType,
    val target: InboxTarget,
    val actorName: String?,
    val count: Int,
    val latestAt: Instant,
    val isRead: Boolean,
)

enum class InboxEventType { MemberJoined, CommentAdded, CheckInCreated, DirectMessage, GroupMessages, Unknown }

/** What opening a row shows. Built from `entityId` / `parentId` as documented in the notifications contract. */
sealed interface InboxTarget {
    data class Conversation(val conversationId: String) : InboxTarget
    data class Moment(val momentId: String, val commentId: String) : InboxTarget
    data class CheckIn(val checkInId: String) : InboxTarget
    data class Member(val profileId: String) : InboxTarget
    data object None : InboxTarget
}
