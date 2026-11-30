package com.familyconnect.app.core.realtime

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectBackoffTest {
    @Test fun startsAtOneSecondAndDoublesUpToSixtySeconds() {
        val backoff = ReconnectBackoff()
        val steps = (0..8).map(backoff::stepMillis)
        assertEquals(listOf(1_000L, 2_000, 4_000, 8_000, 16_000, 32_000, 60_000, 60_000, 60_000), steps)
        assertEquals(60_000L, backoff.stepMillis(Int.MAX_VALUE))
    }

    @Test fun jitterAddsUpToAQuarterOfTheStep() {
        val backoff = ReconnectBackoff(random = Random(42))
        repeat(200) { failures ->
            val step = backoff.stepMillis(failures % 10)
            val delay = backoff.delayMillis(failures % 10)
            assertTrue("$delay for step $step", delay in step..step + step / 4)
        }
    }

    @Test fun jitterSpreadsDelays() {
        val backoff = ReconnectBackoff(random = Random(7))
        val delays = List(20) { backoff.delayMillis(3) }.toSet()
        assertTrue(delays.size > 1)
    }
}
