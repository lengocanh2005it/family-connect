package com.familyconnect.app.core.realtime

import app.cash.turbine.test
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealtimeLifecycleTest {
    private val signedIn = MutableStateFlow(false)
    private val foreground = MutableStateFlow(false)
    private val connection = FakeConnection()

    @Test fun connectsOnlyWhileSignedInAndInForeground() = runTest {
        RealtimeLifecycle(connection, signedIn, foreground, backgroundScope).start()
        runCurrent()
        foreground.value = true
        runCurrent()
        assertEquals(listOf("disconnect"), connection.calls)

        signedIn.value = true // login
        runCurrent()
        foreground.value = false // background
        runCurrent()
        foreground.value = true // resume
        runCurrent()
        signedIn.value = false // logout
        runCurrent()

        assertEquals(
            listOf("disconnect", "connect", "refetch:Resume", "disconnect", "connect", "refetch:Resume", "disconnect"),
            connection.calls,
        )
    }

    @Test fun dispatcherRoutesHintsByTypeAndRefetchAllToEveryRepository() = runTest {
        val events = FakeEvents()
        val dispatcher = RealtimeDispatcher(events)
        val at = Instant.parse("2026-12-02T08:30:00Z")
        val message = Hint.MessageCreated("f", "c", "m", at)

        dispatcher.messages.test {
            events.awaitSubscribers()
            events.hints.emit(Hint.NotificationCreated("n", at))
            events.hints.emit(message)
            assertEquals(Refetch.Changed(message), awaitItem())
            events.refetchAll.emit(RefetchReason.Ready)
            assertEquals(Refetch.Everything, awaitItem())
        }
        dispatcher.notifications.test {
            events.awaitSubscribers()
            events.hints.emit(message)
            events.refetchAll.emit(RefetchReason.Resume)
            assertEquals(Refetch.Everything, awaitItem())
        }
    }

    private class FakeConnection : RealtimeConnection {
        val calls = mutableListOf<String>()
        override fun connect() { calls += "connect" }
        override fun disconnect() { calls += "disconnect" }
        override fun requestRefetch(reason: RefetchReason) { calls += "refetch:$reason" }
    }

    private class FakeEvents : RealtimeEvents {
        override val hints = MutableSharedFlow<Hint>()
        override val refetchAll = MutableSharedFlow<RefetchReason>()

        suspend fun awaitSubscribers() {
            hints.subscriptionCount.first { it > 0 }
            refetchAll.subscriptionCount.first { it > 0 }
        }
    }
}
