package com.familyconnect.app.ui.chat

import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTimelineTest {
    private fun sent(id: String, at: String, clientId: String = "c-$id", sender: String = "user-other") =
        ChatMessage(id, clientId, "body $id", isMine = false, createdAt = Instant.parse(at), status = MessageStatus.SENT, senderId = sender)

    private fun pending(clientId: String, status: MessageStatus = MessageStatus.PENDING) =
        ChatMessage(null, clientId, "draft", isMine = true, createdAt = null, status = status, senderId = "user-me")

    @Test
    fun theSenderIsShownOnTheFirstMessageOfEachRunFromSomeoneElse() {
        val messages = listOf(
            sent("1", "2026-12-01T10:00:00Z", sender = "an"),
            sent("2", "2026-12-01T10:01:00Z", sender = "an"),
            sent("3", "2026-12-01T10:02:00Z", sender = "binh"),
            pending("mine"),
            sent("4", "2026-12-01T10:03:00Z", sender = "binh"),
        )

        assertEquals(listOf(true, false, true, false, true), messages.indices.map { startsSenderRun(messages, it) })
    }

    @Test
    fun ordersByServerTimeThenIdWhateverTheArrivalOrder() {
        val a = sent("a", "2026-12-01T10:00:00Z")
        val b = sent("b", "2026-12-01T10:00:00Z")
        val c = sent("c", "2026-12-01T10:05:00Z")

        val merged = mergeMessages(listOf(c), listOf(b, a))

        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }

    @Test
    fun theSameServerMessageArrivingTwiceIsShownOnce() {
        val a = sent("a", "2026-12-01T10:00:00Z")

        val merged = mergeMessages(listOf(a), listOf(a, a))

        assertEquals(listOf(a), merged)
    }

    @Test
    fun aServerCopyReplacesThePendingMessageWithTheSameClientId() {
        val local = pending("mine")
        val stored = sent("s", "2026-12-01T10:00:00Z", clientId = "mine")

        val merged = mergeMessages(listOf(local), listOf(stored))

        assertEquals(listOf(stored), merged)
    }

    @Test
    fun unsentMessagesStayAfterEveryStoredMessage() {
        val failed = pending("f", MessageStatus.FAILED)
        val waiting = pending("w")
        val later = sent("x", "2026-12-01T12:00:00Z")

        val merged = mergeMessages(listOf(failed, waiting), listOf(later))

        assertEquals(listOf("c-x", "f", "w"), merged.map { it.clientMessageId })
    }
}
