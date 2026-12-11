package com.familyconnect.app.api.notifications

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NotificationsRepositoryTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var repository: RetrofitNotificationsRepository

    @Before fun setUp() {
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        repository = RetrofitNotificationsRepository(retrofit, json)
    }

    @After fun tearDown() { server.shutdown() }

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun decodesAPageAsTheSwaggerContractDescribesIt() = runTest {
        server.enqueue(
            json(
                200,
                """{"items":[{"id":"n1","familyId":"f1","type":"GROUP_MESSAGES","entityType":"CONVERSATION",
                "entityId":"c1","parentId":null,"actorId":"u2","actorDisplayName":"Bảo","count":5,
                "latestAt":"2026-12-08T08:00:05.000Z","readAt":null,"createdAt":"2026-12-08T08:00:01.000Z"}],
                "nextCursor":"abc"}""",
            ),
        )

        val page = (repository.list("prev") as ApiResult.Success).value

        assertEquals("/v1/notifications?cursor=prev&limit=20", server.takeRequest().path)
        assertEquals(
            NotificationDto("n1", "f1", "GROUP_MESSAGES", "CONVERSATION", "c1", null, "u2", "Bảo", 5,
                "2026-12-08T08:00:05.000Z", null, "2026-12-08T08:00:01.000Z"),
            page.items.single(),
        )
        assertEquals("abc", page.nextCursor)
    }

    @Test fun readsTheUnreadCount() = runTest {
        server.enqueue(json(200, """{"count":3}"""))

        assertEquals(ApiResult.Success(3), repository.unreadCount())
        assertEquals("/v1/notifications/unread-count", server.takeRequest().path)
    }

    @Test fun markReadAcceptsNoContentAndReportsNotFound() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(json(404, """{"code":"NOT_FOUND","message":"Not found"}"""))

        assertEquals(ApiResult.Success(Unit), repository.markRead("n1"))
        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), repository.markRead("n2"))
        val first = server.takeRequest()
        assertEquals("POST /v1/notifications/n1/read", "${first.method} ${first.path}")
    }

    @Test fun markAllReadPostsToReadAll() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(ApiResult.Success(Unit), repository.markAllRead())
        val request = server.takeRequest()
        assertEquals("POST /v1/notifications/read-all", "${request.method} ${request.path}")
    }
}
