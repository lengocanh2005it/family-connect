package com.familyconnect.app.repository.notificationrepository

import com.familyconnect.app.api.notifications.NotificationsApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.NotificationDto
import com.familyconnect.app.model.InboxEventType
import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.model.InboxTarget
import java.time.Instant
import javax.inject.Inject

class NotificationRepositoryImpl @Inject constructor(
    private val api: NotificationsApi,
) : NotificationRepository {
    override suspend fun page(cursor: String?) = when (val result = api.list(cursor)) {
        is ApiResult.Success -> ApiResult.Success(
            NotificationRepository.Page(result.value.items.map { it.toInboxItem() }, result.value.nextCursor),
        )
        is ApiResult.Failure -> result
    }

    override suspend fun unreadCount() = when (val result = api.unreadCount()) {
        is ApiResult.Success -> ApiResult.Success(result.value.count)
        is ApiResult.Failure -> result
    }

    override suspend fun markRead(id: String) = api.markRead(id)

    override suspend fun markAllRead() = api.markAllRead()
}

internal fun NotificationDto.toInboxItem(): InboxItem {
    val eventType = when (type) {
        "MEMBER_JOINED" -> InboxEventType.MemberJoined
        "COMMENT_ADDED" -> InboxEventType.CommentAdded
        "CHECKIN_CREATED" -> InboxEventType.CheckInCreated
        "DM_RECEIVED" -> InboxEventType.DirectMessage
        "GROUP_MESSAGES" -> InboxEventType.GroupMessages
        else -> InboxEventType.Unknown
    }
    val target = when (eventType) {
        InboxEventType.MemberJoined -> InboxTarget.Member(entityId)
        InboxEventType.CommentAdded -> parentId?.let { InboxTarget.Moment(it, entityId) } ?: InboxTarget.None
        InboxEventType.CheckInCreated -> InboxTarget.CheckIn(entityId)
        InboxEventType.DirectMessage -> parentId?.let(InboxTarget::Conversation) ?: InboxTarget.None
        InboxEventType.GroupMessages -> InboxTarget.Conversation(entityId)
        InboxEventType.Unknown -> InboxTarget.None
    }
    return InboxItem(
        id = id,
        type = eventType,
        target = target,
        actorName = actorDisplayName,
        count = count,
        latestAt = Instant.parse(latestAt),
        isRead = readAt != null,
    )
}
