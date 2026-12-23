package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.ui.home.share.ShareRequest
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MovementTrackerTest {
    private val repository = FakeLocationShareRepository()
    private val store = FakeActiveShareStore()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
    private val source = FakeMovementSource()
    private val request = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)
    private var ids = 0
    private var precise = true
    private var battery: Int? = null

    private fun TestScope.clock() = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = FAKE_SHARE_STARTED.plusMillis(currentTime)
    }

    private fun TestScope.controller() = LocationSharingController(
        repository, FakeLocationFixSource(), clock(), session,
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)), store, { "me" },
        newId = { "sample-${++ids}" },
    )

    private fun TestScope.tracker(sharing: LocationSharingController, observations: MovementObservationSource = source) = MovementTracker(
        observations, sharing, session,
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        batteryLevel = { battery },
        nowMs = { currentTime },
    )

    private suspend fun LocationSharingController.start(commandId: String = "cmd-1") =
        startSharing(request, commandId, hasPermission = true, precise = true)

    private suspend fun TestScope.started(observations: MovementObservationSource = source): Pair<LocationSharingController, MovementTracker> {
        val sharing = controller()
        val tracker = tracker(sharing, observations)
        sharing.start()
        runCurrent()
        return sharing to tracker
    }

    private fun obs(tMs: Long, northM: Double) = MovementObservation(
        tMs, 10.0 + Math.toDegrees(northM / 6_371_008.8), 106.0, 5f, 1.4f,
    )

    private suspend fun TestScope.walkToMoving(tracker: MovementTracker) {
        for (i in 0..3) {
            if (i > 0) advanceTimeBy(5_000)
            runCurrent()
            source.emit(obs(currentTime, 1.4 * (currentTime / 1000.0)))
            runCurrent()
        }
        assertEquals(
            MovementStatus.Reading(MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, currentTime),
            tracker.status.value,
        )
    }

    @Test fun observationsReachMovingThenUnknownAfterThirtyFiveSeconds() = runTest {
        val (_, tracker) = started()
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        assertEquals(1, source.active)
        walkToMoving(tracker)
        advanceTimeBy(35_000)
        runCurrent()
        assertEquals(MovementState.MOVING, (tracker.status.value as MovementStatus.Reading).state)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(MovementStatus.Reading(MovementState.UNKNOWN, MovementReason.GAP, null), tracker.status.value)
        assertNull(tracker.observationAgeSeconds())
    }

    @Test fun aRestoredSendKeepsItsAge() = runTest {
        val sharing = controller()
        sharing.start()
        advanceTimeBy(40_000)
        battery = 14
        // This tracker first sees the share 40 s after its send, so the probe is due 50 s later.
        val tracker = tracker(sharing)
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        source.emit(obs(currentTime, 0.0))
        runCurrent()
        assertEquals(0, source.active)
        advanceTimeBy(49_000)
        runCurrent()
        assertEquals(1, source.subscriptions)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, source.subscriptions)
    }

    @Test fun stopResetsAndCancelsCollection() = runTest {
        val (sharing, tracker) = started()
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        walkToMoving(tracker)
        sharing.stopSharing()
        runCurrent()
        assertEquals(MovementStatus.NotSharing, tracker.status.value)
        assertEquals(0, source.active)
    }

    @Test fun lateObservationFromACancelledCollectorIsIgnored() = runTest {
        val inFlight = InFlightSource()
        val (sharing, tracker) = started(inFlight)
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        val firstCollector = checkNotNull(inFlight.collector)
        sharing.stopSharing()
        runCurrent()
        assertEquals(MovementStatus.NotSharing, tracker.status.value)
        firstCollector.emit(obs(currentTime + 5_000, 30.0))
        assertEquals(MovementStatus.NotSharing, tracker.status.value)

        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        assertEquals(StartShareResult.Started, sharing.start("cmd-2"))
        runCurrent()
        firstCollector.emit(obs(currentTime + 10_000, 60.0))
        assertEquals(
            MovementStatus.Reading(MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, null),
            tracker.status.value,
        )
    }

    @Test fun stopWhileRunIsCancelledResetsAndNewShareStartsFresh() = runTest {
        val (sharing, tracker) = started()
        val job = launch { tracker.run({ precise }) }
        runCurrent()
        walkToMoving(tracker)
        job.cancel()
        runCurrent()
        assertEquals(0, source.active)
        assertTrue(tracker.status.value is MovementStatus.Reading)
        sharing.stopSharing()
        runCurrent()
        assertEquals(MovementStatus.NotSharing, tracker.status.value)
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        assertEquals(StartShareResult.Started, sharing.start("cmd-2"))
        runCurrent()
        assertEquals(
            MovementStatus.Reading(MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, null),
            tracker.status.value,
        )
    }

    @Test fun expiryAndSignOutResetWhileRunIsNotActive() = runTest {
        val sharing = controller()
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_STARTED.plusSeconds(20)))
        }
        val tracker = tracker(sharing)
        sharing.start()
        runCurrent()
        val job = launch { tracker.run({ precise }) }
        runCurrent()
        walkToMoving(tracker)
        job.cancel()
        runCurrent()
        advanceTimeBy(6_000)
        runCurrent()
        assertEquals(MovementStatus.NotSharing, tracker.status.value)

        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        assertEquals(StartShareResult.Started, sharing.start("cmd-2"))
        runCurrent()
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        walkToMoving(tracker)
        session.value = SessionState.SignedOut
        runCurrent()
        assertEquals(MovementStatus.NotSharing, tracker.status.value)
        assertEquals(0, source.active)
    }

    @Test fun approximatePermissionNeverSubscribesAndDowngradeResets() = runTest {
        val (_, tracker) = started()
        precise = false
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        assertEquals(MovementStatus.PreciseLocationNeeded, tracker.status.value)
        assertEquals(0, source.subscriptions)
        precise = true
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, source.active)
        walkToMoving(tracker)
        precise = false
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(MovementStatus.PreciseLocationNeeded, tracker.status.value)
        assertEquals(0, source.active)
        precise = true
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(
            MovementStatus.Reading(MovementState.UNKNOWN, MovementReason.NOT_ENOUGH_EVIDENCE, null),
            tracker.status.value,
        )
    }

    @Test fun cancellingRunUnsubscribesWithoutResetting() = runTest {
        val (_, tracker) = started()
        val job = launch { tracker.run({ precise }) }
        runCurrent()
        walkToMoving(tracker)
        val before = tracker.status.value
        job.cancel()
        runCurrent()
        assertEquals(0, source.active)
        assertEquals(before, tracker.status.value)
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(31L, tracker.observationAgeSeconds())
        backgroundScope.launch { tracker.run({ precise }) }
        runCurrent()
        assertEquals(MovementStatus.Reading(MovementState.UNKNOWN, MovementReason.GAP, null), tracker.status.value)
    }

    @Test fun acceptedObservationIsHandedOverOnceWithItsAge() = runTest {
        val (_, tracker) = started()
        val handed = mutableListOf<Triple<MovementObservation, MovementReading, Long>>()
        backgroundScope.launch {
            tracker.run({ precise }) { observation, reading, ageMs -> handed += Triple(observation, reading, ageMs) }
        }
        runCurrent()
        val first = obs(currentTime, 0.0)
        source.emit(first)
        runCurrent()
        assertEquals(1, handed.size)
        assertEquals(first, handed.single().first)
        assertEquals(first.elapsedMs, handed.single().second.lastObservationMs)
        assertEquals(0L, handed.single().third)

        advanceTimeBy(5_000)
        runCurrent()
        val second = obs(currentTime - 2_500, 1.4 * (currentTime / 1000.0))
        source.emit(second)
        runCurrent()
        assertEquals(2, handed.size)
        assertEquals(second, handed[1].first)
        assertEquals(second.elapsedMs, handed[1].second.lastObservationMs)
        assertEquals(2_500L, handed[1].third)
    }

    @Test fun nothingIsHandedOverAfterStop() = runTest {
        val inFlight = InFlightSource()
        val (sharing, tracker) = started(inFlight)
        val handed = mutableListOf<MovementObservation>()
        backgroundScope.launch {
            tracker.run({ precise }) { observation, _, _ -> handed += observation }
        }
        runCurrent()
        val collector = checkNotNull(inFlight.collector)
        val first = obs(currentTime, 0.0)
        collector.emit(first)
        assertEquals(listOf(first), handed)

        sharing.stopSharing()
        runCurrent()
        collector.emit(obs(currentTime + 5_000, 30.0))
        assertEquals(listOf(first), handed)
    }

    @Test fun nothingIsHandedOverForAnotherShare() = runTest {
        val inFlight = InFlightSource()
        val (sharing, tracker) = started(inFlight)
        val handed = mutableListOf<MovementObservation>()
        backgroundScope.launch {
            tracker.run({ precise }) { observation, _, _ -> handed += observation }
        }
        runCurrent()
        val firstCollector = checkNotNull(inFlight.collector)
        val first = obs(currentTime, 0.0)
        firstCollector.emit(first)
        assertEquals(listOf(first), handed)

        sharing.stopSharing()
        runCurrent()
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        assertEquals(StartShareResult.Started, sharing.start("cmd-2"))
        runCurrent()
        firstCollector.emit(obs(currentTime + 5_000, 60.0))
        assertEquals(listOf(first), handed)
    }

    @Test fun nothingIsHandedOverWithoutPreciseLocation() = runTest {
        val inFlight = InFlightSource()
        val (_, tracker) = started(inFlight)
        val handed = mutableListOf<MovementObservation>()
        backgroundScope.launch {
            tracker.run({ precise }) { observation, _, _ -> handed += observation }
        }
        runCurrent()
        val collector = checkNotNull(inFlight.collector)
        val first = obs(currentTime, 0.0)
        collector.emit(first)
        assertEquals(listOf(first), handed)

        precise = false
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(MovementStatus.PreciseLocationNeeded, tracker.status.value)
        collector.emit(obs(currentTime, 30.0))
        assertEquals(listOf(first), handed)
    }

    @Test fun anOlderRunEndingLateDoesNotDisconnectTheNewOne() = runTest {
        val (_, tracker) = started()
        val handed = mutableListOf<MovementObservation>()
        val older = launch { tracker.run({ precise }) }
        runCurrent()
        backgroundScope.launch { tracker.run({ precise }) { observation, _, _ -> handed += observation } }
        runCurrent()
        older.cancel()
        advanceTimeBy(1_000)
        runCurrent()
        val observation = obs(currentTime, 0.0)
        source.emit(observation)
        runCurrent()
        assertEquals(listOf(observation), handed)
    }

    @Test fun nothingIsHandedOverAfterRunIsCancelled() = runTest {
        val inFlight = InFlightSource()
        val (_, tracker) = started(inFlight)
        val handed = mutableListOf<MovementObservation>()
        val job = launch {
            tracker.run({ precise }) { observation, _, _ -> handed += observation }
        }
        runCurrent()
        val collector = checkNotNull(inFlight.collector)
        val first = obs(currentTime, 0.0)
        collector.emit(first)
        assertEquals(listOf(first), handed)

        job.cancel()
        runCurrent()
        collector.emit(obs(currentTime + 5_000, 30.0))
        assertEquals(listOf(first), handed)
    }

    private class InFlightSource : MovementObservationSource {
        var collector: FlowCollector<MovementObservation>? = null
            private set

        override fun observations(intervalMs: Long): Flow<MovementObservation> = object : Flow<MovementObservation> {
            override suspend fun collect(collector: FlowCollector<MovementObservation>) {
                this@InFlightSource.collector = collector
                awaitCancellation()
            }
        }
    }

    private class FakeMovementSource : MovementObservationSource {
        var active = 0
            private set
        var subscriptions = 0
            private set
        private var sender: Channel<MovementObservation>? = null

        override fun observations(intervalMs: Long): Flow<MovementObservation> = channelFlow {
            subscriptions++
            active++
            val channel = Channel<MovementObservation>(Channel.UNLIMITED)
            sender = channel
            try {
                for (observation in channel) send(observation)
            } finally {
                active--
            }
        }

        fun emit(observation: MovementObservation) {
            checkNotNull(sender).trySend(observation)
        }
    }
}
