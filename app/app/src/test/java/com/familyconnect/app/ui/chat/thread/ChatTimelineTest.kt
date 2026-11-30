package com.familyconnect.app.ui.chat.thread

import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.message
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTimelineTest {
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
        val pending = ChatItem("client-1", "hi", ME, DeliveryStatus.Pending)
        val failed = ChatItem("client-2", "later", ME, DeliveryStatus.Failed)
        val older = message("x", "2026-12-01T09:00:00Z")
        val start = ChatTimeline.merge(emptyList(), listOf(older)) + pending + failed

        val merged = ChatTimeline.merge(start, listOf(message("s1", "2026-12-01T10:00:00Z", ME, "client-1", "hi")))

        assertEquals(listOf("x", "s1", null), merged.map { it.serverId })
        assertEquals(listOf(DeliveryStatus.Sent, DeliveryStatus.Sent, DeliveryStatus.Failed), merged.map { it.status })
        assertEquals("client-2", merged.last().clientMessageId)
    }

    @Test fun localRowsStayAfterStoredOnesEvenWhenOlderHistoryArrives() {
        val pending = ChatItem("client-1", "hi", ME, DeliveryStatus.Pending)
        val merged = ChatTimeline.merge(listOf(pending), listOf(message("old", "2020-01-01T00:00:00Z")))
        assertEquals(listOf("old", null), merged.map { it.serverId })
    }

    @Test fun removeDropsTombstonedMessagesButKeepsLocalRows() {
        val pending = ChatItem("client-1", "hi", ME, DeliveryStatus.Pending)
        val current = ChatTimeline.merge(listOf(pending), listOf(message("a", "2026-12-01T10:00:01Z"), message("b", "2026-12-01T10:00:02Z")))
        val removed = ChatTimeline.remove(current, setOf("a", "unknown"))
        assertEquals(listOf("b", null), removed.map { it.serverId })
    }
}
