package com.familyconnect.app.core.realtime

import org.junit.Assert.assertEquals
import org.junit.Test

/** Contract: start at 1 s, double up to 60 s, add jitter, reset after 60 s connected. */
class ReconnectBackoffTest {
    @Test
    fun startsAtOneSecondAndDoublesUpToOneMinute() {
        val backoff = ReconnectBackoff(jitter = { 0.0 })
        val delays = List(9) { backoff.next() }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), delays)
    }

    @Test
    fun jitterAddsUpToAQuarterOfTheStep() {
        val backoff = ReconnectBackoff(jitter = { 1.0 })
        assertEquals(listOf(1_250L, 2_500L), List(2) { backoff.next() })
    }

    @Test
    fun resetStartsOverAtOneSecond() {
        val backoff = ReconnectBackoff(jitter = { 0.0 })
        repeat(5) { backoff.next() }
        backoff.reset()
        assertEquals(1_000L, backoff.next())
    }
}
