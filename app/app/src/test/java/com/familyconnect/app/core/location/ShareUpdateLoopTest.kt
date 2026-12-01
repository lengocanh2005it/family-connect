package com.familyconnect.app.core.location

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.LocationFix
import com.familyconnect.app.testing.FakeShareSessionRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareUpdateLoopTest {
    private val start = Instant.parse("2026-12-01T10:00:00Z")
    private val share = ActiveShare("share-1", "u1", "family-1", start.plusSeconds(3600))
    private val sessions = FakeShareSessionRepository()
    private val modes = MutableStateFlow(ShareSendMode.FIXED_INTERVAL)
    private val log = ShareSendLog()

    /** Wall clock that follows the test's virtual time. */
    private fun TestScope.clock() = object : Clock() {
        override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    /** Every call returns a fix captured now, so none is skipped as old. */
    private fun TestScope.freshFixes() {
        sessions.fixResult = { LocationFix(10.0, 106.0, 12.0, clock().instant()) }
    }

    private fun TestScope.loop(policy: UpdatePolicy = FixedUpdatePolicy) =
        ShareUpdateLoop(sessions, policy, clock(), testScheduler.timeSource, modes, log)

    /** Starts the loop like the app does when it comes to the foreground; cancel the job to "leave the app". */
    private fun TestScope.foreground(loop: ShareUpdateLoop) = backgroundScope.launch { loop.run() }

    private fun TestScope.advance(seconds: Long) {
        advanceTimeBy(Duration.ofSeconds(seconds).toMillis())
        runCurrent()
    }

    @Test fun sendsEveryThirtySecondsAfterTheStartFix() = runTest {
        freshFixes()
        foreground(loop())
        sessions.activeShare.value = share
        advance(29)
        assertEquals(0, sessions.published.size)
        advance(1)
        assertEquals(1, sessions.published.size)
        advance(30)
        assertEquals(2, sessions.published.size)
    }

    @Test fun followsTheIntervalThePolicyReturns() = runTest {
        freshFixes()
        foreground(loop { UpdateDecision(Duration.ofSeconds(15), "test") })
        sessions.activeShare.value = share
        advance(60)
        assertEquals(4, sessions.published.size)
    }

    @Test fun skipsATickWithNoNewFix() = runTest {
        val same = LocationFix(10.0, 106.0, 12.0, start)
        sessions.fixResult = { same }
        foreground(loop())
        sessions.activeShare.value = share
        advance(90)
        assertEquals(listOf(same), sessions.published)

        sessions.fixResult = { throw IllegalStateException("No location fix was returned.") }
        advance(60)
        assertEquals(1, sessions.published.size)
    }

    @Test fun stopsWhenTheUserStops() = runTest {
        freshFixes()
        foreground(loop())
        sessions.activeShare.value = share
        advance(30)
        sessions.stop()
        advance(120)
        assertEquals(1, sessions.published.size)
    }

    @Test fun stopsWhenTheServerSaysGone() = runTest {
        freshFixes()
        sessions.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, "SHARE_NOT_ACTIVE")) }
        foreground(loop())
        sessions.activeShare.value = share
        advance(120)
        assertEquals(1, sessions.published.size)
        assertNull(sessions.activeShare.value)
    }

    @Test fun stopsAtExpiryWithoutSending() = runTest {
        freshFixes()
        foreground(loop())
        sessions.activeShare.value = share.copy(expiresAt = start.plusSeconds(45))
        advance(30)
        advance(30)
        assertEquals(1, sessions.published.size)
        assertEquals(listOf("share-1"), sessions.expired)
        advance(120)
        assertEquals(1, sessions.published.size)
    }

    @Test fun backsOffOnNetworkErrorsWithoutQueueingAndResetsOnSuccess() = runTest {
        freshFixes()
        sessions.publishResult = { ApiResult.Failure(ApiError.Network) }
        foreground(loop())
        sessions.activeShare.value = share
        // Sends at 30 s, then waits 60 s, then 90 s (the cap), then 90 s.
        advance(30)
        advance(59)
        assertEquals(1, sessions.published.size)
        advance(1)
        assertEquals(2, sessions.published.size)
        advance(90)
        assertEquals(3, sessions.published.size)
        sessions.publishResult = { ApiResult.Success(Unit) }
        advance(90)
        assertEquals(4, sessions.published.size)
        // Each send carried a new fix: failed samples are dropped, not resent.
        assertEquals(4, sessions.published.map { it.capturedAt }.toSet().size)
        advance(30)
        assertEquals(5, sessions.published.size)
    }

    @Test fun pausesInTheBackgroundAndSendsAtOnceWhenBackAfterAnInterval() = runTest {
        freshFixes()
        val loop = loop()
        val first = foreground(loop)
        sessions.activeShare.value = share
        advance(30)
        assertEquals(1, sessions.published.size)

        first.cancel()
        advance(120)
        assertEquals(1, sessions.published.size)

        foreground(loop)
        runCurrent()
        assertEquals(2, sessions.published.size)
    }

    @Test fun backSoonerThanAnIntervalWaitsOnlyTheRest() = runTest {
        freshFixes()
        val loop = loop()
        val first = foreground(loop)
        sessions.activeShare.value = share
        advance(30)
        first.cancel()
        advance(10)

        foreground(loop)
        advance(19)
        assertEquals(1, sessions.published.size)
        advance(1)
        assertEquals(2, sessions.published.size)
    }

    private fun TestScope.adaptiveLoop() =
        ShareUpdateLoop(sessions, FixedUpdatePolicy, clock(), testScheduler.timeSource, flowOf(ShareSendMode.ADAPTIVE), log)

    /** Fixes captured now, [northM] metres north of a synthetic point. */
    private fun TestScope.fixesAt(northM: () -> Double) {
        sessions.fixResult = { LocationFix(0.5 + northM() / LocalFrame.METRES_PER_DEG, 0.5, 8.0, clock().instant()) }
    }

    @Test fun adaptiveSendsTheFirstFixThenOnlyTheHeartbeatWhileStill() = runTest {
        fixesAt { 0.0 }
        foreground(adaptiveLoop())
        sessions.activeShare.value = share
        advance(15)
        assertEquals(1, sessions.published.size) // first observation
        advance(89)
        assertEquals(1, sessions.published.size)
        advance(1)
        assertEquals(2, sessions.published.size) // 90 s after the shared fix
    }

    @Test fun adaptiveSendsWhenTheProfileMovesFar() = runTest {
        var north = 0.0
        fixesAt { north }
        foreground(adaptiveLoop())
        sessions.activeShare.value = share
        advance(15)
        north = 120.0
        advance(30) // movement still unknown after one fix: the default 30 s cadence
        assertEquals(2, sessions.published.size)
    }

    @Test fun adaptiveRetriesAFailedSendWithANewerFixAndStopsWithTheShare() = runTest {
        freshFixes()
        sessions.publishResult = { ApiResult.Failure(ApiError.Network) }
        foreground(adaptiveLoop())
        sessions.activeShare.value = share
        advance(15)
        advance(30)
        assertEquals(2, sessions.published.size) // nothing acknowledged yet: still the first fix
        assertEquals(2, sessions.published.map { it.capturedAt }.toSet().size)
        sessions.stop()
        advance(300)
        assertEquals(2, sessions.published.size)
    }

    @Test fun adaptiveObservesLessOftenWhileStillButStillSendsTheHeartbeat() = runTest {
        var requests = 0
        sessions.fixResult = { requests++; LocationFix(0.5, 0.5, 8.0, clock().instant()) }
        foreground(adaptiveLoop())
        sessions.activeShare.value = share
        advance(600)
        assertTrue("requests $requests", requests < 20) // the fixed 30 s loop asks 20 times
        val gaps = sessions.published.zipWithNext { a, b -> Duration.between(a.capturedAt, b.capturedAt).seconds }
        assertTrue("gaps $gaps", gaps.isNotEmpty() && gaps.all { it <= 90 })
    }

    @Test fun adaptiveDropsAFixThatArrivesAfterStop() = runTest {
        sessions.fixResult = { kotlinx.coroutines.delay(10_000); LocationFix(0.5, 0.5, 8.0, clock().instant()) }
        foreground(adaptiveLoop())
        sessions.activeShare.value = share
        advance(20) // the request started at 15 s and is still waiting for its callback
        sessions.stop()
        advance(60)
        assertEquals(0, sessions.published.size)
    }

    @Test fun logCountsSendsAndForegroundTimeAgainstTheBaseline() = runTest {
        freshFixes()
        val first = foreground(loop())
        sessions.activeShare.value = share
        advance(90)
        first.cancel()
        runCurrent()
        advance(600) // in the background: not counted
        foreground(loop())
        advance(30)
        val entry = log.current.value!!
        assertEquals(ShareSendMode.FIXED_INTERVAL, entry.mode)
        assertEquals(4, entry.acknowledged)
        assertEquals(Duration.ofSeconds(120), entry.foreground)
        assertEquals(4L, entry.baselineSends)
        assertEquals(Duration.ofSeconds(30), entry.interval)
    }

    @Test fun switchingToAdaptiveTakesEffectDuringTheShare() = runTest {
        sessions.fixResult = { LocationFix(0.5, 0.5, 8.0, clock().instant()) }
        foreground(loop())
        sessions.activeShare.value = share
        advance(30)
        assertEquals(1, sessions.published.size)
        modes.value = ShareSendMode.ADAPTIVE
        runCurrent()
        advance(15)
        assertEquals(2, sessions.published.size) // the adaptive controller's first observation
        assertEquals(ShareSendMode.ADAPTIVE, log.current.value?.mode)
        advance(60)
        assertEquals(2, sessions.published.size) // still: no send before the 90 s heartbeat
    }
}
