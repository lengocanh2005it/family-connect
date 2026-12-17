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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundSharingTest {
    private val repository = FakeLocationShareRepository()
    private val fixes = FakeLocationFixSource()
    private val store = FakeActiveShareStore()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
    private var access = BackgroundAccess(hasLocation = true, precise = true, notificationsVisible = true)
    private var ids = 0
    private val everyone = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)

    private fun TestScope.clock() = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = FAKE_SHARE_STARTED.plusMillis(currentTime)
    }

    private fun TestScope.controller() = LocationSharingController(
        repository, fixes, clock(), session, backgroundScope, store, { "me" }, newId = { "sample-${++ids}" },
    )

    private suspend fun LocationSharingController.start(commandId: String = "cmd-1") =
        startSharing(everyone, commandId, hasPermission = true, precise = true)

    private fun TestScope.runIn(background: BackgroundSharing) = async { background.run("share-1") { access } }

    @Test fun sendsOneSamplePerIntervalWithAGrowingSequence() = runTest {
        val sharing = controller().also { it.start() }
        val run = runIn(BackgroundSharing(sharing))
        advanceTimeBy(90_001)

        assertEquals(listOf(1, 2, 3, 4), repository.publishes.map { it.second.seq })
        sharing.stopSharing()
        assertEquals(BackgroundEnd.Stopped, run.await())
    }

    @Test fun stopEndsTheRunWithoutWaitingForTheNextPoll() = runTest {
        val sharing = controller().also { it.start() }
        val background = BackgroundSharing(sharing)
        val run = runIn(background)
        runCurrent()
        assertEquals("share-1", background.runningShareId.value)
        val before = currentTime

        sharing.stopSharing()

        assertEquals(BackgroundEnd.Stopped, run.await())
        assertEquals(before, currentTime)
        assertNull(background.runningShareId.value)
        assertNull(background.notice.value)
    }

    @Test fun stopWhileOfflineIsUnconfirmedAndCollectsNothingMore() = runTest {
        val sharing = controller().also { it.start() }
        val run = runIn(BackgroundSharing(sharing))
        runCurrent()
        val collected = fixes.calls
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }

        sharing.stopSharing()

        assertEquals(BackgroundEnd.StopUnconfirmed, run.await())
        advanceTimeBy(120_000)
        assertEquals(collected, fixes.calls)
        assertEquals(1, repository.publishes.size)
    }

    @Test fun staysAliveUntilTheStopRequestIsAnswered() = runTest {
        val sharing = controller().also { it.start() }
        val run = runIn(BackgroundSharing(sharing))
        val answer = CompletableDeferred<ApiResult<Unit>>()
        repository.stopResult = { answer.await() }
        launch { sharing.stopSharing() }
        advanceTimeBy(20_000)
        assertTrue(sharing.state.value is LocationSharingState.Stopping)
        assertFalse(run.isCompleted)

        answer.complete(ApiResult.Success(Unit))
        assertEquals(BackgroundEnd.Stopped, run.await())
    }

    @Test fun stopAllEndsTheRunWhileTheShareStillLooksActive() = runTest {
        val sharing = controller().also { it.start() }
        repository.stopAllResult = { ApiResult.Failure(ApiError.Network) }
        val run = runIn(BackgroundSharing(sharing))
        runCurrent()

        sharing.stopAllSharing(signOutAfter = false)

        assertTrue(sharing.state.value is LocationSharingState.Active)
        assertEquals(BackgroundEnd.Stopped, run.await())
    }

    @Test fun stopAllDuringAFixEndsTheRunInsteadOfCrashingIt() = runTest {
        val sharing = controller().also { it.start() }
        repository.stopAllResult = { ApiResult.Failure(ApiError.Network) }
        fixes.fix = { awaitCancellation() }
        val run = runIn(BackgroundSharing(sharing))
        advanceTimeBy(31_000)

        sharing.stopAllSharing(signOutAfter = false)

        assertEquals(BackgroundEnd.Stopped, run.await())
    }

    @Test fun aShareRevokedOnTheServerEndsTheRun() = runTest {
        for (status in listOf(410, 404)) {
            repository.publishes.clear()
            repository.publishResult = { ApiResult.Success(Unit) }
            val sharing = controller().also { it.start("cmd-$status") }
            val background = BackgroundSharing(sharing)
            val run = runIn(background)
            repository.publishResult = { ApiResult.Failure(ApiError.Unexpected(status, null)) }

            assertEquals(BackgroundEnd.ShareEnded, run.await())
            assertEquals(SHARE_ENDED_MESSAGE, background.notice.value)
            advanceTimeBy(60_000)
            assertEquals(2, repository.publishes.size)
        }
    }

    @Test fun lostPermissionStopsTheShareOnTheServer() = runTest {
        val sharing = controller().also { it.start() }
        val background = BackgroundSharing(sharing)
        val run = runIn(background)
        runCurrent()
        access = access.copy(hasLocation = false, precise = false)

        assertEquals(BackgroundEnd.PermissionLost, run.await())
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(1, repository.publishes.size)
        assertEquals(PERMISSION_LOST_MESSAGE, background.notice.value)
    }

    @Test fun signingOutEndsTheRun() = runTest {
        val run = runIn(BackgroundSharing(controller().also { it.start() }))
        runCurrent()

        session.value = SessionState.SignedOut

        assertEquals(BackgroundEnd.Stopped, run.await())
        advanceTimeBy(60_000)
        assertEquals(1, repository.publishes.size)
    }

    @Test fun expiryEndsTheRunAndNothingIsSentAfterwards() = runTest {
        val run = runIn(BackgroundSharing(controller().also { it.start() }))

        run.await()

        assertEquals(FAKE_SHARE_EXPIRES, clock().instant())
        val sent = repository.publishes.size
        advanceTimeBy(120_000)
        assertEquals(sent, repository.publishes.size)
        assertTrue(repository.publishes.all { it.second.capturedAt < FAKE_SHARE_EXPIRES })
    }

    @Test fun hiddenNotificationEndsTheRunButKeepsTheShare() = runTest {
        val sharing = controller().also { it.start() }
        val background = BackgroundSharing(sharing)
        val run = runIn(background)
        runCurrent()
        access = access.copy(notificationsVisible = false)

        assertEquals(BackgroundEnd.NotificationsOff, run.await())
        assertEquals(NOTIFICATIONS_OFF_MESSAGE, background.notice.value)
        assertTrue(sharing.state.value is LocationSharingState.Active)
        assertTrue(repository.stops.isEmpty())
    }

    @Test fun aSampleThatWasNotConfirmedIsSentAgainWithTheSameId() = runTest {
        val sharing = controller().also { it.start() }
        val run = runIn(BackgroundSharing(sharing))
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        advanceTimeBy(31_000)
        repository.publishResult = { ApiResult.Success(Unit) }
        advanceTimeBy(31_000)

        val (failed, retried) = repository.publishes.drop(1)
        assertEquals(failed.second, retried.second)
        sharing.stopSharing()
        run.await()
    }

    @Test fun consentCoversOnlyTheShareItWasGivenFor() = runTest {
        val sharing = controller().also { it.start() }
        val background = BackgroundSharing(sharing)
        background.requestForActiveShare()
        assertEquals("share-1", background.requestedShareId.value)
        val run = runIn(background)
        runCurrent()
        sharing.stopSharing()
        run.await()

        repository.createResult = {
            ApiResult.Success(ActiveShare("share-2", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        sharing.start("cmd-2")
        assertNull(background.requestedShareId.value)
    }

    @Test fun consentDoesNotSurviveARestartOfTheProcess() = runTest {
        BackgroundSharing(controller().also { it.start() }).requestForActiveShare()

        val restarted = controller()
        assertEquals("share-1", (restarted.restoredState() as LocationSharingState.Active).shareId)
        assertNull(BackgroundSharing(restarted).requestedShareId.value)
    }

    @Test fun withoutALiveShareThereIsNothingToKeepRunning() = runTest {
        val background = BackgroundSharing(controller())
        background.requestForActiveShare()
        assertNull(background.requestedShareId.value)
    }

    @Test fun aFailedServiceStartDropsTheConsentAndSaysSo() = runTest {
        val background = BackgroundSharing(controller().also { it.start() })
        background.requestForActiveShare()

        background.startFailed()

        assertNull(background.requestedShareId.value)
        assertEquals(START_FAILED_MESSAGE, background.notice.value)
        background.clearNotice()
        assertNull(background.notice.value)
    }
}
