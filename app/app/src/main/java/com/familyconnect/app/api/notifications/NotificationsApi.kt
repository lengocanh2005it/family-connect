package com.familyconnect.app.api.notifications

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.dto.NotificationPageDto
import com.familyconnect.app.dto.UnreadCountDto
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface NotificationsApi {
    suspend fun list(cursor: String?): ApiResult<NotificationPageDto>
    suspend fun unreadCount(): ApiResult<UnreadCountDto>
    suspend fun markRead(id: String): ApiResult<Unit>
    suspend fun markAllRead(): ApiResult<Unit>
}

internal interface NotificationsService {
    @GET("v1/notifications")
    suspend fun list(@Query("cursor") cursor: String?): Response<NotificationPageDto>

    @GET("v1/notifications/unread-count")
    suspend fun unreadCount(): Response<UnreadCountDto>

    @POST("v1/notifications/{id}/read")
    suspend fun markRead(@Path("id") id: String): Response<Unit>

    @POST("v1/notifications/read-all")
    suspend fun markAllRead(): Response<Unit>
}

class NotificationsApiImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : NotificationsApi {
    private val service = retrofit.create(NotificationsService::class.java)

    override suspend fun list(cursor: String?) = json.apiCall { service.list(cursor) }

    override suspend fun unreadCount() = json.apiCall { service.unreadCount() }

    override suspend fun markRead(id: String) = json.apiCall(empty = Unit) { service.markRead(id) }

    override suspend fun markAllRead() = json.apiCall(empty = Unit) { service.markAllRead() }
}
