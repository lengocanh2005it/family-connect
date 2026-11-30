package com.familyconnect.app.dto

import com.familyconnect.app.api.notifications.NotificationsApiImpl
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.InboxEventType
import com.familyconnect.app.model.InboxTarget
import com.familyconnect.app.repository.notificationrepository.toInboxItem
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NotificationDtoTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val server = MockWebServer()
    private val api by lazy {
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        NotificationsApiImpl(retrofit, json)
    }

    @After fun tearDown() = server.shutdown()

    // Shape of NotificationPageDto in the API (notifications.dto.ts).
    private val page = """
        {"items":[
          {"id":"n1","familyId":"f1","type":"GROUP_MESSAGES","entityType":"CONVERSATION","entityId":"conv-1",
           "parentId":null,"actorId":"u2","actorDisplayName":"Bảo","count":5,
           "latestAt":"2026-12-01T08:00:05.000Z","readAt":null,"createdAt":"2026-12-01T08:00:01.000Z"},
          {"id":"n2","familyId":"f1","type":"COMMENT_ADDED","entityType":"COMMENT","entityId":"comment-1",
           "parentId":"moment-1","actorId":null,"actorDisplayName":null,"count":1,
           "latestAt":"2026-12-01T07:00:00.000Z","readAt":"2026-12-01T07:30:00.000Z","createdAt":"2026-12-01T07:00:00.000Z"}
        ],"nextCursor":"abc"}
    """.trimIndent()

    @Test fun pageParsesAndMapsTargets() {
        val dto = json.decodeFromString<NotificationPageDto>(page)
        assertEquals("abc", dto.nextCursor)
        val group = dto.items[0].toInboxItem()
        assertEquals(InboxEventType.GroupMessages, group.type)
        assertEquals(InboxTarget.Conversation("conv-1"), group.target)
        assertEquals(5, group.count)
        assertEquals(Instant.parse("2026-12-01T08:00:05Z"), group.latestAt)
        assertFalse(group.isRead)
        val comment = dto.items[1].toInboxItem()
        assertEquals(InboxTarget.Moment("moment-1", "comment-1"), comment.target)
        assertNull(comment.actorName)
        assertTrue(comment.isRead)
    }

    @Test fun eachEventTypeMapsToItsTarget() {
        val base = json.decodeFromString<NotificationPageDto>(page).items[0]
        assertEquals(InboxTarget.Member("p1"), base.copy(type = "MEMBER_JOINED", entityId = "p1").toInboxItem().target)
        assertEquals(InboxTarget.CheckIn("c1"), base.copy(type = "CHECKIN_CREATED", entityId = "c1").toInboxItem().target)
        assertEquals(
            InboxTarget.Conversation("dm-conv"),
            base.copy(type = "DM_RECEIVED", entityId = "m1", parentId = "dm-conv").toInboxItem().target,
        )
        val unknown = base.copy(type = "SOMETHING_NEW").toInboxItem()
        assertEquals(InboxEventType.Unknown, unknown.type)
        assertEquals(InboxTarget.None, unknown.target)
    }

    @Test fun apiCallsContractPaths() = runTest {
        server.enqueue(MockResponse().setBody(page))
        server.enqueue(MockResponse().setBody("""{"count":3}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"NOT_FOUND","message":"x"}"""))

        assertEquals(2, (api.list("abc") as ApiResult.Success).value.items.size)
        assertEquals("/v1/notifications?cursor=abc", server.takeRequest().path)
        assertEquals(ApiResult.Success(UnreadCountDto(3)), api.unreadCount())
        assertEquals("/v1/notifications/unread-count", server.takeRequest().path)
        assertEquals(ApiResult.Success(Unit), api.markRead("n1"))
        server.takeRequest().let { assertEquals("POST /v1/notifications/n1/read", "${it.method} ${it.path}") }
        assertEquals(ApiResult.Success(Unit), api.markAllRead())
        server.takeRequest().let { assertEquals("POST /v1/notifications/read-all", "${it.method} ${it.path}") }
        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), api.markRead("gone"))
    }
}
