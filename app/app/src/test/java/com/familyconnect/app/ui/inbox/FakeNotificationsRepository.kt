package com.familyconnect.app.ui.inbox

import com.familyconnect.app.api.notifications.NotificationDto
import com.familyconnect.app.api.notifications.NotificationPageDto
import com.familyconnect.app.api.notifications.NotificationsRepository
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.CompletableDeferred

internal class FakeNotificationsRepository : NotificationsRepository {
    val pages = mutableMapOf<String?, ApiResult<NotificationPageDto>>(null to ApiResult.Success(NotificationPageDto(emptyList(), null)))
    var unread: ApiResult<Int> = ApiResult.Success(0)
    var readResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var readAllResult: ApiResult<Unit> = ApiResult.Success(Unit)
    val reads = mutableListOf<String>()
    var readAllCalls = 0

    fun firstPage(vararg items: NotificationDto, next: String? = null) {
        pages[null] = ApiResult.Success(NotificationPageDto(items.toList(), next))
    }

    var listCalls = 0
    /** When set, the next list call waits for it, so a test can act while the request is in flight. */
    var listGate: CompletableDeferred<Unit>? = null

    override suspend fun list(cursor: String?): ApiResult<NotificationPageDto> {
        listCalls++
        val result = pages.getValue(cursor)
        listGate?.also { listGate = null }?.await()
        return result
    }
    var unreadCalls = 0
    override suspend fun unreadCount(): ApiResult<Int> {
        unreadCalls++
        return unread
    }
    override suspend fun markRead(id: String): ApiResult<Unit> {
        reads += id
        return readResult
    }
    override suspend fun markAllRead(): ApiResult<Unit> {
        readAllCalls++
        return readAllResult
    }
}
