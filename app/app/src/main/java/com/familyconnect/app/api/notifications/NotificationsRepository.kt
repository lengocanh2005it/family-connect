package com.familyconnect.app.api.notifications

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// Mirrors api/src/modules/notifications/presentation/notifications.dto.ts (OpenAPI tag "notifications").
// `type` and `entityType` stay strings so a type added later on the server does not break decoding.
@Serializable
internal data class NotificationDto(
    val id: String,
    val familyId: String,
    val type: String,
    val entityType: String,
    val entityId: String,
    val parentId: String?,
    val actorId: String?,
    val actorDisplayName: String?,
    val count: Int,
    val latestAt: String,
    val readAt: String?,
    val createdAt: String,
)

@Serializable
internal data class NotificationPageDto(val items: List<NotificationDto>, val nextCursor: String?)

@Serializable
internal data class UnreadCountDto(val count: Int)

internal interface NotificationsRepository {
    suspend fun list(cursor: String?): ApiResult<NotificationPageDto>
    suspend fun unreadCount(): ApiResult<Int>
    suspend fun markRead(id: String): ApiResult<Unit>
    suspend fun markAllRead(): ApiResult<Unit>
}

internal interface NotificationsService {
    @GET("v1/notifications")
    suspend fun list(@Query("cursor") cursor: String? = null, @Query("limit") limit: Int? = null): Response<NotificationPageDto>

    @GET("v1/notifications/unread-count")
    suspend fun unreadCount(): Response<UnreadCountDto>

    @POST("v1/notifications/{id}/read")
    suspend fun markRead(@Path("id") id: String): Response<Unit>

    @POST("v1/notifications/read-all")
    suspend fun markAllRead(): Response<Unit>
}

internal class RetrofitNotificationsRepository @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : NotificationsRepository {
    private val service = retrofit.create(NotificationsService::class.java)

    override suspend fun list(cursor: String?) = json.apiCall { service.list(cursor, PAGE_SIZE) }

    override suspend fun unreadCount(): ApiResult<Int> = when (val result = json.apiCall { service.unreadCount() }) {
        is ApiResult.Success -> ApiResult.Success(result.value.count)
        is ApiResult.Failure -> result
    }

    override suspend fun markRead(id: String) = json.apiCall(empty = Unit) { service.markRead(id) }

    override suspend fun markAllRead() = json.apiCall(empty = Unit) { service.markAllRead() }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
