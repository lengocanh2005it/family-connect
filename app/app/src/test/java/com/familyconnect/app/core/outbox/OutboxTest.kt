package com.familyconnect.app.core.outbox

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.testing.ImmediateScheduler
import com.familyconnect.app.testing.InMemoryOutboxDao
import com.familyconnect.app.testing.MutableClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {
    /** Answers each key with the next result of its script (Sent once the script runs out). */
    private class ScriptedHandler(private val script: MutableMap<String, ArrayDeque<OutboxResult>> = mutableMapOf()) : OutboxHandler {
        override val kind = "test"
        val attempts = mutableListOf<String>()
        val cleaned = mutableListOf<String>()

        fun answer(key: String, vararg results: OutboxResult) { script[key] = ArrayDeque(results.toList()) }

        override suspend fun send(entry: OutboxEntity, savePayload: suspend (String) -> Unit): OutboxResult {
            attempts += entry.key
            return script[entry.key]?.removeFirstOrNull() ?: OutboxResult.Sent
        }

        override suspend fun cleanUp(entry: OutboxEntity) { cleaned += entry.key }
    }

    private val dao = InMemoryOutboxDao()
    private val handler = ScriptedHandler()
    private val scheduler = ImmediateScheduler()
    private val clock = MutableClock()
    private val outbox = Outbox(dao, setOf(handler), scheduler, clock)

    private suspend fun enqueue(key: String) {
        outbox.enqueue("test", key, "scope", "{}")
        clock.now = clock.now.plusMillis(1)
    }

    @Test fun sendsQueuedRowsOldestFirstAndDeletesThem() = runTest {
        enqueue("b")
        enqueue("a")
        assertFalse(outbox.drain())
        assertEquals(listOf("b", "a"), handler.attempts)
        assertEquals(listOf("b", "a"), handler.cleaned)
        assertTrue(dao.rows.value.isEmpty())
        assertEquals(2, scheduler.scheduled)
    }

    @Test fun theSameKeyTwiceIsOneCommand() = runTest {
        enqueue("a")
        enqueue("a")
        outbox.drain()
        assertEquals(listOf("a"), handler.attempts)
    }

    @Test fun aTemporaryFailureStopsTheDrainAndKeepsTheRowQueued() = runTest {
        enqueue("a")
        enqueue("b")
        handler.answer("a", OutboxResult.Retry("NETWORK"))

        assertTrue(outbox.drain())
        assertEquals(listOf("a"), handler.attempts)
        val row = dao.get("a")!!
        assertEquals(OutboxState.QUEUED, row.state)
        assertEquals(1, row.attemptCount)
        assertEquals("NETWORK", row.lastError)

        assertFalse(outbox.drain())
        assertEquals(listOf("a", "a", "b"), handler.attempts)
    }

    @Test fun aRefusedRowIsFailedAndTheRestStillGoOut() = runTest {
        enqueue("a")
        enqueue("b")
        handler.answer("a", OutboxResult.Failed("HTTP_403"))

        assertFalse(outbox.drain())
        assertEquals(OutboxState.FAILED, dao.get("a")!!.state)
        assertEquals("HTTP_403", dao.get("a")!!.lastError)
        assertNull(dao.get("b"))

        // A failed row waits for the user: the next drain does not touch it.
        outbox.drain()
        assertEquals(listOf("a", "b"), handler.attempts)
    }

    @Test fun retryQueuesAFailedRowAgainAndDiscardDropsIt() = runTest {
        enqueue("a")
        enqueue("b")
        handler.answer("a", OutboxResult.Failed("HTTP_403"))
        handler.answer("b", OutboxResult.Failed("HTTP_403"))
        outbox.drain()

        outbox.retry("a")
        assertEquals(OutboxState.QUEUED, dao.get("a")!!.state)
        outbox.drain()
        assertNull(dao.get("a"))

        outbox.discard("b")
        assertNull(dao.get("b"))
        assertEquals(listOf("a", "b"), handler.cleaned)
    }

    @Test fun retryAndDiscardIgnoreRowsThatHaveNotFailed() = runTest {
        enqueue("a")
        outbox.discard("a")
        outbox.retry("a")
        assertEquals(OutboxState.QUEUED, dao.get("a")!!.state)
    }

    @Test fun aRowLeftSendingByAKilledProcessIsSentAgain() = runTest {
        dao.insert(OutboxEntity("a", "test", "scope", "{}", OutboxState.SENDING, 1, null, 0))
        outbox.drain()
        assertEquals(listOf("a"), handler.attempts)
        assertNull(dao.get("a"))
    }

    @Test fun givesUpAfterMaxAttempts() = runTest {
        enqueue("a")
        handler.answer("a", *Array(Outbox.MAX_ATTEMPTS) { OutboxResult.Retry("HTTP_503") })
        repeat(Outbox.MAX_ATTEMPTS - 1) { assertTrue(outbox.drain()) }

        assertFalse(outbox.drain())
        val row = dao.get("a")!!
        assertEquals(OutboxState.FAILED, row.state)
        assertEquals(Outbox.MAX_ATTEMPTS, row.attemptCount)
    }

    @Test fun anUnknownKindFails() = runTest {
        outbox.enqueue("gone", "a", "scope", "{}")
        outbox.drain()
        assertEquals(Outbox.UNKNOWN_KIND, dao.get("a")!!.lastError)
    }

    @Test fun onlyTemporaryErrorsAreRetried() {
        val retried = listOf(
            ApiError.Network,
            ApiError.Unauthorized,
            ApiError.Unexpected(408, null),
            ApiError.Unexpected(429, "RATE_LIMITED"),
            ApiError.RateLimited(30),
            ApiError.Unexpected(500, null),
            ApiError.Unexpected(503, null),
        )
        val final = listOf(
            ApiError.Validation("bad"),
            ApiError.Unexpected(403, "FORBIDDEN"),
            ApiError.Unexpected(404, "NOT_FOUND"),
            ApiError.Unexpected(409, "CONFLICT"),
            ApiError.Unexpected(null, null),
            ApiError.AppUpdateRequired,
            ApiError.Storage,
        )
        retried.forEach { assertTrue("$it", Outbox.result(it) is OutboxResult.Retry) }
        final.forEach { assertTrue("$it", Outbox.result(it) is OutboxResult.Failed) }
        assertEquals(OutboxResult.Failed("NOT_FOUND"), Outbox.result(ApiError.Unexpected(404, "NOT_FOUND")))
    }
}
