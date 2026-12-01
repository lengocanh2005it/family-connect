package com.familyconnect.app.repository.notificationrepository

import com.familyconnect.app.api.notifications.NotificationsApi
import com.familyconnect.app.core.database.CacheDao
import com.familyconnect.app.core.database.CachedNotificationEntity
import com.familyconnect.app.core.database.SyncStreams
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.NotificationDto
import com.familyconnect.app.model.InboxEventType
import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.model.InboxTarget
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** The newest page is saved in the offline cache and shown from it while offline (F21). */
class NotificationRepositoryImpl @Inject constructor(
    private val api: NotificationsApi,
    private val cache: CacheDao,
    private val clock: Clock,
) : NotificationRepository {
    override suspend fun page(cursor: String?): ApiResult<NotificationRepository.Page> = when (val result = api.list(cursor)) {
        is ApiResult.Success -> {
            if (cursor == null) {
                cache.replaceNotifications(result.value.items.mapIndexed { i, n -> CachedNotificationEntity.from(n, i) }, clock.millis())
            }
            ApiResult.Success(NotificationRepository.Page(result.value.items.map { it.toInboxItem() }, result.value.nextCursor))
        }
        is ApiResult.Failure -> {
            val cached = cache.sync(SyncStreams.NOTIFICATIONS)?.takeIf { cursor == null && result.error == ApiError.Network }
            // Offline: the saved newest page, with nothing older to load until the device is back online.
            if (cached != null) ApiResult.Success(NotificationRepository.Page(cache.notifications().map { it.toDto().toInboxItem() }, null)) else result
        }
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
