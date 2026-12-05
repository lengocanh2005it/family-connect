package com.familyconnect.app.core.location

import app.cash.turbine.test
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocationSharingControllerTest {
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
    private var userId = "account-a"
    private var ids = 0

    private val everyone = ShareRequest("family-1", FAKE_SHARE_EXPIRES, emptyList(), everyone = true)
    private val some = ShareRequest("family-1", FAKE_SHARE_EXPIRES, listOf("u2", "u3"), everyone = false)

    private fun TestScope.controller() =
        LocationSharingController(repository, fixes, clock, session, backgroundScope, store, { userId }, newId = { "sample-${++ids}" })

    private suspend fun LocationSharingController.startEveryone() = startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

    private val LocationSharingController.active get() = state.value as LocationSharingState.Active

    @Test fun happyPathCreatesShareAndPublishesFirstSample() = runTest {
        val controller = controller()
        controller.state.test {
            assertEquals(LocationSharingState.Inactive, awaitItem())
            assertEquals(StartShareResult.Started, controller.startEveryone())
            val active = expectMostRecentItem() as LocationSharingState.Active
            assertEquals("share-1", active.shareId)
            assertEquals(1, active.lastSeq)
            assertEquals(now, active.lastSentAt)
            assertNull(active.pendingSample)
        }
        assertEquals(CreateCall("family-1", FAKE_SHARE_EXPIRES, "cmd-1", null), repository.creates.single())
        val (shareId, sample) = repository.publishes.single()
        assertEquals("share-1", shareId)
        assertEquals("sample-1", sample.sampleId)
        assertEquals(1, sample.seq)
        assertEquals(now, sample.capturedAt)
        assertEquals(12.5, sample.accuracy, 0.0)
        assertEquals(10.0, sample.lat, 0.0)
    }

    @Test fun recipientsAreSentOnlyWhenNotEveryone() = runTest {
        controller().startSharing(some, "cmd-1", hasPermission = true, precise = false)
        assertEquals(listOf("u2", "u3"), repository.creates.single().recipients)
    }

    @Test fun permissionDeniedTouchesNeitherGpsNorApi() = runTest {
        val controller = controller()
        assertEquals(StartShareResult.PermissionDenied, controller.startSharing(everyone, "cmd-1", hasPermission = false, precise = false))
        assertEquals(0, fixes.calls)
        assertTrue(repository.creates.isEmpty())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun gpsTimeoutCreatesNoShare() = runTest {
        fixes.fix = { awaitCancellation() }
        val controller = controller()
        assertEquals(StartShareResult.Timeout, controller.startEveryone())
        assertTrue(repository.creates.isEmpty())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun networkErrorOnCreateGoesInactiveAndRetryReusesCommandId() = runTest {
        repository.createResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        assertEquals(StartShareResult.Failed(ApiError.Network), controller.startEveryone())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        repository.createResult = { ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        assertEquals(StartShareResult.Started, controller.startEveryone())
        assertEquals(listOf("cmd-1", "cmd-1"), repository.creates.map { it.commandId })
    }

    @Test fun reusedCommandIdReturningStoppedShareEndsCleanly() = runTest {
        repository.createResult = { ApiResult.Success(ActiveShare("share-1", "family-1", "STOPPED", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        val controller = controller()
        assertEquals(StartShareResult.ShareEnded, controller.startEveryone())
        assertTrue(repository.publishes.isEmpty())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun networkErrorOnFirstPublishKeepsShareActiveAndRetryResendsSameSample() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        assertEquals(StartShareResult.StartedWithPublishError, controller.startEveryone())
        val pending = controller.active.pendingSample!!
        assertEquals(0, controller.active.lastSeq)
        assertTrue(controller.active.warningMessage != null)

        repository.publishResult = { ApiResult.Success(Unit) }
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        val retried = repository.publishes.last().second
        assertEquals(pending.sampleId, retried.sampleId)
        assertEquals(1, retried.seq)
        assertEquals(1, fixes.calls)
        assertEquals(1, controller.active.lastSeq)
        assertNull(controller.active.pendingSample)
        assertNull(controller.active.warningMessage)
    }

    @Test fun nextSampleIncrementsSeqWithNewSampleId() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        val (first, second) = repository.publishes.map { it.second }
        assertEquals(1, first.seq)
        assertEquals(2, second.seq)
        assertNotEquals(first.sampleId, second.sampleId)
        assertEquals(2, controller.active.lastSeq)
    }

    @Test fun goneOnPublishEndsTheShare() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, "GONE")) }
        assertEquals(PublishResult.ShareEnded, controller.publishUpdate(hasPermission = true, precise = true))
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun goneOnFirstPublishEndsTheStart() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, "GONE")) }
        val controller = controller()
        assertEquals(StartShareResult.ShareEnded, controller.startEveryone())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun stopCallsApiAndGoesInactive() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { delay(1); ApiResult.Success(Unit) }
        val result = async { controller.stopSharing() }
        runCurrent()
        assertEquals(LocationSharingState.Stopping("share-1", FAKE_SHARE_EXPIRES), controller.state.value)
        assertEquals(StopShareResult.Busy, controller.stopSharing())
        assertEquals(StopShareResult.Stopped, result.await())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertEquals(listOf("share-1"), repository.stops)
    }

    @Test fun stopTreatsNotFoundAsStopped() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun stopNetworkErrorStaysActiveAndCanRetry() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StopShareResult.Failed(ApiError.Network), controller.stopSharing())
        assertEquals("share-1", controller.active.shareId)
        assertTrue(controller.active.warningMessage != null)

        repository.stopResult = { ApiResult.Success(Unit) }
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(listOf("share-1", "share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun secondStartWhileActiveIsRejected() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertEquals(StartShareResult.AlreadyInProgress, controller.startEveryone())
        assertEquals(1, repository.creates.size)
    }

    @Test fun signOutClearsActiveShare() = runTest {
        val controller = controller()
        runCurrent()
        controller.startEveryone()
        session.value = SessionState.SignedOut
        runCurrent()
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun shareGoesInactiveAtExpiry() = runTest {
        val controller = controller()
        controller.startEveryone()
        advanceTimeBy(29 * 60_000L)
        assertTrue(controller.state.value is LocationSharingState.Active)
        advanceTimeBy(60_000L + 1)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun reopeningRestoresStopWithoutSendingAndStopClearsTheRecord() = runTest {
        controller().startEveryone()
        val reopened = controller()
        runCurrent()
        assertEquals("share-1", reopened.active.shareId)
        assertEquals(1, fixes.calls)
        assertEquals(1, repository.publishes.size)
        assertEquals(StopShareResult.Stopped, reopened.stopSharing())
        assertNull(store.read(userId))
        val afterStop = controller()
        runCurrent()
        assertEquals(LocationSharingState.Inactive, afterStop.state.value)
    }

    @Test fun expiredRecordIsDiscardedOnReopening() = runTest {
        controller().startEveryone()
        now = FAKE_SHARE_EXPIRES
        val reopened = controller()
        runCurrent()
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertNull(store.read(userId))
    }

    @Test fun anotherAccountCannotRestoreOrStopTheFirstAccountsShare() = runTest {
        val controller = controller()
        controller.startEveryone()
        session.value = SessionState.SignedOut
        runCurrent()
        userId = "account-b"
        session.value = SessionState.SignedIn
        runCurrent()
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        controller.stopSharing()
        assertTrue(repository.stops.isEmpty())
        assertEquals("share-1", store.read("account-a")?.shareId)
    }

    @Test fun lateCreateFailureFromSignedOutAccountDoesNotCancelAnotherStart() = runTest {
        val controller = controller()
        val first = CompletableDeferred<ApiResult<ActiveShare>>()
        val second = CompletableDeferred<ApiResult<ActiveShare>>()
        repository.createResult = { first.await() }
        val oldStart = async { controller.startEveryone() }
        runCurrent()
        session.value = SessionState.SignedOut
        runCurrent()
        userId = "account-b"
        session.value = SessionState.SignedIn
        repository.createResult = { second.await() }
        val newStart = async { controller.startEveryone() }
        runCurrent()
        first.complete(ApiResult.Failure(ApiError.Network))
        assertEquals(StartShareResult.ShareEnded, oldStart.await())
        second.complete(ApiResult.Success(ActiveShare("share-b", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)))
        assertEquals(StartShareResult.Started, newStart.await())
        assertEquals("share-b", controller.active.shareId)
    }

    @Test fun reopeningAfterFailedPublishRetainsRetryUntilTheSameSampleIsSent() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val first = controller()
        first.startEveryone()
        val sample = first.active.pendingSample!!
        val reopened = controller()
        runCurrent()
        assertEquals(sample, reopened.active.pendingSample)
        assertEquals(1, repository.publishes.size)
        assertTrue(reopened.publishUpdate(false, false) is PublishResult.Failed)
        assertEquals(sample, reopened.active.pendingSample)
        repository.publishResult = { ApiResult.Success(Unit) }
        assertEquals(PublishResult.Sent, reopened.publishUpdate(false, false))
        assertNull(reopened.active.pendingSample)
        assertEquals(listOf(sample, sample, sample), repository.publishes.map { it.second })
        assertEquals(1, fixes.calls)
    }

    @Test fun missingAccuracyRequiresANewFixBeforeCreatingOrUpdating() = runTest {
        val controller = controller()
        fixes.fix = { LocationFix(10.0, 106.0, null) }
        assertTrue(controller.startEveryone() is StartShareResult.LocationUnavailable)
        assertTrue(repository.creates.isEmpty())
        fixes.fix = { LocationFix(10.0, 106.0, 8f) }
        assertEquals(StartShareResult.Started, controller.startEveryone())
        fixes.fix = { LocationFix(10.0, 106.0, null) }
        assertTrue(controller.publishUpdate(true, true) is PublishResult.Failed)
        assertEquals(1, repository.publishes.size)
        assertEquals(1, controller.active.lastSeq)
    }

    @Test fun periodicFixFailureWarnsTheSenderUntilTheNextSend() = runTest {
        val controller = controller()
        controller.startEveryone()
        fixes.fix = { awaitCancellation() }
        assertTrue(controller.publishUpdate(hasPermission = true, precise = true) is PublishResult.Failed)
        assertEquals(PublishErrorKind.LocationUnavailable, controller.active.publishError)
        assertEquals("Location request timed out. Try again outdoors.", controller.active.warningMessage)
        assertEquals(controller.active, store.read(userId))

        fixes.fix = { LocationFix(10.0, 106.0, 8f) }
        assertEquals(PublishResult.Sent, controller.publishUpdate(hasPermission = true, precise = true))
        assertNull(controller.active.publishError)
        assertNull(controller.active.warningMessage)
    }

    @Test fun failedStopPersistsPendingRevokeSuppressesUploadsAndRetriesOnReopen() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val first = controller()
        first.startEveryone()
        assertTrue(first.active.pendingSample != null)

        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StopShareResult.Failed(ApiError.Network), first.stopSharing())
        assertTrue(first.active.stopPending)
        assertNull(first.active.pendingSample)
        assertEquals(PublishResult.ShareEnded, first.publishUpdate(hasPermission = true, precise = true))
        assertEquals(1, repository.publishes.size)

        repository.stopResult = { ApiResult.Success(Unit) }
        val reopened = controller()
        runCurrent()
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertEquals(listOf("share-1", "share-1"), repository.stops)
        assertNull(store.read(userId))
    }

    @Test fun expiryConfirmsStopOnServerAndKeepsStopWhenOffline() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        advanceTimeBy(30 * 60_000L + 1)
        assertTrue(controller.active.stopPending)
        assertEquals(listOf("share-1"), repository.stops)

        repository.stopResult = { ApiResult.Success(Unit) }
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun uncertainCreatePersistsCommandIdAcrossReopen() = runTest {
        repository.createResult = { ApiResult.Failure(ApiError.Network) }
        val first = controller()
        assertEquals(StartShareResult.Failed(ApiError.Network), first.startSharing(everyone, "cmd-original", hasPermission = true, precise = true))

        repository.createResult = { ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        val reopened = controller()
        assertEquals(StartShareResult.Started, reopened.startSharing(everyone, "cmd-original", hasPermission = true, precise = true))
        assertEquals(listOf("cmd-original", "cmd-original"), repository.creates.map { it.commandId })
        assertTrue(repository.stops.isEmpty())
        assertNull(store.readPendingCreate(userId))
    }

    @Test fun replayedCreateKeepsTheOriginalExpiryInsteadOfRestartingTheCountdown() = runTest {
        repository.createResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        controller.startEveryone()

        now = now.plusSeconds(10 * 60)
        repository.createResult = { ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        assertEquals(StartShareResult.Started, controller.startEveryone())
        assertEquals(FAKE_SHARE_EXPIRES, controller.active.expiresAt)
    }

    @Test fun cancelWhileCreatingStopsTheCreatedShareWithoutPublishing() = runTest {
        val created = CompletableDeferred<ApiResult<ActiveShare>>()
        repository.createResult = { created.await() }
        val controller = controller()
        val start = async { controller.startEveryone() }
        runCurrent()
        assertTrue(controller.state.value is LocationSharingState.Starting)

        controller.cancelStart()
        created.complete(ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)))

        assertEquals(StartShareResult.ShareEnded, start.await())
        assertTrue(repository.publishes.isEmpty())
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
        assertNull(store.readPendingCreate(userId))
    }

    @Test fun cancelWhileAcquiringFixCreatesNoShare() = runTest {
        val fix = CompletableDeferred<LocationFix>()
        fixes.fix = { fix.await() }
        val controller = controller()
        val start = async { controller.startEveryone() }
        runCurrent()

        controller.cancelStart()
        fix.complete(LocationFix(10.0, 106.0, 12.5f))

        assertEquals(StartShareResult.ShareEnded, start.await())
        assertTrue(repository.creates.isEmpty())
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun stopWhileAnUpdateWaitsForItsFixDropsTheUnsentSample() = runTest {
        val controller = controller()
        controller.startEveryone()
        val fix = CompletableDeferred<LocationFix>()
        fixes.fix = { fix.await() }
        now = now.plusSeconds(60)
        val update = async { controller.publishUpdate(hasPermission = true, precise = true) }
        runCurrent()
        val stop = async { controller.stopSharing() }
        runCurrent()

        fix.complete(LocationFix(10.0, 106.0, 12.5f))

        assertEquals(PublishResult.Busy, update.await())
        assertEquals(StopShareResult.Stopped, stop.await())
        assertEquals(1, repository.publishes.size)
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun foregroundUpdatesAreThrottledToTheRefreshInterval() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))

        now = now.plusSeconds(30)
        assertEquals(PublishResult.Sent, controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(2, repository.publishes.size)
    }

    @Test fun editedExpiryAfterUncertainCreateStopsTheOldShareAndUsesTheNewExpiry() = runTest {
        repository.createResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        assertEquals(StartShareResult.Failed(ApiError.Network), controller.startSharing(everyone, "cmd-30m", hasPermission = true, precise = true))

        repository.createResult = { ApiResult.Success(ActiveShare("share-old", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        val longer = everyone.copy(expiresAt = FAKE_SHARE_EXPIRES.plusSeconds(3 * 3600))
        controller.startSharing(longer, "cmd-4h", hasPermission = true, precise = true)

        assertEquals(listOf("cmd-30m", "cmd-30m", "cmd-4h"), repository.creates.map { it.commandId })
        assertEquals(longer.expiresAt, repository.creates.last().expiry)
        assertEquals(listOf("share-old"), repository.stops)
    }

    @Test fun failedStopIsRetriedInTheBackgroundUntilItSucceeds() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        assertEquals(StopShareResult.Failed(ApiError.Network), controller.stopSharing())
        assertTrue(controller.active.stopPending)

        repository.stopResult = { ApiResult.Success(Unit) }
        advanceTimeBy(30_000L + 1)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertEquals(listOf("share-1", "share-1"), repository.stops)
    }

    @Test fun backgroundStopRetriesAreCapped() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }
        controller.stopSharing()
        advanceTimeBy(24 * 3600_000L)
        assertTrue(controller.active.stopPending)
        assertEquals(6, repository.stops.size)
    }

    @Test fun unreadableTokenWhileSignedInKeepsTheActiveShare() = runTest {
        val tokenUser = MutableStateFlow<String?>("account-a")
        val controller = LocationSharingController(
            repository, fixes, clock, session, backgroundScope, store, { tokenUser.value }, newId = { "sample-${++ids}" },
        )
        runCurrent()
        controller.startEveryone()
        tokenUser.value = null
        assertEquals(StopShareResult.Stopped, controller.stopSharing())
        assertEquals(listOf("share-1"), repository.stops)
    }

    @Test fun restoreFailureSurfacesStateAndRetryRecovers() = runTest {
        controller().startEveryone()
        store.failRead = true
        val reopened = controller()
        runCurrent()
        assertEquals(LocationSharingState.RestoreFailed, reopened.state.value)

        store.failRead = false
        reopened.retryRestore()
        assertEquals("share-1", reopened.active.shareId)
    }

    @Test fun permanentPublishErrorClearsPendingSampleAndSurfacesUpdateRequired() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.AppUpdateRequired) }
        val controller = controller()
        assertEquals(StartShareResult.StartedWithPublishError, controller.startEveryone())
        assertEquals(PublishErrorKind.UpdateRequired, controller.active.publishError)
        assertNull(controller.active.pendingSample)
        assertTrue(controller.active.warningMessage!!.contains("Update", ignoreCase = true))
    }
}
