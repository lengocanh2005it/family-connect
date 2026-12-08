package com.familyconnect.app.core.realtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val FAMILY = "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70"
private const val CONVERSATION = "1c9a4c5f-8b63-4c9f-8b62-3a4d5e6f7a81"
private const val MESSAGE = "2dab5d60-9c74-4dab-9c73-4b5e6f7a8b92"

/** Frames copied from docs/contracts/realtime-hints.md. */
class RealtimeFrameTest {
    @Test
    fun readyMeansRefetchEverything() {
        assertEquals(RealtimeEvent.Resync, parseRealtimeFrame("""{"event":"ready"}"""))
    }

    @Test
    fun readsEachHintTypeFromTheContract() {
        assertEquals(
            RealtimeEvent.MessageCreated(FAMILY, CONVERSATION, MESSAGE),
            parseRealtimeFrame(
                """{ "event": "hint", "data": { "v": 1, "type": "message.created", "familyId": "$FAMILY", "conversationId": "$CONVERSATION", "messageId": "$MESSAGE", "occurredAt": "2026-12-02T08:30:00.000Z" } }""",
            ),
        )
        assertEquals(
            RealtimeEvent.LocationUpdated(FAMILY, "3ebc6e71-ad85-4ebc-8d84-5c6f7a8b9ca3"),
            parseRealtimeFrame(
                """{ "event": "hint", "data": { "v": 1, "type": "location.updated", "familyId": "$FAMILY", "profileId": "3ebc6e71-ad85-4ebc-8d84-5c6f7a8b9ca3", "occurredAt": "2026-12-02T08:30:00.000Z" } }""",
            ),
        )
        assertEquals(
            RealtimeEvent.MomentCreated(FAMILY, "4fcd7f82-be96-4fcd-9e95-6d7a8b9cadb4"),
            parseRealtimeFrame(
                """{ "event": "hint", "data": { "v": 1, "type": "moment.created", "familyId": "$FAMILY", "momentId": "4fcd7f82-be96-4fcd-9e95-6d7a8b9cadb4", "occurredAt": "2026-12-02T08:30:00.000Z" } }""",
            ),
        )
        assertEquals(
            RealtimeEvent.NotificationCreated("50de8093-cfa7-40de-8fa6-7e8b9cadbec5"),
            parseRealtimeFrame(
                """{ "event": "hint", "data": { "v": 1, "type": "notification.created", "notificationId": "50de8093-cfa7-40de-8fa6-7e8b9cadbec5", "occurredAt": "2026-12-02T08:30:00.000Z" } }""",
            ),
        )
    }

    @Test
    fun ignoresUnknownFieldsSoNewServerFieldsDoNotBreakOldApps() {
        assertEquals(
            RealtimeEvent.NotificationCreated("n-1"),
            parseRealtimeFrame("""{"event":"hint","extra":1,"data":{"v":1,"type":"notification.created","notificationId":"n-1","newField":true}}"""),
        )
    }

    @Test
    fun dropsFramesItCannotUnderstand() {
        listOf(
            """{"event":"something-new"}""",
            """{"event":"hint","data":{"v":2,"type":"message.created","familyId":"f","conversationId":"c","messageId":"m"}}""",
            """{"event":"hint","data":{"v":1,"type":"poll.created","pollId":"p"}}""",
            """{"event":"hint","data":{"v":1,"type":"message.created","familyId":"f"}}""",
            """{"event":"hint","data":{"v":1,"type":"message.created","familyId":7,"conversationId":"c","messageId":"m"}}""",
            """{"event":"hint","data":"oops"}""",
            """[1,2]""",
            """not json""",
        ).forEach { assertNull(it, parseRealtimeFrame(it)) }
    }
}
