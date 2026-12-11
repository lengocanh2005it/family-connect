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
        assertEquals(expected, decode(""""location":{"latitude":10.0,"longitude":106.0},"""))
    }

    @Test fun aDirectConversationDecodesItsPeer() {
        val dto = json.decodeFromString(
            DirectConversationDto.serializer(),
            """{"id":"dm-1","familyId":"f-1","type":"DIRECT","createdAt":"2026-11-27T02:00:00.000Z","peerUserId":"u-2"}""",
        )
        assertEquals(DirectConversationDto("dm-1", "f-1", "DIRECT", "2026-11-27T02:00:00.000Z", "u-2"), dto)
    }
}
