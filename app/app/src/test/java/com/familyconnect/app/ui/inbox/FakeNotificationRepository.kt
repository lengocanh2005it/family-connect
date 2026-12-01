package com.familyconnect.app.ui.inbox

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.InboxEventType
import com.familyconnect.app.model.InboxItem
import com.familyconnect.app.model.InboxTarget
import com.familyconnect.app.repository.notificationrepository.NotificationRepository
import java.time.Instant
import kotlinx.coroutines.delay

internal class FakeNotificationRepository : NotificationRepository {
    /** Pages by cursor (null = newest). Queue failures in [pageFailures] to fail the next calls. */
    val pages = mutableMapOf<String?, NotificationRepository.Page>()
    val pageFailures = ArrayDeque<ApiError>()
    val requestedCursors = mutableListOf<String?>()
    var unread: ApiResult<Int> = ApiResult.Success(0)
    var markReadResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var markAllReadResult: ApiResult<Unit> = ApiResult.Success(Unit)
    val markedRead = mutableListOf<String>()
    var markAllReadCalls = 0

    override suspend fun page(cursor: String?): ApiResult<NotificationRepository.Page> {
        delay(10)
        requestedCursors += cursor
        pageFailures.removeFirstOrNull()?.let { return ApiResult.Failure(it) }
        return ApiResult.Success(pages[cursor] ?: NotificationRepository.Page(emptyList(), null))
    }

    /** Answers [unreadCount]; replace it to hold a call. */
    var unreadAnswer: suspend () -> ApiResult<Int> = { unread }

    override suspend fun unreadCount() = unreadAnswer()

    override suspend fun markRead(id: String): ApiResult<Unit> {
        markedRead += id
        return markReadResult
    }

    override suspend fun markAllRead(): ApiResult<Unit> {
        markAllReadCalls++
        return markAllReadResult
    }
}

internal fun inboxItem(
    id: String,
    isRead: Boolean = false,
    type: InboxEventType = InboxEventType.GroupMessages,
    target: InboxTarget = InboxTarget.Conversation("conv-1"),
    count: Int = 1,
) = InboxItem(id, type, target, "Bảo", count, Instant.parse("2026-12-01T08:00:00Z"), isRead)
