package com.familyconnect.app.core.realtime

import kotlin.random.Random

/**
 * Reconnect delays from the realtime contract: 1 s, doubling up to 60 s, plus up to 25 % jitter
 * so phones that lost the server together do not all come back in the same second.
 * [jitter] returns a value in [0, 1).
 */
internal class ReconnectBackoff(private val jitter: () -> Double = Random::nextDouble) {
    private var step = 0

    fun next(): Long {
        val base = minOf(FIRST_MS shl minOf(step, MAX_SHIFT), MAX_MS)
        step += 1
        return base + (base * MAX_JITTER * jitter()).toLong()
    }

    fun reset() {
        step = 0
    }

    private companion object {
        const val FIRST_MS = 1_000L
        const val MAX_MS = 60_000L
        const val MAX_SHIFT = 6
        const val MAX_JITTER = 0.25
    }
}
