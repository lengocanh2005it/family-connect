package com.familyconnect.app.core.location

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.ui.home.share.ShareRequest
import java.io.IOException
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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdaptiveUpdateLoopTest {
    private var now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }
    private val repository = FakeLocationShareRepository()
    private val fixes = FakeLocationFixSource()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
    private val store = FakeActiveShareStore()
    private val sendLog = RecordingSendLog()
    private var battery: Int? = 80
    private var ids = 0

    private val everyone = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)

    private fun TestScope.controller(log: UpdateSendLog = sendLog) = LocationSharingController(
        repository, fixes, clock, session, backgroundScope, store, { "account-a" },
        newId = { "sample-${++ids}" },
        updatePolicy = AdaptiveUpdatePolicy(),
        batteryLevel = { battery },
        sendLog = log,
    )

    private fun moving() = fixWith(speedMps = 3f, accuracy = 10f)
    private fun stationary() = fixWith(speedMps = 0.2f, accuracy = 10f)
    private fun fixWith(speedMps: Float?, accuracy: Float) {
        fixes.fix = { LocationFix(10.0, 106.0, accuracy, speedMps = speedMps) }
    }

    private suspend fun LocationSharingController.tick() = publishUpdateIfDue(hasPermission = true, precise = true)

    @Test fun movingFixSendsEveryFifteenSeconds() = runTest {
        moving()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        assertEquals(UpdateDecision(Duration.ofSeconds(15), "MOVING"), controller.updateDecision())
        now = now.plusSeconds(14)
        assertNull(controller.tick())
        now = now.plusSeconds(1)
        assertEquals(PublishResult.Sent, controller.tick())
        assertEquals(2, repository.publishes.size)
    }

    @Test fun stationaryFixWaitsNinetySecondsInsteadOfThirty() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        now = now.plusSeconds(30)
        assertNull(controller.tick())
        now = now.plusSeconds(59)
        assertNull(controller.tick())
        now = now.plusSeconds(1)
        assertEquals(PublishResult.Sent, controller.tick())
        assertEquals("STATIONARY", controller.updateDecision().reason)
    }

    @Test fun batteryDroppingBelowFifteenPercentStretchesTheCurrentGap() = runTest {
        moving()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        battery = 14
        now = now.plusSeconds(15)
        assertNull(controller.tick())
        assertEquals(UpdateDecision(Duration.ofSeconds(90), "LOW_BATTERY"), controller.updateDecision())
        now = now.plusSeconds(75)
        assertEquals(PublishResult.Sent, controller.tick())
    }

    @Test fun missingSpeedAndUnknownBatteryKeepTheThirtySecondDefault() = runTest {
        fixWith(speedMps = null, accuracy = 10f)
        battery = null
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        assertEquals(Duration.ofSeconds(30), controller.updateDecision().interval)
        now = now.plusSeconds(29)
        assertNull(controller.tick())
        now = now.plusSeconds(1)
        assertEquals(PublishResult.Sent, controller.tick())
    }

    @Test fun poorAccuracyWhileMovingNeverSpeedsUpTheLoop() = runTest {
        fixWith(speedMps = 5f, accuracy = 250f)
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        now = now.plusSeconds(15)
        assertNull(controller.tick())
        assertEquals(UpdateDecision(Duration.ofSeconds(30), "POOR_ACCURACY_FALLBACK"), controller.updateDecision())
    }

    @Test fun theNextIntervalFollowsTheLatestFix() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        assertEquals("STATIONARY", controller.updateDecision().reason)

        moving()
        now = now.plusSeconds(90)
        assertEquals(PublishResult.Sent, controller.tick())
        assertEquals("MOVING", controller.updateDecision().reason)
    }

    @Test fun everySuccessfulSendIsLoggedWithTheIntervalItChose() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        moving()
        now = now.plusSeconds(90)
        controller.tick()

        assertEquals(
            listOf(
                SendLogEntry("share-1", 1, Instant.parse("2026-11-28T10:00:00Z"), 90, "STATIONARY", 0.2f, 80, 10f),
                SendLogEntry("share-1", 2, Instant.parse("2026-11-28T10:01:30Z"), 15, "MOVING", 3f, 80, 10f),
            ),
            sendLog.recorded,
        )
    }

    @Test fun failedSendsAreNotLogged() = runTest {
        moving()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        now = now.plusSeconds(15)
        controller.tick()

        assertTrue(sendLog.recorded.isEmpty())
    }

    @Test fun aLogWriteFailureDoesNotFailTheSend() = runTest {
        moving()
        val broken = object : UpdateSendLog {
            override fun entries(): Flow<List<SendLogEntry>> = MutableStateFlow(emptyList())
            override suspend fun record(entry: SendLogEntry) = throw IOException("disk full")
        }
        val controller = controller(broken)

        assertEquals(StartShareResult.Started, controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true))
        now = now.plusSeconds(15)
        assertEquals(PublishResult.Sent, controller.tick())
    }

    @Test fun adaptiveLoopSendsFewerTimesThanTheFixedBaselineWhileStationary() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        repeat(600 / 5) {
            now = now.plusSeconds(5)
            controller.tick()
        }

        val stats = sendStats(sendLog.recorded, "share-1")!!
        assertEquals(SendStats(sends = 7, baseline = 19), stats)
        assertTrue(stats.sends < stats.baseline)
    }

    @Test fun aFailedAttemptWhileStationaryIsRetriedAfterThirtySecondsNotNinety() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        now = now.plusSeconds(90)
        assertTrue(controller.tick() is PublishResult.Failed)

        repository.publishResult = { ApiResult.Success(Unit) }
        now = now.plusSeconds(29)
        assertNull(controller.tick())
        now = now.plusSeconds(1)
        assertEquals(PublishResult.Sent, controller.tick())
        assertEquals(3, repository.publishes.size)
    }

    @Test fun aSuccessfulSendStillWaitsTheFullAdaptiveInterval() = runTest {
        stationary()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        now = now.plusSeconds(90)
        assertEquals(PublishResult.Sent, controller.tick())

        now = now.plusSeconds(30)
        assertNull(controller.tick())
        now = now.plusSeconds(60)
        assertEquals(PublishResult.Sent, controller.tick())
    }

    @Test fun aFailedSendThatDetectsStationaryMotionRetriesAfterThirtySeconds() = runTest {
        moving()
        val controller = controller()
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        stationary()
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        now = now.plusSeconds(15)
        assertTrue(controller.tick() is PublishResult.Failed)
        assertEquals("STATIONARY", controller.updateDecision().reason)

        repository.publishResult = { ApiResult.Success(Unit) }
        now = now.plusSeconds(29)
        assertNull(controller.tick())
        now = now.plusSeconds(1)
        assertEquals(PublishResult.Sent, controller.tick())
        now = now.plusSeconds(30)
        assertNull(controller.tick())
    }

    @Test fun switchingAccountsForgetsThePreviousFix() = runTest {
        moving()
        var account = "account-a"
        val controller = LocationSharingController(
            repository, fixes, clock, session, backgroundScope, store, { account },
            newId = { "sample-${++ids}" },
            updatePolicy = AdaptiveUpdatePolicy(),
            batteryLevel = { battery },
            sendLog = sendLog,
        )
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)
        assertEquals("MOVING", controller.updateDecision().reason)

        account = "account-b"
        controller.restorePrivacyControl()
        assertEquals("DEFAULT", controller.updateDecision().reason)
    }

    @Test fun aFixFromThePreviousAccountCannotReplaceTheResetContext() = runTest {
        stationary()
        var account = "account-a"
        val controller = LocationSharingController(
            repository, fixes, clock, session, backgroundScope, store, { account },
            updatePolicy = AdaptiveUpdatePolicy(),
            batteryLevel = { battery },
        )
        controller.startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

        val fix = CompletableDeferred<LocationFix>()
        fixes.fix = { fix.await() }
        val publish = async { controller.publishUpdate(hasPermission = true, precise = true) }
        runCurrent()
        account = "account-b"
        controller.restorePrivacyControl()
        fix.complete(LocationFix(10.0, 106.0, 10f, speedMps = 3f))

        assertEquals(PublishResult.ShareEnded, publish.await())
        assertEquals("DEFAULT", controller.updateDecision().reason)
    }

    private class RecordingSendLog : UpdateSendLog {
        val recorded = mutableListOf<SendLogEntry>()
        override fun entries(): Flow<List<SendLogEntry>> = MutableStateFlow(recorded.toList())
        override suspend fun record(entry: SendLogEntry) {
            recorded += entry
        }
    }
}
