package com.familyconnect.app.core.realtime

import kotlin.random.Random

/**
 * Reconnect delays from the realtime contract: start at 1 s, double up to 60 s, add jitter.
 * Jitter adds up to a quarter of the step so many phones do not reconnect in lockstep
 * after a server restart.
 */
class ReconnectBackoff(
    private val baseMillis: Long = 1_000,
    private val maxMillis: Long = 60_000,
    private val random: Random = Random.Default,
) {
    /** Delay before retry number [failures] (0 for the first retry). */
    fun delayMillis(failures: Int): Long {
        val step = stepMillis(failures)
        return step + random.nextLong(step / 4 + 1)
    }

    /** The delay without jitter. */
    fun stepMillis(failures: Int): Long {
        val doublings = failures.coerceIn(0, 30)
        return (baseMillis shl doublings).coerceAtMost(maxMillis)
    }
}
