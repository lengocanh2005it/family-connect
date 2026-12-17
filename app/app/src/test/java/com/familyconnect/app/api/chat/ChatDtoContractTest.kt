package com.familyconnect.app.api.chat

import com.familyconnect.app.di.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Test

/** Decoding with the app's own Json, against the message shape in the OpenAPI (tag "chat"). */
class ChatDtoContractTest {
    private val json = NetworkModule.json()
    private val expected = MessageDto("m-1", "dm-1", "u-1", "c-1", "TEXT", "Dinner at 7?", "2026-11-27T02:05:00.000Z")

    private fun decode(location: String) = json.decodeFromString(
        MessageDto.serializer(),
        """{"id":"m-1","conversationId":"dm-1","senderId":"u-1","clientMessageId":"c-1","type":"TEXT","body":"Dinner at 7?",$location"createdAt":"2026-11-27T02:05:00.000Z"}""",
    )

    @Test fun aMessageDecodesWhetherLocationIsAbsentNullOrPresent() {
        assertEquals(expected, decode(""))
        assertEquals(expected, decode(""""location":null,"""))
        assertEquals(
            expected.copy(location = LocationSnapshotDto(10.0, 106.0, 5.0, "2026-11-27T02:04:00.000Z")),
            decode(""""location":{"lat":10.0,"lon":106.0,"accuracy":5.0,"capturedAt":"2026-11-27T02:04:00.000Z"},"""),
        )
    }

    @Test fun aHelpMessageDecodesItsTextAndLocationSnapshot() {
        val dto = json.decodeFromString(
            MessageDto.serializer(),
            """{"id":"m-2","conversationId":"g-1","senderId":"u-1","clientMessageId":"c-2","type":"HELP","body":"Please call me",""" +
                """"location":{"lat":10.5,"lon":106.5,"accuracy":12.5,"capturedAt":"2026-12-01T08:59:00.000Z"},"createdAt":"2026-12-01T09:00:00.000Z"}""",
        )

        assertEquals("HELP", dto.type)
        assertEquals("Please call me", dto.body)
        assertEquals(LocationSnapshotDto(10.5, 106.5, 12.5, "2026-12-01T08:59:00.000Z"), dto.location)
    }

    @Test fun aTextRequestKeepsItsOldShapeAndAHelpRequestAddsTypeAndLocation() {
        val encode = { request: SendMessageRequest -> json.encodeToString(SendMessageRequest.serializer(), request) }

        assertEquals("""{"clientMessageId":"c-1","body":"hi"}""", encode(SendMessageRequest("c-1", "hi")))
        assertEquals(
            """{"clientMessageId":"c-2","body":"Please call me","type":"HELP"}""",
            encode(SendMessageRequest("c-2", "Please call me", "HELP")),
        )
        assertEquals(
            """{"clientMessageId":"c-3","body":"Please call me","type":"HELP",""" +
                """"location":{"lat":10.5,"lon":106.5,"accuracy":12.5,"capturedAt":"2026-12-01T08:59:00Z"}}""",
            encode(SendMessageRequest("c-3", "Please call me", "HELP", LocationSnapshotDto(10.5, 106.5, 12.5, "2026-12-01T08:59:00Z"))),
        )
    }

    @Test fun aPhotoRequestCarriesOnlyItsMediaId() {
        val dto = json.decodeFromString(
            MessageDto.serializer(),
            """{"id":"m-4","conversationId":"g-1","senderId":"u-1","clientMessageId":"c-4","type":"PHOTO","body":null,""" +
                """"mediaId":"a-media","location":null,"createdAt":"2026-12-01T09:02:00.000Z"}""",
        )

        assertEquals("PHOTO", dto.type)
        assertEquals("a-media", dto.mediaId)
        assertEquals(null, dto.body)
        assertEquals(
            """{"clientMessageId":"c-5","type":"PHOTO","mediaId":"a-media"}""",
            json.encodeToString(SendMessageRequest.serializer(), SendMessageRequest("c-5", type = "PHOTO", mediaId = "a-media")),
        )
    }

    /** Tolerant reader (06-api-versioning.md, 6.7.3): the gate lets the server add message types. */
    @Test fun aMessageTypeThisVersionDoesNotKnowDecodesAndDoesNotFailThePage() {
        val page = json.decodeFromString(
            MessagePageDto.serializer(),
            """{"items":[""" +
                """{"id":"m-3","conversationId":"g-1","senderId":"u-1","clientMessageId":"c-3","type":"FUTURE_TYPE","body":null,""" +
                """"location":null,"futureField":{"any":1},"createdAt":"2026-12-01T09:01:00.000Z"},""" +
                """{"id":"m-2","conversationId":"g-1","senderId":"u-1","clientMessageId":"c-2","type":"TEXT","body":"hi","createdAt":"2026-12-01T09:00:00.000Z"}""" +
                """],"nextCursor":null}""",
        )

        assertEquals(listOf("FUTURE_TYPE", "TEXT"), page.items.map { it.type })
        assertEquals(listOf(null, "hi"), page.items.map { it.body })
    }

    @Test fun aDirectConversationDecodesItsPeer() {
        val dto = json.decodeFromString(
            DirectConversationDto.serializer(),
            """{"id":"dm-1","familyId":"f-1","type":"DIRECT","createdAt":"2026-11-27T02:00:00.000Z","peerUserId":"u-2"}""",
        )
        assertEquals(DirectConversationDto("dm-1", "f-1", "DIRECT", "2026-11-27T02:00:00.000Z", "u-2"), dto)
    }
}
