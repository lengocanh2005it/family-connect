package com.familyconnect.app.ui.chat.thread

import com.familyconnect.app.dto.LocationSnapshotDto
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.message
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTimelineTest {
    @Test fun senderLabelsMarkEachRunOfIncomingGroupMessagesOnce() {
        val items = ChatTimeline.merge(
            emptyList(),
            listOf(
                message("a", "2026-12-01T10:00:01Z", senderId = "anh"),
                message("b", "2026-12-01T10:00:02Z", senderId = "anh"),
                message("c", "2026-12-01T10:00:03Z", senderId = ME),
                message("d", "2026-12-01T10:00:04Z", senderId = "anh"),
                message("e", "2026-12-01T10:00:05Z", senderId = "left"),
            ),
        )

        assertEquals(
            listOf("Anh", null, null, "Anh", ChatTimeline.FORMER_MEMBER),
            ChatTimeline.senderLabels(items, ME, mapOf("anh" to "Anh")),
        )
        // A DM has no names: no labels.
        assertEquals(List(5) { null }, ChatTimeline.senderLabels(items, ME, null))
    }

    @Test fun eachMessageTypeMapsToItsContentAndUnknownTypesNeverCrash() {
        val snapshot = LocationSnapshotDto(12.5, 100.25, 15.0, "2026-12-01T08:59:00.000Z")
        val contents = ChatTimeline.merge(
            emptyList(),
            listOf(
                message("a", "2026-12-01T10:00:01Z", body = "hi"),
                message("b", "2026-12-01T10:00:02Z", type = "LOCATION", body = null, location = snapshot),
                message("c", "2026-12-01T10:00:03Z", type = "PHOTO", body = null, mediaId = "media-c"),
                message("d", "2026-12-01T10:00:04Z", type = "VOICE", body = null),
                // A payload missing for its type, or a capture time that does not parse.
                message("e", "2026-12-01T10:00:05Z", type = "LOCATION", body = null),
                message("f", "2026-12-01T10:00:06Z", type = "LOCATION", body = null, location = snapshot.copy(capturedAt = "soon")),
                message("g", "2026-12-01T10:00:07Z", type = "TEXT", body = null),
                message("h", "2026-12-01T10:00:08Z", type = "PHOTO", body = null),
            ),
        ).map { it.content }

        assertEquals(
            listOf(
                ChatContent.Text("hi"),
                ChatContent.Location(ChatLocation(12.5, 100.25, 15.0, Instant.parse("2026-12-01T08:59:00Z"))),
                ChatContent.Photo("media-c"),
                ChatContent.Unsupported,
                ChatContent.Unsupported,
                ChatContent.Unsupported,
                ChatContent.Unsupported,
                ChatContent.Unsupported,
            ),
            contents,
        )
    }

    @Test fun ordersByServerTimeThenIdWhateverTheArrivalOrder() {
        val a = message("a", "2026-12-01T10:00:00Z")
        val b = message("b", "2026-12-01T10:00:00Z")
        val c = message("c", "2026-12-01T10:00:01.500Z")
        val d = message("d", "2026-12-01T09:59:59Z")
        val merged = ChatTimeline.merge(ChatTimeline.merge(emptyList(), listOf(c, a)), listOf(b, d))
        assertEquals(listOf("d", "a", "b", "c"), merged.map { it.serverId })
    }

    @Test fun overlappingPagesNeverDuplicateAMessage() {
        val page1 = listOf(message("c", "2026-12-01T10:00:03Z"), message("b", "2026-12-01T10:00:02Z"))
        val page2 = listOf(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"))
        val merged = ChatTimeline.merge(ChatTimeline.merge(emptyList(), page1), page2)
        assertEquals(listOf("a", "b", "c"), merged.map { it.serverId })
    }

    @Test fun storedMessageReplacesThePendingRowWithTheSameClientId() {
        val pending = ChatItem("client-1", ChatContent.Text("hi"), ME, DeliveryStatus.Pending)
        val failed = ChatItem("client-2", ChatContent.Text("later"), ME, DeliveryStatus.Failed)
        val older = message("x", "2026-12-01T09:00:00Z")
        val start = ChatTimeline.merge(emptyList(), listOf(older)) + pending + failed

        val merged = ChatTimeline.merge(start, listOf(message("s1", "2026-12-01T10:00:00Z", ME, "client-1", "hi")))

        assertEquals(listOf("x", "s1", null), merged.map { it.serverId })
        assertEquals(listOf(DeliveryStatus.Sent, DeliveryStatus.Sent, DeliveryStatus.Failed), merged.map { it.status })
        assertEquals("client-2", merged.last().clientMessageId)
    }

    @Test fun localRowsStayAfterStoredOnesEvenWhenOlderHistoryArrives() {
        val pending = ChatItem("client-1", ChatContent.Text("hi"), ME, DeliveryStatus.Pending)
        val merged = ChatTimeline.merge(listOf(pending), listOf(message("old", "2020-01-01T00:00:00Z")))
        assertEquals(listOf("old", null), merged.map { it.serverId })
    }

    @Test fun removeDropsTombstonedMessagesButKeepsLocalRows() {
        val pending = ChatItem("client-1", ChatContent.Text("hi"), ME, DeliveryStatus.Pending)
        val current = ChatTimeline.merge(listOf(pending), listOf(message("a", "2026-12-01T10:00:01Z"), message("b", "2026-12-01T10:00:02Z")))
        val removed = ChatTimeline.remove(current, setOf("a", "unknown"))
        assertEquals(listOf("b", null), removed.map { it.serverId })
    }
}
