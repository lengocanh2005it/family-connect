package com.familyconnect.app.dto

import com.familyconnect.app.api.chat.ChatApiImpl
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.isSyncCursorInvalid
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class MessageChangesDtoTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val server = MockWebServer()
    private val api by lazy {
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        ChatApiImpl(retrofit, json)
    }

    @After fun tearDown() = server.shutdown()

    // Shape of MessageChangesResponseDto in the API (message-response.dto.ts, shared/sync.dto.ts).
    private val body = """
        {"changes":[
          {"id":"m2","conversationId":"c1","senderId":"u1","clientMessageId":"k2","type":"TEXT",
           "body":"Dinner at 7?","createdAt":"2026-12-01T10:00:02.000Z"}
         ],
         "tombstones":[{"id":"m1","deletedAt":"2026-12-01T10:00:03.000Z"}],
         "nextCursor":"eyJ2IjoxfQ.c2ln","hasMore":true}
    """.trimIndent()

    @Test fun parsesThePageAndCallsTheContractPath() = runTest {
        server.enqueue(MockResponse().setBody(body))
        server.enqueue(MockResponse().setBody(body))

        val page = (api.messageChanges("c1", null, null) as ApiResult.Success).value
        assertEquals("/v1/conversations/c1/messages/changes", server.takeRequest().path)
        assertEquals("Dinner at 7?", page.changes.single().body)
        assertEquals(SyncTombstone("m1", "2026-12-01T10:00:03.000Z"), page.tombstones.single())
        assertEquals("eyJ2IjoxfQ.c2ln", page.nextCursor)
        assertTrue(page.hasMore)

        api.messageChanges("c1", page.nextCursor, 50)
        val request = server.takeRequest().requestUrl!!
        assertEquals("eyJ2IjoxfQ.c2ln", request.queryParameter("since"))
        assertEquals("50", request.queryParameter("limit"))
        assertNull(request.queryParameter("cursor"))
    }

    @Test fun invalidCursorIsRecognised() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"code":"SYNC_CURSOR_INVALID","message":"Invalid sync cursor"}"""))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"code":"VALIDATION_FAILED","message":"x"}"""))

        assertTrue((api.messageChanges("c1", "bad", null) as ApiResult.Failure).error.isSyncCursorInvalid)
        assertEquals(false, (api.messageChanges("c1", null, 0) as ApiResult.Failure).error.isSyncCursorInvalid)
    }
}
