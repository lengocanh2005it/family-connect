package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.ui.home.share.ShareRequest
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The production tracker, planner, estimator, send policy and controller together, on virtual time (issue #101). */
@OptIn(ExperimentalCoroutinesApi::class)
class AdaptiveAcquisitionTest {
    private val repository = FakeLocationShareRepository()
    private val fallbackFixes = FakeLocationFixSource()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
    private val request = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)
    private var battery: Int? = 80
    private var precise = true
    private var speedMps = 0f
    private var hasFixes = true
    private var accuracyM = 5f
    private var active = 0
    private var ids = 0

    /** When each request started and its interval, both in seconds. */
    private val requests = mutableListOf<Pair<Long, Long>>()

    private val delivered = mutableListOf<Long>()
    private val handedOver = mutableListOf<Long>()

    private inner class Phone(private val now: () -> Long) : MovementObservationSource {
        override fun observations(intervalMs: Long): Flow<MovementObservation> = flow {
            requests += now() / 1000 to intervalMs / 1000
            active++
            try {
                delay(3_000)
                while (true) {
                    val t = now()
                    val northM = speedMps * t / 1000.0
                    if (hasFixes) delivered += t
                    if (hasFixes) emit(MovementObservation(t, 10.0 + Math.toDegrees(northM / 6_371_008.8), 106.0, accuracyM, speedMps))
                    delay(intervalMs)
                }
            } finally {
                active--
            }
        }
    }

    private inner class App(private val test: TestScope) {
        private val clock = object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId?): Clock = this
            override fun instant(): Instant = FAKE_SHARE_STARTED.plusMillis(test.currentTime)
        }
        // Ends with the test, so a request that is never cancelled cannot run on for ever.
        private val scope = test.backgroundScope
        val sharing = LocationSharingController(
            repository, fallbackFixes, clock, session, scope, FakeActiveShareStore(), { "me" },
            newId = { "sample-${++ids}" },
            batteryLevel = { battery },
        )
        val tracker = MovementTracker(Phone { test.currentTime }, sharing, session, scope, { battery }, { test.currentTime })

        suspend fun share(commandId: String = "cmd-1") {
            assertEquals(StartShareResult.Started, sharing.startSharing(request, commandId, hasPermission = true, precise = true))
            test.runCurrent()
        }

        /** What the screen does while the app is open, without the fallback loop. */
        fun open(): Job = test.backgroundScope.launch {
            tracker.run({ precise }) { observation, reading, ageMs ->
                handedOver += observation.elapsedMs
                scope.launch { sharing.publishObservation(observation, reading, ageMs) }
            }
        }.also { test.runCurrent() }

        fun at(second: Long) {
            test.advanceTimeBy(second * 1000 - test.currentTime)
            test.runCurrent()
        }
    }

    private suspend fun TestScope.openedApp() = App(this).apply {
        share()
        open()
    }

    @Test fun aStillShareAsksLessOftenThenPausesAndProbes() = runTest {
        val app = openedApp()
        app.at(147)
        assertEquals(listOf(0L to 5L, 28L to 15L), requests)
        assertEquals(1, active)
        app.at(149)
        assertEquals("paused after two minutes of standing still", 0, active)
        val sends = repository.publishes.size
        app.at(180)
        assertEquals(2, requests.size)
        // The last send was confirmed at 91 s, the first observation 90 s after the start.
        app.at(182)
        assertEquals(181L to 5L, requests.last())
        app.at(186)
        assertEquals("the probe was sent", sends + 1, repository.publishes.size)
        assertEquals("and the pause goes on", 0, active)
        assertEquals(3, requests.size)
        assertTrue(app.tracker.status.value is MovementStatus.Reading)
        assertEquals("no observation is lost when the interval changes", delivered, handedOver)
    }

    @Test fun requestedChangesAndObservationsAreCountedUntilTheShareEnds() = runTest {
        val app = App(this)
        assertEquals(null, app.tracker.acquisition.value)
        app.share()
        val run = app.open()
        app.at(160)
        val paused = checkNotNull(app.tracker.acquisition.value)
        assertEquals(AcquisitionMode.PAUSED, paused.plan.mode)
        assertEquals("5 s to 15 s to a pause", 2, paused.cadenceChanges)
        assertEquals(delivered.size, paused.received)
        assertEquals(delivered.size, paused.usable)
        assertEquals("due at 181 s", 21L, app.tracker.nextProbeSeconds())
        run.cancel()
        runCurrent()
        assertEquals("nothing is followed with the app closed", null, app.tracker.acquisition.value)
        assertEquals(null, app.tracker.nextProbeSeconds())
        app.open()
        assertEquals("the counts go on", paused.received, app.tracker.acquisition.value?.received)
        assertEquals(2, app.tracker.acquisition.value?.cadenceChanges)

        app.sharing.stopSharing()
        runCurrent()
        assertEquals(null, app.tracker.acquisition.value)
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        app.share("cmd-2")
        app.at(162)
        assertEquals("a new share starts at zero", 0, app.tracker.acquisition.value?.received)
        assertEquals(0, app.tracker.acquisition.value?.cadenceChanges)
    }

    @Test fun anObservationTheEstimatorRejectsIsReceivedButNotUsable() = runTest {
        accuracyM = 500f
        val app = openedApp()
        app.at(20)
        assertEquals(delivered.size, app.tracker.acquisition.value?.received)
        assertEquals(0, app.tracker.acquisition.value?.usable)
    }

    @Test fun aMovingShareAsksEveryFifteenSeconds() = runTest {
        speedMps = 2f
        val app = openedApp()
        app.at(300)
        assertEquals(listOf(5L, 15L), requests.map { it.second })
        assertEquals(1, active)
    }

    @Test fun nothingAsksForLocationAfterTheShareEnds() = runTest {
        val app = openedApp()
        val ways = listOf<Pair<Long, suspend () -> Unit>>(
            10L to { app.sharing.stopSharing() },
            60L to { app.sharing.stopSharing() },
            160L to { app.sharing.stopSharing() },
            160L to { session.value = SessionState.SignedOut },
        )
        var start = 0L
        for ((index, way) in ways.withIndex()) {
            if (index > 0) {
                repository.createResult = {
                    ApiResult.Success(ActiveShare("share-$index", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
                }
                requests.clear()
                app.share("cmd-next-$index")
                app.at(start + 1)
                assertEquals("a new share starts with a check", 5L, requests.single().second)
            }
            app.at(start + way.first)
            way.second()
            runCurrent()
            assertEquals("way $index", 0, active)
            val before = requests.size
            app.at(start + way.first + 200)
            assertEquals("way $index", before, requests.size)
            start += way.first + 200
        }
    }

    @Test fun nothingAsksForLocationAfterTheShareExpiresDuringAPause() = runTest {
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_STARTED.plusSeconds(160)))
        }
        val app = openedApp()
        app.at(155)
        assertEquals(0, active)
        app.at(400)
        assertEquals(2, requests.size)
        assertEquals(MovementStatus.NotSharing, app.tracker.status.value)
    }

    @Test fun leavingTheAppCancelsTheRequestAndTheProbeAndReopeningStartsWithACheck() = runTest {
        val app = App(this)
        app.share()
        var run = app.open()
        app.at(20)
        run.cancel()
        runCurrent()
        assertEquals("while asking", 0, active)
        run = app.open()
        app.at(200)
        assertEquals("paused", 0, active)
        run.cancel()
        runCurrent()
        val before = requests.size
        app.at(500)
        assertEquals("no probe while the app is closed", before, requests.size)
        app.open()
        assertEquals(500L to 5L, requests.last())
        assertEquals(1, active)
    }

    @Test fun losingPreciseLocationDuringAPauseCancelsTheProbe() = runTest {
        val app = openedApp()
        app.at(160)
        precise = false
        app.at(300)
        assertEquals(2, requests.size)
        assertEquals(MovementStatus.PreciseLocationNeeded, app.tracker.status.value)
        precise = true
        app.at(302)
        assertEquals(5L, requests.last().second)
    }

    @Test fun lowBatteryPausesAtOnceAndRecoveryAsksAgain() = runTest {
        val app = openedApp()
        app.at(10)
        battery = 14
        app.at(12)
        assertEquals(0, active)
        battery = 15
        app.at(14)
        assertEquals(1, active)
    }

    @Test fun aFailedSendIsNotFollowedByAPause() = runTest {
        val app = openedApp()
        app.at(80)
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        app.at(170)
        assertEquals("a send is pending", 1, active)
        assertEquals(30L, requests.last().second)
    }

    @Test fun aSendThatFailsDuringAPauseEndsIt() = runTest {
        val app = openedApp()
        app.at(155)
        assertEquals(0, active)
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        app.sharing.publishUpdate(hasPermission = true, precise = true)
        app.at(157)
        assertEquals("asks again before the probe is due at 181 s", 1, active)
    }

    @Test fun theFallbackIsQuietDuringAPauseAndTakesOverWhenTheProbeFindsNothing() = runTest {
        val app = openedApp()
        app.at(160)
        hasFixes = false
        val sends = repository.publishes.size
        val taken = mutableListOf<Long>()
        // Confirmed at 91 s, so the probe is due at 181 s and 15 s late after 196 s.
        for (second in 161L..200L) {
            app.at(second)
            if (app.sharing.publishUpdateIfDue(hasPermission = true, precise = true) != null) taken += second
        }
        assertEquals(listOf(197L), taken)
        assertEquals(sends + 1, repository.publishes.size)
    }

    @Test fun theFallbackWaitsFortyFiveSecondsAtTheDefaultCadence() = runTest {
        val app = openedApp()
        app.at(80)
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        app.at(170)
        assertEquals(30L, requests.last().second)
        app.at(201)
        hasFixes = false
        val last = delivered.last() / 1000
        app.at(last + 45)
        assertEquals(null, app.sharing.publishUpdateIfDue(hasPermission = true, precise = true))
        app.at(last + 46)
        assertTrue(app.sharing.publishUpdateIfDue(hasPermission = true, precise = true) != null)
    }

    @Test fun aSendWhileTheAppIsClosedKeepsItsTime() = runTest {
        battery = 14
        val app = App(this)
        app.share()
        app.at(100)
        assertEquals(PublishResult.Sent, app.sharing.publishUpdateIfDue(hasPermission = true, precise = true))
        app.at(150)
        app.open()
        app.at(189)
        assertEquals("paused", 0, active)
        app.at(191)
        assertEquals("the probe is due 90 s after that send", 190L to 5L, requests.last())
    }

    @Test fun anObservationThatClosesTheAppDoesNotAskAgain() = runTest {
        val app = App(this)
        app.share()
        lateinit var run: Job
        run = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            app.tracker.run({ precise }) { _, _, _ -> run.cancel() }
        }
        app.at(60)
        assertEquals(0, active)
        assertEquals(1, requests.size)
    }

    @Test fun theFallbackIsBackToThirtySecondsWhenTheAppIsClosedDuringAPause() = runTest {
        val app = App(this)
        app.share()
        val run = app.open()
        app.at(175)
        assertEquals(null, app.sharing.publishUpdateIfDue(hasPermission = true, precise = true))
        run.cancel()
        runCurrent()
        assertEquals(PublishResult.Sent, app.sharing.publishUpdateIfDue(hasPermission = true, precise = true))
    }

    @Test fun theFirstSendOfANewShareCountsAsConfirmed() = runTest {
        battery = 14
        val app = App(this)
        app.share()
        app.open()
        app.at(10)
        assertEquals(0, active)
        app.at(89)
        assertEquals(1, requests.size)
        app.at(91)
        assertEquals(2, requests.size)
    }
}
