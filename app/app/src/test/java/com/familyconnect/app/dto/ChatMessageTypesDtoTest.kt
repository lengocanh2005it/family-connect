package com.familyconnect.app.dto

import com.familyconnect.app.api.chat.ChatApiImpl
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.repository.chatrepository.ChatRepositoryImpl
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Message types (F18, PR #150): the send request and response shapes of send-message.dto.ts. */
class ChatMessageTypesDtoTest {
    private val json = NetworkModule.json()
    private val server = MockWebServer()
    private val repository by lazy {
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        ChatRepositoryImpl(ChatApiImpl(retrofit, json), mockk(relaxed = true), java.time.Clock.systemUTC())
    }

    @After fun tearDown() = server.shutdown()

    private val locationMessage = """
        {"id":"m1","conversationId":"c1","senderId":"u1","clientMessageId":"k1","type":"LOCATION",
         "body":null,"location":{"lat":12.5,"lon":100.25,"accuracy":15,"capturedAt":"2026-12-01T08:59:00.000Z"},
         "createdAt":"2026-12-01T09:00:00.000Z"}
    """.trimIndent()

    private fun sentBody(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test fun locationIsSentAsALocationTypedSnapshot() = runTest {
        server.enqueue(MockResponse().setBody(locationMessage))
        val location = ChatLocation(12.5, 100.25, 15.0, Instant.parse("2026-12-01T08:59:00Z"))

        val stored = (repository.sendLocation("c1", "k1", location) as ApiResult.Success).value

        val expected = Json.parseToJsonElement(
            """{"clientMessageId":"k1","type":"LOCATION","location":{"lat":12.5,"lon":100.25,"accuracy":15.0,"capturedAt":"2026-12-01T08:59:00Z"}}""",
        )
        assertEquals(expected, sentBody())
        assertEquals(LocationSnapshotDto(12.5, 100.25, 15.0, "2026-12-01T08:59:00.000Z"), stored.location)
        assertEquals(MessageType.LOCATION, stored.type)
    }

    @Test fun textIsSentWithoutTypeOrOtherPayloads() = runTest {
        server.enqueue(MockResponse().setBody(locationMessage))

        repository.send("c1", "k2", "Dinner at 7?")

        assertEquals(Json.parseToJsonElement("""{"clientMessageId":"k2","body":"Dinner at 7?"}"""), sentBody())
    }

    @Test fun textResponseWithNullLocationDecodes() {
        val text = json.decodeFromString(
            MessageResponse.serializer(),
            """{"id":"m2","conversationId":"c1","senderId":"u1","clientMessageId":"k2","type":"TEXT","body":"hi","location":null,"createdAt":"2026-12-01T09:00:00.000Z"}""",
        )
        assertEquals(null, text.location)
        assertEquals("hi", text.body)
    }
}
