package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.testing.CONVERSATION
import com.familyconnect.app.testing.FakeChatRepository
import com.familyconnect.app.testing.TestChatOutbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatOutboxTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()

    @Test fun aPhotoDeletedBeforeItWasUploadedFailsWithoutSending() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val outbox = TestChatOutbox(repository, tmp.root, dispatcher)
        outbox.scheduler.drain = {}
        outbox.chat.send(CONVERSATION, "k1", ChatContent.Photo(null), byteArrayOf(1))
        tmp.root.listFiles()!!.forEach { it.delete() }

        outbox.outbox.drain()

        val row = outbox.dao.get("k1")!!
        assertEquals(OutboxState.FAILED, row.state)
        assertEquals(ChatMessageHandler.PHOTO_MISSING, row.lastError)
        assertTrue(repository.uploads.isEmpty())
        assertTrue(repository.sent.isEmpty())
    }

    @Test fun aMessageToAConversationTheUserLostIsNotSentAgain() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { sendResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) } }
        val outbox = TestChatOutbox(repository, tmp.root, dispatcher)
        outbox.chat.send(CONVERSATION, "k1", ChatContent.Text("hi"))
        runCurrent()
        outbox.drainAgain()
        runCurrent()

        assertEquals(1, repository.sent.size)
        val pending = outbox.chat.pending(CONVERSATION).first().single()
        assertTrue(pending.failed)
        assertEquals("NOT_FOUND", pending.error)
    }
}
