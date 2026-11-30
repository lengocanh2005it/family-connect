package com.familyconnect.app.repository.notificationrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.InboxItem

interface NotificationRepository {
    data class Page(val items: List<InboxItem>, val nextCursor: String?)

    /** Newest first. Pass the previous [Page.nextCursor], or null for the newest page. */
    suspend fun page(cursor: String?): ApiResult<Page>
    suspend fun unreadCount(): ApiResult<Int>
    suspend fun markRead(id: String): ApiResult<Unit>
    suspend fun markAllRead(): ApiResult<Unit>
}
