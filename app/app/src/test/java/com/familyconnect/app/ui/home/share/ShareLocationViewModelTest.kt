package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.R
import app.cash.turbine.test
import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.FAKE_SHARE_STARTED
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedFamily
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.ui.common.model.UiText
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ShareLocationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)

    private val members = listOf(
        ShareMember("a", "Mom"),
        ShareMember("b", "Dad"),
        ShareMember("c", "Emily Johnson"),
    )

    private class FakeRepository(
        val familyId: String? = "family-1",
        var result: () -> List<ShareMember>,
    ) : ConnectedMembersRepository {
        var calls = 0
        override suspend fun connectedFamily(refresh: Boolean): ConnectedFamily {
            calls++
            delay(10)
            return ConnectedFamily(familyId, result())
        }

        override suspend fun membersOf(familyId: String): List<ShareMember> = connectedFamily().members
    }

    private fun repo(list: List<ShareMember> = members) = FakeRepository { list }

    private val shares = FakeLocationShareRepository()
    private val fixes = FakeLocationFixSource()
    private lateinit var background: BackgroundSharing

    private fun TestScope.newVm(
        savedState: SavedStateHandle = SavedStateHandle(),
        repository: FakeRepository = repo(),
        clock: Clock = this@ShareLocationViewModelTest.clock,
    ): ShareLocationViewModel {
        val controllerScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = LocationSharingController(shares, fixes, clock, MutableStateFlow(SessionState.SignedIn), controllerScope, FakeActiveShareStore(), { "me" })
        background = BackgroundSharing(controller)
        return ShareLocationViewModel(savedState, repository, clock, controller, background)
    }

    private fun TestScope.loadedVm(
        repository: FakeRepository = repo(),
        savedState: SavedStateHandle = SavedStateHandle(),
        clock: Clock = this@ShareLocationViewModelTest.clock,
    ): ShareLocationViewModel {
        val vm = newVm(savedState, repository, clock)
        advanceUntilIdle()
        return vm
    }

    private val ShareLocationViewModel.editing get() = state.value as ShareLocationUiState.Editing


    @Test fun startsLoadingThenEveryoneSelectedWithDefaultDuration() = runTest(dispatcher) {
        val repository = repo()
        val vm = newVm(repository = repository)
        vm.state.test {
            assertEquals(ShareLocationUiState.Loading, awaitItem())
            advanceUntilIdle()
            val editing = awaitItem() as ShareLocationUiState.Editing
            assertEquals(members, editing.members)
            assertEquals(setOf("a", "b", "c"), editing.selectedIds)
            assertEquals(ShareExpiry.After(ShareDuration.M30), editing.expiry)
            assertNull(editing.expiryError)
            assertTrue(editing.everyone)
        }
        assertEquals(1, repository.calls)
    }

    @Test fun unselectingOneMemberLeavesPartialSelection() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("b")
        assertEquals(setOf("a", "c"), vm.editing.selectedIds)
        assertFalse(vm.editing.everyone)
        assertTrue(vm.editing.canStart)
        vm.toggleMember("b")
        assertTrue(vm.editing.everyone)
    }

    @Test fun unknownMemberIdIsIgnored() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("not-in-family")
        assertEquals(setOf("a", "b", "c"), vm.editing.selectedIds)
    }

    @Test fun nobodySelectedCannotStartAndConfirmReturnsNull() = runTest(dispatcher) {
        val vm = loadedVm()
        members.forEach { vm.toggleMember(it.id) }
        assertFalse(vm.editing.canStart)
        assertNull(vm.confirm())
    }

    @Test fun toggleEveryoneSelectsAllFromPartialAndClearsFromAll() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("a")
        vm.toggleEveryone()
        assertTrue(vm.editing.everyone)
        vm.toggleEveryone()
        assertTrue(vm.editing.selectedIds.isEmpty())
    }

    @Test fun editsBeforeLoadingFinishesAreIgnored() = runTest(dispatcher) {
        val vm = newVm()
        vm.toggleMember("a")
        vm.selectDuration(ShareDuration.H1)
        vm.selectExactTime()
        assertNull(vm.confirm())
        advanceUntilIdle()
        assertTrue(vm.editing.everyone)
        assertEquals(ShareExpiry.After(ShareDuration.M30), vm.editing.expiry)
    }

    @Test fun emptyFamilyCannotStart() = runTest(dispatcher) {
        val vm = loadedVm(repo(emptyList()))
        assertTrue(vm.editing.members.isEmpty())
        assertFalse(vm.editing.everyone)
        assertFalse(vm.editing.canStart)
    }

    @Test fun loadFailureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        var fail = true
        val repository = FakeRepository { if (fail) throw IOException("offline") else members }
        val vm = loadedVm(repository)
        assertEquals(UiText(R.string.share_error_load_family), (vm.state.value as ShareLocationUiState.Error).message)
        fail = false
        vm.retry()
        advanceUntilIdle()
        assertTrue(vm.editing.everyone)
    }

    @Test fun retryIsIgnoredWhenNotInError() = runTest(dispatcher) {
        val repository = repo()
        val vm = loadedVm(repository)
        vm.retry()
        advanceUntilIdle()
        assertEquals(1, repository.calls)
    }


    @Test fun quickDurationExpiresThatLongFromNow() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectDuration(ShareDuration.H1)
        assertEquals(ShareExpiry.After(ShareDuration.H1), vm.editing.expiry)
        assertEquals(now.plusSeconds(3600), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeStartsFromCurrentQuickChoiceRoundedToTheMinute() = runTest(dispatcher) {
        val clock = Clock.fixed(Instant.parse("2026-11-28T10:00:42Z"), ZoneOffset.UTC)
        val vm = loadedVm(clock = clock)
        vm.selectDuration(ShareDuration.M15)
        vm.selectExactTime()
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 10, 15, 0)), vm.editing.expiry)
        assertNull(vm.editing.expiryError)
    }

    @Test fun selectingExactTimeAgainKeepsThePickedValue() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(18, 45, 30))
        vm.selectExactTime()
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 18, 45, 30)), vm.editing.expiry)
    }

    @Test fun exactDateAndTimeIncludingSecondsBecomeTheExpiry() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactDate(LocalDate.of(2026, 11, 30))
        vm.setExactTime(LocalTime.of(7, 5, 9, 999_000_000))
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 30, 7, 5, 9)), vm.editing.expiry)
        assertEquals(Instant.parse("2026-11-30T07:05:09Z"), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeUsesTheDeviceTimeZone() = runTest(dispatcher) {
        val clock = Clock.fixed(now, ZoneId.of("Asia/Ho_Chi_Minh"))
        val vm = loadedVm(clock = clock)
        vm.selectExactTime()
        vm.setExactDate(LocalDate.of(2026, 11, 28))
        vm.setExactTime(LocalTime.of(20, 0, 0))
        assertEquals(Instant.parse("2026-11-28T13:00:00Z"), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeInThePastShowsErrorAndBlocksStart() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(9, 0, 0))
        assertEquals(UiText(R.string.share_error_pick_time), vm.editing.expiryError)
        assertFalse(vm.editing.canStart)
        assertNull(vm.confirm())
    }

    @Test fun exactTimeLessThanOneMinuteAheadIsRejected() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(10, 0, 59))
        assertEquals(UiText(R.string.share_error_pick_time), vm.editing.expiryError)
        vm.setExactTime(LocalTime.of(10, 1, 0))
        assertNull(vm.editing.expiryError)
        assertTrue(vm.editing.canStart)
    }

    @Test fun switchingBackToQuickDurationClearsTheError() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(9, 0, 0))
        vm.selectDuration(ShareDuration.M15)
        assertNull(vm.editing.expiryError)
        assertTrue(vm.editing.canStart)
    }

    @Test fun confirmRechecksExactTimeThatHasSincePassed() = runTest(dispatcher) {
        var current = now
        val movingClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: ZoneId?) = this
            override fun instant() = current
        }
        val vm = loadedVm(clock = movingClock)
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(10, 5, 0))
        assertTrue(vm.editing.canStart)
        current = Instant.parse("2026-11-28T10:06:00Z")
        assertNull(vm.confirm())
        assertEquals(UiText(R.string.share_error_pick_time), vm.editing.expiryError)
    }


    @Test fun confirmWithEveryoneOmitsRecipients() = runTest(dispatcher) {
        val vm = loadedVm()
        val request = vm.confirm()!!
        assertTrue(request.everyone)
        assertTrue(request.recipientIds.isEmpty())
        assertEquals(now.plusSeconds(30 * 60), request.expiresAt)
    }

    @Test fun confirmWithSomeMembersListsThemInFamilyOrder() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleEveryone()
        vm.toggleMember("c")
        vm.toggleMember("a")
        val request = vm.confirm()!!
        assertFalse(request.everyone)
        assertEquals(listOf("a", "c"), request.recipientIds)
    }

    @Test fun recreatedViewModelRestoresRecipientsAndQuickDuration() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.toggleMember("b")
        first.selectDuration(ShareDuration.M15)

        val restored = loadedVm(savedState = savedState)
        assertEquals(setOf("a", "c"), restored.editing.selectedIds)
        assertEquals(ShareExpiry.After(ShareDuration.M15), restored.editing.expiry)
    }

    @Test fun recreatedViewModelRestoresExactTime() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.selectExactTime()
        first.setExactTime(LocalTime.of(18, 45, 30))

        val restored = loadedVm(savedState = savedState)
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 18, 45, 30)), restored.editing.expiry)
    }

    @Test fun restoredSelectionDropsMembersNoLongerConnected() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.toggleMember("b")

        val restored = loadedVm(repo(members.filter { it.id != "c" }), savedState)
        assertEquals(setOf("a"), restored.editing.selectedIds)
    }

    @Test fun withoutFamilyExplainsWhySharingIsUnavailable() = runTest(dispatcher) {
        val vm = loadedVm(FakeRepository(familyId = null) { members })
        assertEquals(
            ShareLocationUiState.Error(UiText(R.string.share_no_family)),
            vm.state.value,
        )
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertTrue(shares.creates.isEmpty())
    }

    @Test fun startCreatesShareForTheFamilyAndReportsStarted() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        assertTrue(vm.editing.isStarting)
        advanceUntilIdle()
        assertEquals("family-1", shares.creates.single().familyId)
        assertNull(shares.creates.single().recipients)
        assertEquals(1, shares.publishes.size)
        assertEquals(UiText(R.string.share_started_toast), vm.started.value?.toast)
        assertFalse(vm.editing.isStarting)
        assertNull(vm.editing.startError)
    }

    @Test fun publishErrorStartsWithoutToastSoHomeWarningIsTheOnlyOne() = runTest(dispatcher) {
        shares.publishResult = { ApiResult.Failure(ApiError.Network) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(ShareStarted(toast = null), vm.started.value)
        assertNull(vm.editing.startError)
    }

    @Test fun doubleTapStartsOnlyOnce() = runTest(dispatcher) {
        fixes.fix = { delay(100); LocationFix(10.0, 106.0, 5f) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(1, fixes.calls)
        assertEquals(1, shares.creates.size)
    }

    @Test fun retryAfterNetworkFailureReusesCommandId() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Network) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(UiText(R.string.share_error_network), vm.editing.startError)
        assertFalse(vm.editing.isStarting)
        assertNull(vm.started.value)

        shares.createResult = { ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES)) }
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(2, shares.creates.size)
        assertEquals(shares.creates[0].commandId, shares.creates[1].commandId)
        assertNotNull(vm.started.value)
    }

    @Test fun editingAfterFailureUsesNewCommandId() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Validation("Invalid expiry")) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        vm.toggleMember("b")
        assertNull(vm.editing.startError)
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(listOf("a", "c"), shares.creates[1].recipients)
        assertNotEquals(shares.creates[0].commandId, shares.creates[1].commandId)
    }

    @Test fun startValidationDoesNotExposeServerText() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Validation("server detail")) }
        val vm = loadedVm()

        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()

        assertEquals(UiText(R.string.share_error_validation), vm.editing.startError)
    }

    @Test fun editingAfterUncertainNetworkFailureReconcilesOldCommandBeforeNewOne() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Network) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        vm.toggleMember("b")
        assertNull(vm.editing.startError)

        var call = 0
        shares.createResult = {
            call++
            if (call == 1) ApiResult.Success(ActiveShare("share-old", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
            else ApiResult.Success(ActiveShare("share-new", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES))
        }
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(3, shares.creates.size)
        assertEquals(shares.creates[0].commandId, shares.creates[1].commandId)
        assertEquals("share-old", shares.stops.first())
        assertEquals(listOf("a", "c"), shares.creates[2].recipients)
        assertNotEquals(shares.creates[0].commandId, shares.creates[2].commandId)
    }

    @Test fun permissionDeniedShowsErrorWithoutGpsOrApi() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.start(hasPermission = false, precise = false)
        advanceUntilIdle()
        assertEquals(UiText(R.string.share_error_location_permission), vm.editing.startError)
        assertEquals(0, fixes.calls)
        assertTrue(shares.creates.isEmpty())
    }

    @Test fun gpsTimeoutShowsErrorAndCreatesNoShare() = runTest(dispatcher) {
        fixes.fix = { awaitCancellation() }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(UiText(R.string.share_error_location_timeout), vm.editing.startError)
        assertTrue(shares.creates.isEmpty())
        assertNull(vm.started.value)
    }

    @Test fun gpsFailureShowsTheGenericLocationWarningInsteadOfExceptionText() = runTest(dispatcher) {
        fixes.fix = { throw IllegalStateException("private location source detail") }
        val vm = loadedVm()

        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()

        assertEquals(UiText(R.string.warning_location_unavailable), vm.editing.startError)
        assertTrue(shares.creates.isEmpty())
    }

    @Test fun sharingStaysForegroundOnlyUnlessTheUserAsksForMore() = runTest(dispatcher) {
        val vm = loadedVm()
        assertFalse(vm.editing.keepInBackground)
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(UiText(R.string.share_started_toast), vm.started.value?.toast)
        assertNull(background.requestedShareId.value)
    }

    @Test fun keepingItInTheBackgroundIsRequestedForTheStartedShare() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.setKeepInBackground(true)
        vm.start(hasPermission = true, precise = true)
        assertNull(background.requestedShareId.value)
        advanceUntilIdle()
        assertEquals("share-1", background.requestedShareId.value)
    }

    @Test fun aFailedStartRequestsNothingInTheBackground() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Network) }
        val vm = loadedVm()
        vm.setKeepInBackground(true)
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertNull(background.requestedShareId.value)
    }

    @Test fun switchingBackgroundSharingKeepsTheCommandIdOfARetry() = runTest(dispatcher) {
        shares.createResult = { ApiResult.Failure(ApiError.Network) }
        val vm = loadedVm()
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        vm.setKeepInBackground(true)
        vm.start(hasPermission = true, precise = true)
        advanceUntilIdle()
        assertEquals(1, shares.creates.map { it.commandId }.distinct().size)
        assertEquals(2, shares.creates.size)
    }

    @Test fun withoutNotificationsTheSwitchGoesOffAndNothingStarts() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.setKeepInBackground(true)
        vm.notificationsUnavailable()
        advanceUntilIdle()
        assertFalse(vm.editing.keepInBackground)
        assertEquals(UiText(R.string.share_notifications_needed), vm.editing.startError)
        assertTrue(shares.creates.isEmpty())
    }

    @Test fun recreatedViewModelRestoresTheBackgroundChoice() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        loadedVm(savedState = saved).setKeepInBackground(true)
        assertTrue(loadedVm(savedState = saved).editing.keepInBackground)
    }
}
