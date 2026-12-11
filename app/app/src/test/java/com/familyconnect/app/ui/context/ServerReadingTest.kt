package com.familyconnect.app.ui.context

import app.cash.turbine.test
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerReadingTest {
    private val request = ReadingRequest("family", "share", Instant.EPOCH)
    private val requests = MutableStateFlow<ReadingRequest?>(request)
    private val online = MutableStateFlow(true)

    @Test fun retriesFailedReadAndRefreshesFreshnessWithoutAnotherSend() = runTest {
        val responses = listOf(null, reading("FRESH"), reading("STALE")).iterator()
        observeServerReading(requests, online) { responses.next() }.test {
            assertNull(awaitItem()) // Initial loading
            assertNull(awaitItem()) // First request failed
            advanceTimeBy(30_000)
            assertEquals(reading("FRESH"), awaitItem())
            advanceTimeBy(30_000)
            assertEquals(reading("STALE"), awaitItem())
        }
    }

    @Test fun reconnectRefreshesImmediatelyAndOfflinePausesReads() = runTest {
        var reads = 0
        observeServerReading(requests, online) {
            reading(if (++reads == 1) "FRESH" else "STALE")
        }.test {
            assertNull(awaitItem())
            assertEquals(reading("FRESH"), awaitItem())
            online.value = false
            assertNull(awaitItem())
            advanceTimeBy(60_000)
            assertEquals(1, reads)
            online.value = true
            assertEquals(reading("STALE"), awaitItem())
        }
    }

    private fun reading(freshness: String) = request.shareId to ServerReading(freshness, null, null)
}
