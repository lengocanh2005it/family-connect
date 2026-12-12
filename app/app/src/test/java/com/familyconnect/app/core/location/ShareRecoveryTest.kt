package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.OwnShareStatus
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareRecoveryTest {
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

    private fun TestScope.controller() =
        LocationSharingController(repository, fixes, clock, session, backgroundScope, store, { userId }, newId = { "sample-${++ids}" })

    private suspend fun LocationSharingController.startEveryone() = startSharing(everyone, "cmd-1", hasPermission = true, precise = true)

    private val LocationSharingController.active get() = state.value as LocationSharingState.Active

    private fun serverSays(status: String, shareId: String = "share-1", expiresAt: Instant = FAKE_SHARE_EXPIRES, serverTime: Instant = now) {
        repository.ownShareResult = { _, _, _ -> ApiResult.Success(OwnShareStatus(shareId, status, expiresAt, serverTime)) }
    }

    @Test fun revokedPermissionStopsTheShareAtOnceWithoutCollecting() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertEquals(1, fixes.calls)

        assertEquals(PublishResult.PermissionLost, controller.publishUpdateIfDue(hasPermission = false, precise = false))

        assertEquals(1, fixes.calls)
        assertEquals(1, repository.publishes.size)
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
    }

    @Test fun revokedPermissionDoesNotWaitForTheNextInterval() = runTest {
        val controller = controller()
        controller.startEveryone()
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(PublishResult.PermissionLost, controller.publishUpdateIfDue(hasPermission = false, precise = false))
    }

    @Test fun revokedPermissionNeverSendsASampleCapturedBeforeTheRevoke() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        controller.startEveryone()
        assertTrue(controller.active.pendingSample != null)
        repository.publishResult = { ApiResult.Success(Unit) }

        assertEquals(PublishResult.PermissionLost, controller.publishUpdateIfDue(hasPermission = false, precise = false))

        assertEquals(1, repository.publishes.size)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun directRetryWithRevokedPermissionDiscardsThePendingSample() = runTest {
        repository.publishResult = { ApiResult.Failure(ApiError.Network) }
        val controller = controller()
        controller.startEveryone()
        assertTrue(controller.active.pendingSample != null)
        repository.publishResult = { ApiResult.Success(Unit) }

        assertEquals(PublishResult.PermissionLost, controller.publishUpdate(hasPermission = false, precise = false))

        assertEquals(1, fixes.calls)
        assertEquals(1, repository.publishes.size)
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
    }

    @Test fun permissionRevokedDuringTheFixStopsTheShare() = runTest {
        val controller = controller()
        controller.startEveryone()
        fixes.fix = { throw SecurityException("Permission revoked") }

        assertEquals(PublishResult.PermissionLost, controller.publishUpdate(hasPermission = true, precise = true))

        assertEquals(1, repository.publishes.size)
        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun revokedPermissionWhileOfflineKeepsTheStopAndFinishesItAfterRestart() = runTest {
        val controller = controller()
        controller.startEveryone()
        repository.stopResult = { ApiResult.Failure(ApiError.Network) }

        assertTrue(controller.publishUpdateIfDue(hasPermission = false, precise = false) is PublishResult.Failed)
        assertTrue(controller.active.stopPending)
        assertTrue(store.read(userId)!!.stopPending)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(1, repository.publishes.size)

        repository.stopResult = { ApiResult.Success(Unit) }
        val restarted = controller()
        runCurrent()
        assertEquals(LocationSharingState.Inactive, restarted.state.value)
        assertEquals(listOf("share-1", "share-1"), repository.stops)
        assertNull(store.read(userId))
    }

    @Test fun grantingThePermissionAgainDoesNotRestartTheShare() = runTest {
        val controller = controller()
        controller.startEveryone()
        controller.publishUpdateIfDue(hasPermission = false, precise = false)

        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(1, repository.creates.size)
        assertEquals(1, repository.publishes.size)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun restoredShareStoppedOnTheServerStaysOff() = runTest {
        controller().startEveryone()
        serverSays("STOPPED")

        val reopened = controller()
        runCurrent()

        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertNull(store.read(userId))
        assertEquals(listOf(Triple("family-1", userId, "share-1")), repository.ownShareCalls)
        assertTrue(repository.stops.isEmpty())
        assertEquals(1, repository.publishes.size)
        assertEquals(ENDED_ELSEWHERE_MESSAGE, reopened.restoreNotice.value)
        reopened.clearRestoreNotice()
        assertNull(reopened.restoreNotice.value)
    }

    @Test fun restoredShareExpiredOnTheServerStaysOffEvenIfThePhoneClockSaysActive() = runTest {
        controller().startEveryone()
        serverSays("EXPIRED")

        val reopened = controller()
        runCurrent()

        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertNull(reopened.publishUpdateIfDue(hasPermission = true, precise = true))
        assertEquals(1, repository.publishes.size)
    }

    @Test fun restoredShareTheServerNoLongerListsIsStopped() = runTest {
        controller().startEveryone()
        repository.ownShareResult = { _, _, _ -> ApiResult.Success(null) }

        val reopened = controller()
        runCurrent()

        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertEquals(ENDED_ELSEWHERE_MESSAGE, reopened.restoreNotice.value)
    }

    @Test fun anotherActiveShareOnTheServerIsNeitherAdoptedNorStopped() = runTest {
        controller().startEveryone()
        serverSays("ACTIVE", shareId = "share-from-other-device")

        val reopened = controller()
        runCurrent()

        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertEquals(1, repository.creates.size)
    }

    @Test fun restoredShareStillActiveKeepsRunningAndTakesTheServerExpiry() = runTest {
        controller().startEveryone()
        serverSays("ACTIVE", expiresAt = Instant.parse("2026-11-28T10:25:00Z"), serverTime = now.plus(Duration.ofMinutes(5)))

        val reopened = controller()
        runCurrent()

        assertEquals("share-1", reopened.active.shareId)
        assertEquals(Instant.parse("2026-11-28T10:20:00Z"), reopened.active.expiresAt)
        assertEquals(Instant.parse("2026-11-28T10:20:00Z"), store.read(userId)!!.expiresAt)
        assertTrue(repository.stops.isEmpty())
        assertNull(reopened.restoreNotice.value)
    }

    @Test fun laterServerExpiryNeverExtendsTheLocalShare() = runTest {
        controller().startEveryone()
        serverSays("ACTIVE", expiresAt = FAKE_SHARE_EXPIRES.plus(Duration.ofHours(1)))

        val reopened = controller()
        runCurrent()

        assertEquals(FAKE_SHARE_EXPIRES, reopened.active.expiresAt)
    }

    @Test fun unreachableServerKeepsTheRestoredShareAndGoneEndsItLater() = runTest {
        controller().startEveryone()

        val reopened = controller()
        runCurrent()
        assertEquals("share-1", reopened.active.shareId)
        assertTrue(repository.stops.isEmpty())

        repository.publishResult = { ApiResult.Failure(ApiError.Unexpected(410, "SHARE_EXPIRED")) }
        assertEquals(PublishResult.ShareEnded, reopened.publishUpdate(hasPermission = true, precise = true))
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertNull(store.read(userId))
    }

    @Test fun noLongerAFamilyMemberStopsTheRestoredShare() = runTest {
        controller().startEveryone()
        repository.ownShareResult = { _, _, _ -> ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        repository.stopResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }

        val reopened = controller()
        runCurrent()

        assertEquals(listOf("share-1"), repository.stops)
        assertEquals(LocationSharingState.Inactive, reopened.state.value)
    }

    @Test fun oldAccountReconciliationDoesNotNotifyTheNewAccount() = runTest {
        controller().startEveryone()
        repository.ownShareResult = { _, _, _ -> ApiResult.Success(null) }
        val stopped = CompletableDeferred<ApiResult<Unit>>()
        repository.stopResult = { stopped.await() }
        val reopened = controller()
        runCurrent()
        assertTrue(reopened.state.value is LocationSharingState.Stopping)

        session.value = SessionState.SignedOut
        runCurrent()
        userId = "account-b"
        session.value = SessionState.SignedIn
        runCurrent()
        stopped.complete(ApiResult.Success(Unit))
        runCurrent()

        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertNull(reopened.restoreNotice.value)
    }

    @Test fun signingInAgainOnThisDeviceReconcilesTheSavedShare() = runTest {
        val controller = controller()
        runCurrent()
        controller.startEveryone()
        session.value = SessionState.SignedOut
        runCurrent()
        serverSays("STOPPED")

        session.value = SessionState.SignedIn
        runCurrent()

        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(store.read(userId))
        assertEquals(1, repository.publishes.size)
    }

    @Test fun signingInOnANewDeviceNeverTurnsAnOldShareBackOn() = runTest {
        serverSays("ACTIVE", shareId = "share-on-old-device")

        val controller = controller()
        runCurrent()

        assertEquals(LocationSharingState.Inactive, controller.state.value)
        assertNull(controller.publishUpdateIfDue(hasPermission = true, precise = true))
        assertTrue(repository.ownShareCalls.isEmpty())
        assertTrue(repository.publishes.isEmpty())
        assertTrue(repository.stops.isEmpty())
        assertEquals(0, fixes.calls)
    }

    @Test fun shareExpiredWhileTheAppWasDeadIsStoppedOnReopenWithoutSending() = runTest {
        controller().startEveryone()
        now = FAKE_SHARE_EXPIRES.plus(Duration.ofMinutes(10))

        val reopened = controller()
        runCurrent()

        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertEquals(1, repository.publishes.size)
        assertTrue(repository.ownShareCalls.isEmpty())
    }

    @Test fun reconciledExpiryStillEndsTheShareOnTime() = runTest {
        controller().startEveryone()
        serverSays("ACTIVE", expiresAt = Instant.parse("2026-11-28T10:05:00Z"))
        val reopened = controller()
        runCurrent()
        assertEquals(Instant.parse("2026-11-28T10:05:00Z"), reopened.active.expiresAt)

        now = Instant.parse("2026-11-28T10:05:00Z")
        advanceTimeBy(5 * 60_000L + 1)

        assertEquals(LocationSharingState.Inactive, reopened.state.value)
        assertEquals(listOf("share-1"), repository.stops)
    }
}
