package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.ui.home.share.ShareRequest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObservationPublishTest {
    private var now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private var elapsedMs = 0L
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }
    private val repository = FakeLocationShareRepository()
    private val fixes = FakeLocationFixSource()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
    private val store = FakeActiveShareStore()
    private var userId = "account-a"
    private var ids = 0
    private var battery: Int? = 80
    private var updatePolicy: UpdatePolicy = FixedUpdatePolicy()
    private val recorded = mutableListOf<SendLogEntry>()
    private val sendLog = object : UpdateSendLog {
        override fun entries(): Flow<List<SendLogEntry>> = MutableStateFlow(recorded.toList())
        override suspend fun record(entry: SendLogEntry) {
            recorded += entry
        }
    }

    private val everyone = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)

    private val LocationSharingController.active get() = state.value as LocationSharingState.Active

    private fun TestScope.controller() = LocationSharingController(
        repository, fixes, clock, session, backgroundScope, store, { userId },
        newId = { "sample-${++ids}" },
        updatePolicy = updatePolicy,
        batteryLevel = { battery },
        sendLog = sendLog,
    )

    private suspend fun LocationSharingController.startEveryone() = startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

    private fun advance(seconds: Long) {
        now = now.plusSeconds(seconds)
        elapsedMs += seconds * 1000
    }

    private fun observation(
        lat: Double = 10.0,
        lon: Double = 106.0,
        accuracyM: Float = 10f,
        speedMps: Float? = 0f,
    ) = MovementObservation(elapsedMs, lat, lon, accuracyM, speedMps)

    private fun reading(
        observation: MovementObservation,
        state: MovementState = MovementState.STATIONARY,
        courseDeg: Double? = null,
        accepted: Boolean = true,
    ) = MovementReading(
        state,
        MovementReason.NOT_ENOUGH_EVIDENCE,
        if (accepted) observation.elapsedMs else observation.elapsedMs - 1_000,
        courseDeg,
    )

    private suspend fun LocationSharingController.publish(
        observation: MovementObservation,
        ageMs: Long = 0,
        state: MovementState = MovementState.STATIONARY,
        courseDeg: Double? = null,
        accepted: Boolean = true,
    ): PublishResult? = publishObservation(observation, reading(observation, state, courseDeg, accepted), ageMs)

    @Test fun publishedSampleIsTheObservationWithItsMeasuredCaptureTime() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertEquals(1, repository.publishes.size)

        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 7f), ageMs = 4_000))
        val sample = repository.publishes.last().second
        assertEquals("sample-2", sample.sampleId)
        assertEquals(2, sample.seq)
        assertEquals(10.001, sample.lat, 0.0)
        assertEquals(106.0, sample.lon, 0.0)
        assertEquals(7.0, sample.accuracy, 0.0)
        assertEquals(now.minusSeconds(4), sample.capturedAt)
        assertEquals(1, fixes.calls)

        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.002, accuracyM = 7f), ageMs = -5_000))
        assertEquals(now, repository.publishes.last().second.capturedAt)
    }

    @Test fun everySendPathCarriesTheBatteryLevelReadForThatSample() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertEquals(80, repository.publishes.last().second.batteryPct)

        advance(30)
        battery = 41
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        assertEquals(41, repository.publishes.last().second.batteryPct)

        advance(15)
        battery = 40
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001)))
        assertEquals(40, repository.publishes.last().second.batteryPct)
    }

    @Test fun anUnknownBatteryLevelStillSendsTheLocation() = runTest {
        battery = null
        controller().startEveryone()
        assertNull(repository.publishes.single().second.batteryPct)
    }

    @Test fun fixCaptureTimeIsUsedAndFutureFixTimeIsClampedToNow() = runTest {
        fixes.fix = { LocationFix(10.0, 106.0, 12.5f, capturedAt = now.minusSeconds(10)) }
        val controller = controller()
        controller.startEveryone()
        assertEquals(now.minusSeconds(10), repository.publishes.single().second.capturedAt)

        advance(30)
        fixes.fix = { LocationFix(10.001, 106.0, 8f, capturedAt = now.plusSeconds(60)) }
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        assertEquals(now, repository.publishes.last().second.capturedAt)
    }

    @Test fun firstSampleOfTheShareIsTheComparisonPoint() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(10)
        assertNull(controller.publish(observation()))
        assertEquals(1, repository.publishes.size)

        advance(5)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals(2, repository.publishes.last().second.seq)
        assertEquals("MOVED", recorded.last().reason)
    }

    @Test fun retryKeepsSampleIdCaptureTimeAndSeq() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f), ageMs = 3_000) is PublishResult.Failed)
        val pending = repository.publishes.last().second
        assertEquals("sample-2", pending.sampleId)
        assertEquals(2, pending.seq)
        assertEquals(now.minusSeconds(3), pending.capturedAt)
        assertEquals(pending, controller.active.pendingSample)

        repository.publishResult = { ApiResult.Success(Unit) }
        advance(14)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.002, accuracyM = 9f), ageMs = 5_000))
        assertEquals(pending, repository.publishes.last().second)
        assertEquals(1, fixes.calls)
        assertNull(controller.active.pendingSample)
        assertEquals("RETRY", recorded.last().reason)
        assertEquals(8f, recorded.last().accuracyM)
    }

    @Test fun pendingSampleIsNotRetriedWhenTheClockGoesBackwards() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)
        val pending = repository.publishes.last().second
        assertEquals(2, pending.seq)

        repository.publishResult = { ApiResult.Success(Unit) }
        now = now.minusSeconds(60)
        elapsedMs += 15_000
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.002, accuracyM = 8f)))
        val sent = repository.publishes.last().second
        assertEquals(3, sent.seq)
        assertNotEquals(pending, sent)
        assertEquals("MAX_WAIT", recorded.last().reason)
        assertEquals(1, repository.publishes.count { it.second == pending })
    }

    @Test fun clockGoingBackwardsSinceLastSendTriggersMaxWait() = runTest {
        val controller = controller()
        controller.startEveryone()
        now = now.minusSeconds(30)
        elapsedMs += 15_000
        assertEquals(PublishResult.Sent, controller.publish(observation()))
        assertEquals(2, repository.publishes.last().second.seq)
        assertEquals(10.0, repository.publishes.last().second.lat, 0.0)
        assertEquals("MAX_WAIT", recorded.last().reason)
        assertEquals(90, recorded.last().intervalSeconds)
    }

    @Test fun pendingSampleIsReplacedAfterThirtySecondsWithTheNextSeq() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)
        val old = repository.publishes.last().second
        assertEquals(2, old.seq)

        repository.publishResult = { ApiResult.Success(Unit) }
        advance(30)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.002, accuracyM = 8f), ageMs = 2_000))
        val replacement = repository.publishes.last().second
        assertEquals("sample-3", replacement.sampleId)
        assertEquals(3, replacement.seq)
        assertEquals(now.minusSeconds(2), replacement.capturedAt)
        assertEquals(10.002, replacement.lat, 0.0)
        assertEquals(1, repository.publishes.count { it.second == old })
        assertEquals(3, controller.active.lastSeq)
        assertNull(controller.active.pendingSample)
    }

    @Test fun failedSendWaitsFifteenSecondsBeforeTheRetry() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)

        repository.publishResult = { ApiResult.Success(Unit) }
        advance(10)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        advance(5)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
    }

    @Test fun lowBatteryHoldsAMoveUntilTheLongestWait() = runTest {
        battery = 14
        val controller = controller()
        controller.startEveryone()
        advance(15)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        advance(75)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals("MAX_WAIT", recorded.last().reason)
    }

    @Test fun failedSendDoesNotMoveTheComparisonPoint() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)

        repository.publishResult = { ApiResult.Success(Unit) }
        advance(30)
        assertNull(controller.publish(observation(lat = 10.0, accuracyM = 10f)))
        assertEquals(2, repository.publishes.size)
    }

    @Test fun stopLeavesNothingPendingAndIgnoresALateObservation() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)
        assertEquals(2, repository.publishes.size)

        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StopShareResult.Failed(ApiError.Network), controller.stopSharing())
        assertTrue(controller.active.stopPending)
        assertNull(controller.active.pendingSample)
        advance(15)
        assertNull(controller.publish(observation(lat = 10.002, accuracyM = 8f)))
        assertEquals(2, repository.publishes.size)

        repository.stopResult = { ApiResult.Success(Unit) }
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
        advance(15)
        assertNull(controller.publish(observation(lat = 10.003, accuracyM = 8f)))
        assertEquals(2, repository.publishes.size)
    }

    @Test fun expiryStopsTheShareAndIgnoresALateObservation() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        assertEquals(StartShareResult.StartedWithPublishError, controller.startEveryone())
        assertEquals(1, repository.publishes.size)
        now = FAKE_SHARE_EXPIRES
        elapsedMs = 30 * 60_000L
        assertEquals(PublishResult.ShareEnded, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(1, repository.publishes.size)
        assertEquals(1, fixes.calls)
    }

    @Test fun signOutAndRevocationLeaveNothingPendingAndIgnoreALateObservation() = runTest {
        val controller = controller()
        controller.startEveryone()
        session.value = SessionState.SignedOut
        runCurrent()
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        advance(15)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals(1, repository.publishes.size)

        session.value = SessionState.SignedIn
        runCurrent()
        assertEquals("share-1", controller.active.shareId)
        repository.stopAllResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(ApiResult.Failure(ApiError.Network), controller.stopAllSharing(signOutAfter = true))
        advance(15)
        assertNull(controller.publish(observation(lat = 10.002, accuracyM = 8f)))
        assertEquals(1, repository.publishes.size)
    }

    @Test fun newShareLeavesNothingPendingAndIgnoresALateObservation() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advance(15)
        assertTrue(controller.publish(observation(lat = 10.001, accuracyM = 8f)) is PublishResult.Failed)
        val old = repository.publishes.last().second
        assertEquals(2, old.seq)
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
        advance(5)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals(2, repository.publishes.size)

        fixes.fix = { LocationFix(10.02, 106.0, 10f) }
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StartShareResult.StartedWithPublishError, controller.startEveryone())
        val fresh = repository.publishes.last().second
        assertEquals("sample-3", fresh.sampleId)
        assertEquals(1, fresh.seq)
        assertEquals(10.02, fresh.lat, 0.0)
        assertEquals(1, repository.publishes.count { it.second == old })

        repository.publishResult = { ApiResult.Success(Unit) }
        advance(1)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.02, accuracyM = 10f)))
        assertEquals(fresh, repository.publishes.last().second)
        assertEquals(2, repository.publishes.count { it.second == fresh })
    }

    @Test fun processRestartSendsTheFirstUsableFixOnceTheSpacingAllows() = runTest {
        controller().startEveryone()
        assertEquals(1, repository.publishes.size)
        val reopened = controller()
        runCurrent()
        assertEquals("share-1", reopened.active.shareId)
        assertEquals(1, repository.publishes.size)

        advance(5)
        assertNull(reopened.publish(observation(lat = 10.001, accuracyM = 8f)))
        advance(5)
        assertEquals(PublishResult.Sent, reopened.publish(observation(lat = 10.001, accuracyM = 8f)))
        val sample = repository.publishes.last().second
        assertEquals("sample-2", sample.sampleId)
        assertEquals(2, sample.seq)
    }

    @Test fun fallbackLoopIsQuietWhileObservationsArriveAndTakesOverAfterThirtySeconds() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(30)
        assertNull(controller.publish(observation()))
        advance(1)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        advance(29)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        advance(1)
        assertEquals(PublishResult.Sent, controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(2, repository.publishes.size)
    }

    @Test fun triedAndConfirmedSendsAreCountedApartForEachShare() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(90)
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        controller.publish(observation())
        val failed = checkNotNull(controller.eventUpdateStatus())
        assertEquals(2 to 1, failed.sendsTried to failed.sendsConfirmed)
        repository.publishResult = { ApiResult.Success(Unit) }
        advance(20)
        assertEquals(PublishResult.Sent, controller.publish(observation()))
        val sent = checkNotNull(controller.eventUpdateStatus())
        assertEquals(3 to 2, sent.sendsTried to sent.sendsConfirmed)

        controller.stopSharing()
        runCurrent()
        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", now, FAKE_SHARE_EXPIRES))
        }
        controller.startSharing(everyone, "cmd-2", hasPermission = true, precise = true)
        advance(1)
        controller.publish(observation())
        val next = checkNotNull(controller.eventUpdateStatus())
        assertEquals(1 to 1, next.sendsTried to next.sendsConfirmed)
    }

    @Test fun fallbackWaitsAsLongAsTheAcquisitionPlanSays() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(30)
        assertNull(controller.publish(observation()))
        controller.expectObservationWithin(105_000)
        advance(105)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertNotNull(controller.eventUpdateStatus())
        advance(1)
        assertNull(controller.eventUpdateStatus())
        assertEquals(PublishResult.Sent, controller.publishUpdateIfDue(hasPermission = true, precise = true))
    }

    @Test fun theFallbackNeverWaitsLessThanThirtySeconds() = runTest { assertWaitsThirtySecondsWith(1_000L) }

    @Test fun theFallbackWaitsThirtySecondsWithoutAPlan() = runTest { assertWaitsThirtySecondsWith(null) }

    private suspend fun TestScope.assertWaitsThirtySecondsWith(limitMs: Long?) {
        val controller = controller()
        controller.startEveryone()
        advance(30)
        assertNull(controller.publish(observation()))
        controller.expectObservationWithin(105_000)
        controller.expectObservationWithin(limitMs)
        advance(30)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        advance(1)
        assertEquals(PublishResult.Sent, controller.publishUpdateIfDue(hasPermission = true, precise = true))
    }

    @Test fun approximateLocationFallsBackEvenWhileObservationsArrive() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(30)
        assertNull(controller.publish(observation()))
        advance(1)
        assertEquals(PublishResult.Sent, controller.publishUpdateIfDue(hasPermission = true, precise = false))
        assertEquals(2, repository.publishes.size)
    }

    @Test fun permissionLossIsDetectedWhileObservationsArrive() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(10)
        assertNull(controller.publish(observation()))
        advance(1)
        assertEquals(PublishResult.PermissionLost, controller.publishUpdateIfDue(hasPermission = false, precise = true))
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun handledObservationUpdatesTheFallbackSpeed() = runTest {
        updatePolicy = AdaptiveUpdatePolicy()
        val controller = controller()
        controller.startEveryone()
        assertEquals("DEFAULT", controller.updateDecision().reason)
        advance(10)
        assertNull(controller.publish(observation(speedMps = 5f, accuracyM = 10f)))
        assertEquals(UpdateDecision(Duration.ofSeconds(15), "MOVING"), controller.updateDecision())
    }

    @Test fun sendLogCarriesThePolicyReasonAndMaxWait() = runTest {
        val startAt = now
        val controller = controller()
        controller.startEveryone()
        assertEquals(
            SendLogEntry("share-1", 1, startAt, 30, "default", null, 80, 12.5f),
            recorded.first(),
        )
        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f, speedMps = 3f)))
        assertEquals(SendLogEntry("share-1", 2, now, 90, "MOVED", 3f, 80, 8f), recorded.last())
        advance(90)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f, speedMps = 3f)))
        assertEquals(SendLogEntry("share-1", 3, now, 90, "MAX_WAIT", 3f, 80, 8f), recorded.last())
    }

    @Test fun eventStatusTracksLatestDecisionHoldsAndLastSendReason() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertNull(controller.eventUpdateStatus())

        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        var status = checkNotNull(controller.eventUpdateStatus())
        assertEquals(EventDecision(EventAction.SEND, EventReason.MOVED), status.latest)
        assertEquals(0, status.holdsSinceSend)
        assertEquals(EventReason.MOVED, status.lastSendReason)
        assertEquals(EventUpdateConfig(), status.config)

        advance(5)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        status = checkNotNull(controller.eventUpdateStatus())
        assertEquals(EventDecision(EventAction.HOLD, EventReason.MIN_SPACING), status.latest)
        assertEquals(1, status.holdsSinceSend)
        assertEquals(EventReason.MOVED, status.lastSendReason)

        advance(4)
        assertNull(controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        status = checkNotNull(controller.eventUpdateStatus())
        assertEquals(EventDecision(EventAction.HOLD, EventReason.NO_CHANGE), status.latest)
        assertEquals(2, status.holdsSinceSend)
        assertEquals(EventReason.MOVED, status.lastSendReason)
    }

    @Test fun aSendFromAnotherPathClearsTheLastSendReason() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertEquals(EventReason.MOVED, controller.eventUpdateStatus()?.lastSendReason)
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        val status = checkNotNull(controller.eventUpdateStatus())
        assertNull(status.lastSendReason)
    }

    @Test fun eventStatusIsAbsentAfterThirtySecondsWithoutObservations() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertNotNull(controller.eventUpdateStatus())

        advance(31)
        assertNull(controller.eventUpdateStatus())
    }

    @Test fun eventStatusIsAbsentAfterTheShareEnds() = runTest {
        val controller = controller()
        controller.startEveryone()
        advance(15)
        assertEquals(PublishResult.Sent, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        assertNotNull(controller.eventUpdateStatus())

        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StopShareResult.Failed(ApiError.Network), controller.stopSharing())
        assertTrue(controller.active.stopPending)
        assertNull(controller.eventUpdateStatus())

        repository.stopResult = { ApiResult.Success(Unit) }
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(controller.eventUpdateStatus())
    }

    @Test fun publishObservationIsBusyWhileAnotherPublishHoldsTheLock() = runTest {
        val controller = controller()
        controller.startEveryone()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        repository.publishResult = {
            started.complete(Unit)
            finish.await()
            ApiResult.Success(Unit)
        }
        advance(30)
        val update = async { controller.publishUpdate(hasPermission = true, precise = true) }
        started.await()
        assertEquals(PublishResult.Busy, controller.publish(observation(lat = 10.001, accuracyM = 8f)))
        finish.complete(Unit)
        assertEquals(PublishResult.Sent, update.await())
        assertEquals(2, repository.publishes.size)
    }
}
