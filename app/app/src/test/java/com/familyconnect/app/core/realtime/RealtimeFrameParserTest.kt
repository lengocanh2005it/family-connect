package com.familyconnect.app.core.realtime

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class RealtimeFrameParserTest {
    private val family = "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70"
    private val at = "2026-12-02T08:30:00.000Z"

    private fun hint(data: String) = RealtimeFrameParser.parse("""{"event":"hint","data":$data}""")

    @Test fun readyFrame() {
        assertEquals(RealtimeFrame.Ready, RealtimeFrameParser.parse("""{"event":"ready"}"""))
    }

    @Test fun messageCreated() {
        val frame = hint(
            """{"v":1,"type":"message.created","familyId":"$family","conversationId":"c1","messageId":"m1","occurredAt":"$at"}""",
        )
        assertEquals(RealtimeFrame.HintFrame(Hint.MessageCreated(family, "c1", "m1", Instant.parse(at))), frame)
    }

    @Test fun locationUpdated() {
        val frame = hint("""{"v":1,"type":"location.updated","familyId":"$family","profileId":"p1","occurredAt":"$at"}""")
        assertEquals(RealtimeFrame.HintFrame(Hint.LocationUpdated(family, "p1", Instant.parse(at))), frame)
    }

    @Test fun momentCreated() {
        val frame = hint("""{"v":1,"type":"moment.created","familyId":"$family","momentId":"x1","occurredAt":"$at"}""")
        assertEquals(RealtimeFrame.HintFrame(Hint.MomentCreated(family, "x1", Instant.parse(at))), frame)
    }

    @Test fun notificationCreated() {
        val frame = hint("""{"v":1,"type":"notification.created","notificationId":"n1","occurredAt":"$at"}""")
        assertEquals(RealtimeFrame.HintFrame(Hint.NotificationCreated("n1", Instant.parse(at))), frame)
    }

    @Test fun unknownFieldsAreIgnored() {
        val frame = hint("""{"v":1,"type":"notification.created","notificationId":"n1","occurredAt":"$at","extra":{"a":1}}""")
        assertEquals(RealtimeFrame.HintFrame(Hint.NotificationCreated("n1", Instant.parse(at))), frame)
    }

    @Test fun onlyHintVersionOneIsRead() {
        val ids = """"type":"notification.created","notificationId":"n1","occurredAt":"$at""""
        assertEquals(RealtimeFrame.Ignored, hint("""{$ids}"""))
        assertEquals(RealtimeFrame.Ignored, hint("""{"v":2,$ids}"""))
        assertEquals(RealtimeFrame.Ignored, hint("""{"v":"1",$ids}"""))
        assertEquals(
            RealtimeFrame.HintFrame(Hint.NotificationCreated("n1", Instant.parse(at))),
            hint("""{"v":1,$ids}"""),
        )
    }

    @Test fun unknownEventOrTypeIsIgnored() {
        assertEquals(RealtimeFrame.Ignored, RealtimeFrameParser.parse("""{"event":"presence","data":{}}"""))
        assertEquals(RealtimeFrame.Ignored, hint("""{"v":1,"type":"place.entered","placeId":"p","occurredAt":"$at"}"""))
    }

    @Test fun malformedFramesAreIgnored() {
        listOf(
            "not json",
            "[]",
            """{"event":"hint"}""",
            """{"event":"hint","data":"x"}""",
            """{"v":1,"type":"notification.created","notificationId":"n1"}""".let { """{"event":"hint","data":$it}""" },
            """{"event":"hint","data":{"v":1,"type":"notification.created","notificationId":"n1","occurredAt":"yesterday"}}""",
            """{"event":"hint","data":{"v":1,"type":"notification.created","notificationId":7,"occurredAt":"$at"}}""",
        ).forEach { assertEquals(it, RealtimeFrame.Ignored, RealtimeFrameParser.parse(it)) }
    }
}
