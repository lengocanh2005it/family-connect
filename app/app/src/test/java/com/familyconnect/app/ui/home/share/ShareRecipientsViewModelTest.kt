package com.familyconnect.app.ui.home.share

import com.familyconnect.app.R
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.location.ActiveShare
import com.familyconnect.app.core.location.FAKE_SHARE_EXPIRES
import com.familyconnect.app.core.location.FAKE_SHARE_STARTED
import com.familyconnect.app.core.location.FakeActiveShareStore
import com.familyconnect.app.core.location.FakeLocationFixSource
import com.familyconnect.app.core.location.FakeLocationShareRepository
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.UpdateCall
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedFamily
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.ui.common.model.UiText
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ShareRecipientsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
    private val members = listOf(ShareMember("a", "Mom"), ShareMember("b", "Dad"), ShareMember("c", "Emily"))

    private class FakeMembers(
        var result: () -> List<ShareMember> = { emptyList() },
        var byFamily: (String) -> List<ShareMember> = { result() },
    ) : ConnectedMembersRepository {
        var calls = 0
        val requestedFamilies = mutableListOf<String>()
        override suspend fun connectedFamily(refresh: Boolean): ConnectedFamily {
            calls++
            return ConnectedFamily("family-1", result())
        }

        override suspend fun membersOf(familyId: String): List<ShareMember> {
            calls++
            requestedFamilies += familyId
            return byFamily(familyId)
        }
    }

    private val shares = FakeLocationShareRepository()

    private fun sharedWith(mode: String?, recipients: List<String>) {
        shares.createResult = {
            ApiResult.Success(ActiveShare("share-1", "family-1", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES, mode, recipients))
        }
    }

    private fun TestScope.settle() {
        advanceTimeBy(1_000)
        runCurrent()
    }

    private suspend fun TestScope.activeController(): LocationSharingController {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), scope, FakeActiveShareStore(), { "me" },
        )
        val everyone = shares.createResult().let { (it as ApiResult.Success).value.visibilityMode == "FAMILY" }
        val request = ShareRequest("family-1", FAKE_SHARE_EXPIRES, if (everyone) emptyList() else listOf("a", "b"), everyone)
        controller.startSharing(request, "cmd-1", hasPermission = true, precise = true)
        return controller
    }

    private fun TestScope.vm(
        controller: LocationSharingController,
        repository: FakeMembers = FakeMembers { members },
        savedState: SavedStateHandle = SavedStateHandle(),
    ): ShareRecipientsViewModel {
        val vm = ShareRecipientsViewModel(savedState, repository, controller)
        settle()
        return vm
    }

    private val ShareRecipientsViewModel.editing get() = state.value as ShareRecipientsUiState.Editing

    @Test fun startsFromTheCurrentRecipients() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b"))
        val vm = vm(activeController())
        vm.state.test {
            val editing = awaitItem() as ShareRecipientsUiState.Editing
            assertEquals(members, editing.members)
            assertEquals(setOf("a", "b"), editing.initialIds)
            assertEquals(setOf("a", "b"), editing.selectedIds)
            assertFalse(editing.hasChanges)
            assertFalse(editing.canSave)
            assertTrue(editing.losingAccess.isEmpty())
        }
    }

    @Test fun familyShareStartsWithEveryoneSelected() = runTest(dispatcher) {
        sharedWith("FAMILY", emptyList())
        val vm = vm(activeController())
        assertEquals(setOf("a", "b", "c"), vm.editing.selectedIds)
        assertTrue(vm.editing.everyone)
    }

    @Test fun recipientsWhoLeftTheFamilyAreDropped() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "gone"))
        val vm = vm(activeController())
        assertEquals(setOf("a"), vm.editing.initialIds)
    }

    @Test fun shareFromBeforeRecipientsWereStoredStartsEmpty() = runTest(dispatcher) {
        sharedWith(null, emptyList())
        val vm = vm(activeController())
        assertTrue(vm.editing.selectedIds.isEmpty())
        assertFalse(vm.editing.canSave)
        vm.toggleMember("a")
        assertTrue(vm.editing.canSave)
    }

    @Test fun uncheckingSomeoneMarksThemAsLosingAccess() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b"))
        val vm = vm(activeController())
        vm.toggleMember("b")
        assertEquals(setOf("b"), vm.editing.losingAccess)
        assertTrue(vm.editing.canSave)
        vm.toggleMember("b")
        assertFalse(vm.editing.hasChanges)
    }

    @Test fun emptySelectionCannotBeSaved() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val vm = vm(activeController())
        vm.toggleMember("a")
        assertTrue(vm.editing.hasChanges)
        assertFalse(vm.editing.canSave)
        vm.save()
        settle()
        assertTrue(shares.updates.isEmpty())
    }

    @Test fun savingSendsTheNewRecipientsInFamilyOrderAndCloses() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b"))
        val controller = activeController()
        val vm = vm(controller)
        vm.closed.test {
            assertNull(awaitItem())
            vm.toggleMember("c")
            vm.toggleMember("a")
            vm.save()
            settle()
            assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_updated)), awaitItem())
        }
        assertEquals(UpdateCall("share-1", listOf("b", "c")), shares.updates.single())
        assertEquals(listOf("b", "c"), (controller.state.value as LocationSharingState.Active).recipientIds)
    }

    @Test fun pickingEveryoneSavesAsFamily() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val vm = vm(activeController())
        vm.toggleEveryone()
        vm.save()
        settle()
        assertEquals(UpdateCall("share-1", null), shares.updates.single())
    }

    @Test fun explicitRecipientsIncludingEveryMemberCanBecomeFamily() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b", "c"))
        val vm = vm(activeController())
        assertFalse(vm.editing.everyone)
        assertFalse(vm.editing.hasChanges)
        vm.toggleEveryone()
        assertTrue(vm.editing.everyone)
        assertTrue(vm.editing.canSave)
        vm.save()
        settle()
        assertEquals(UpdateCall("share-1", null), shares.updates.single())
    }

    @Test fun restoredEveryoneChoiceKeepsItsVisibilityMode() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b", "c"))
        val controller = activeController()
        val saved = SavedStateHandle()
        vm(controller, savedState = saved).toggleEveryone()
        val restored = vm(controller, savedState = SavedStateHandle(mapOf(
            "recipients_selected" to saved.get<ArrayList<String>>("recipients_selected"),
            "recipients_everyone" to saved.get<Boolean>("recipients_everyone"),
        )))
        assertTrue(restored.editing.everyone)
        assertTrue(restored.editing.canSave)
    }

    @Test fun selectingEveryMemberIndividuallyKeepsExplicitRecipients() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a", "b"))
        val vm = vm(activeController())
        vm.toggleMember("c")
        assertFalse(vm.editing.everyone)
        vm.save()
        settle()
        assertEquals(UpdateCall("share-1", listOf("a", "b", "c")), shares.updates.single())
    }

    @Test fun selectionIsLockedWhileSaving() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val gate = CompletableDeferred<Unit>()
        val update = shares.updateResult
        shares.updateResult = { call -> gate.await(); update(call) }
        val vm = vm(activeController())
        vm.toggleMember("b")
        vm.save()
        settle()
        assertTrue(vm.editing.isSaving)
        vm.toggleMember("c")
        assertEquals(setOf("a", "b"), vm.editing.selectedIds)
        gate.complete(Unit)
        settle()
        assertEquals(1, shares.updates.size)
    }

    @Test fun networkErrorKeepsTheChoiceAndShowsAnError() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.updateResult = { ApiResult.Failure(ApiError.Network) }
        val vm = vm(activeController())
        vm.state.test {
            skipItems(1)
            vm.toggleMember("b")
            vm.save()
            settle()
            val failed = expectMostRecentItem() as ShareRecipientsUiState.Editing
            assertFalse(failed.isSaving)
            assertEquals(setOf("a", "b"), failed.selectedIds)
            assertEquals(UiText(R.string.share_error_network), failed.error)
        }
        assertNull(vm.closed.value)
    }

    @Test fun recipientOutsideFamilyShowsAReloadHint() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.updateResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        val vm = vm(activeController())
        vm.toggleMember("b")
        vm.save()
        settle()
        assertEquals(UiText(R.string.recipients_error_member_gone), vm.editing.error)
    }

    @Test fun recipientValidationDoesNotExposeServerText() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.updateResult = { ApiResult.Failure(ApiError.Validation("server detail")) }
        val vm = vm(activeController())

        vm.toggleMember("b")
        vm.save()
        settle()

        assertEquals(UiText(R.string.recipients_error_validation), vm.editing.error)
    }

    @Test fun shareThatEndedOnTheServerClosesTheScreen() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.updateResult = { ApiResult.Failure(ApiError.Unexpected(410, "GONE")) }
        val controller = activeController()
        val vm = vm(controller)
        vm.toggleMember("b")
        vm.save()
        settle()
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_share_ended)), vm.closed.value)
        assertEquals(LocationSharingState.Inactive, controller.state.value)
    }

    @Test fun stopSharingFromTheScreenStopsAndCloses() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val controller = activeController()
        val vm = vm(controller)
        vm.stopSharing()
        settle()
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_share_stopped)), vm.closed.value)
        assertEquals(listOf("share-1"), shares.stops)
    }

    @Test fun shareEndingElsewhereClosesTheScreen() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val controller = activeController()
        val vm = vm(controller)
        controller.stopSharing()
        settle()
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_share_ended)), vm.closed.value)
    }

    @Test fun openingWithoutAnActiveShareClosesAtOnce() = runTest(dispatcher) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), scope, FakeActiveShareStore(), { "me" },
        )
        val repository = FakeMembers { members }
        val vm = vm(controller, repository)
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_share_ended)), vm.closed.value)
        assertEquals(0, repository.calls)
    }

    @Test fun loadFailureCanBeRetried() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        var fail = true
        val repository = FakeMembers { if (fail) error("offline") else members }
        val vm = vm(activeController(), repository)
        assertTrue(vm.state.value is ShareRecipientsUiState.Error)
        fail = false
        vm.retry()
        settle()
        assertEquals(setOf("a"), vm.editing.selectedIds)
    }

    @Test fun loadsMembersFromTheActiveSharesFamily() = runTest(dispatcher) {
        val familyAMembers = listOf(ShareMember("a", "Mom"), ShareMember("b", "Dad"))
        val familyBMembers = listOf(ShareMember("x", "Other"))
        shares.createResult = {
            ApiResult.Success(ActiveShare("share-1", "family-a", "ACTIVE", FAKE_SHARE_STARTED, FAKE_SHARE_EXPIRES, "RECIPIENTS", listOf("a")))
        }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), scope, FakeActiveShareStore(), { "me" },
        )
        controller.startSharing(ShareRequest("family-a", FAKE_SHARE_EXPIRES, listOf("a"), false), "cmd-1", hasPermission = true, precise = true)
        val repository = FakeMembers(
            result = { familyBMembers },
            byFamily = { familyId -> if (familyId == "family-a") familyAMembers else familyBMembers },
        )
        val vm = vm(controller, repository)
        assertEquals(listOf("family-a"), repository.requestedFamilies)
        assertEquals(familyAMembers, vm.editing.members)
        assertEquals(setOf("a"), vm.editing.selectedIds)
    }

    @Test fun pendingChoiceSurvivesProcessDeathWithDelayedStoreRead() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val store = FakeActiveShareStore()
        val firstScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val firstController = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), firstScope, store, { "me" },
        )
        firstController.startSharing(ShareRequest("family-1", FAKE_SHARE_EXPIRES, listOf("a"), false), "cmd-1", hasPermission = true, precise = true)
        val saved = SavedStateHandle()
        vm(firstController, savedState = saved).toggleMember("c")

        val storeGate = CompletableDeferred<Unit>()
        store.onRead = { storeGate.await() }
        val restoredScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val restoredController = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), restoredScope, store, { "me" },
        )
        val restored = ShareRecipientsViewModel(saved, FakeMembers { members }, restoredController)
        settle()
        assertNull(restored.closed.value)
        assertTrue(restored.state.value is ShareRecipientsUiState.Loading)

        storeGate.complete(Unit)
        settle()
        assertNull(restored.closed.value)
        assertEquals(setOf("a", "c"), restored.editing.selectedIds)
        assertEquals(setOf("a"), restored.editing.initialIds)
    }

    @Test fun restoreFailureShowsRetryableErrorInsteadOfClosing() = runTest(dispatcher) {
        val store = FakeActiveShareStore().apply {
            write(
                "me",
                LocationSharingState.Active(
                    shareId = "share-1",
                    familyId = "family-1",
                    expiresAt = FAKE_SHARE_EXPIRES,
                    lastSeq = 1,
                    lastSentAt = now,
                    visibilityMode = "RECIPIENTS",
                    recipientIds = listOf("a"),
                ),
            )
            failRead = true
        }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val controller = LocationSharingController(
            shares, FakeLocationFixSource(), clock, MutableStateFlow(SessionState.SignedIn), scope, store, { "me" },
        )
        val vm = vm(controller)
        assertNull(vm.closed.value)
        assertTrue(vm.state.value is ShareRecipientsUiState.Error)

        store.failRead = false
        vm.retry()
        settle()
        assertNull(vm.closed.value)
        assertEquals(setOf("a"), vm.editing.selectedIds)
    }

    @Test fun ambiguousNetworkErrorAllowsResubmittingOriginalSelectionAndReopening() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val defaultUpdate = shares.updateResult
        shares.updateResult = { ApiResult.Failure(ApiError.Network) }
        val controller = activeController()
        val vm = vm(controller)
        vm.toggleMember("b")
        vm.save()
        settle()
        assertTrue(vm.editing.audienceUncertain)

        vm.toggleMember("b")
        assertEquals(setOf("a"), vm.editing.selectedIds)
        assertFalse(vm.editing.hasChanges)
        assertTrue(vm.editing.canSave)

        val reopened = vm(controller)
        assertTrue(reopened.editing.audienceUncertain)
        assertTrue(reopened.editing.canSave)

        shares.updateResult = defaultUpdate
        reopened.save()
        settle()
        assertEquals(UpdateCall("share-1", listOf("a")), shares.updates.last())
        assertFalse((controller.state.value as LocationSharingState.Active).recipientsUncertain)
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_updated)), reopened.closed.value)
    }

    @Test fun reopenedEditorRefreshesBaselineWhenInFlightUpdateCompletes() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        val gate = CompletableDeferred<Unit>()
        val defaultUpdate = shares.updateResult
        shares.updateResult = { call -> gate.await(); defaultUpdate(call) }
        val controller = activeController()

        val first = vm(controller)
        first.toggleMember("b")
        first.save()
        settle()

        val reopened = vm(controller)
        assertEquals(setOf("a"), reopened.editing.initialIds)
        assertEquals(setOf("a"), reopened.editing.selectedIds)

        gate.complete(Unit)
        settle()
        assertEquals(setOf("a", "b"), reopened.editing.initialIds)
        assertEquals(setOf("a", "b"), reopened.editing.selectedIds)
        assertFalse(reopened.editing.hasChanges)
    }

    @Test fun failedStopDisablesSavingAndNeverClaimsShareEnded() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.stopResult = { ApiResult.Failure(ApiError.Network) }
        val controller = activeController()
        val vm = vm(controller)
        vm.toggleMember("b")
        assertTrue(vm.editing.canSave)

        vm.stopSharing()
        settle()

        assertNull(vm.closed.value)
        assertTrue(vm.editing.stopPending)
        assertFalse(vm.editing.isStopping)
        assertFalse(vm.editing.canSave)
        assertEquals(UiText(R.string.recipients_stop_error), vm.editing.error)

        vm.toggleMember("c")
        assertEquals(setOf("a", "b"), vm.editing.selectedIds)
        assertEquals(UiText(R.string.recipients_stop_error), vm.editing.error)
        vm.save()
        settle()
        assertNull(vm.closed.value)
        assertTrue(shares.updates.isEmpty())
    }

    @Test fun openingWhileStopIsPendingDoesNotClaimShareEnded() = runTest(dispatcher) {
        sharedWith("RECIPIENTS", listOf("a"))
        shares.stopResult = { ApiResult.Failure(ApiError.Network) }
        val controller = activeController()
        controller.stopSharing()
        settle()

        val vm = vm(controller)
        assertEquals(ShareRecipientsClosed(UiText(R.string.recipients_stop_error)), vm.closed.value)
    }

    @Test fun audienceLabelsReadNaturally() {
        assertEquals(UiText(R.string.share_location_family_audience), audienceLabel(SharingAudience(everyone = true, names = emptyList(), recipientCount = 0)))
        assertEquals(UiText(R.string.share_named_person_can_see_you, "Mom"), audienceLabel(SharingAudience(false, listOf("Mom"), 1)))
        assertEquals(UiText(R.string.share_two_named_people_can_see_you, "Mom", "Dad"), audienceLabel(SharingAudience(false, listOf("Mom", "Dad"), 2)))
        assertEquals(UiText(R.string.share_three_named_people_can_see_you, "Mom", "Dad", "Emily"), audienceLabel(SharingAudience(false, listOf("Mom", "Dad", "Emily"), 3)))
        assertEquals(
            UiText(R.string.share_named_people_and_others_can_see_you, "Mom", "Dad", 3),
            audienceLabel(SharingAudience(false, listOf("Mom", "Dad", "Emily", "Lily", "Joe"), 5)),
        )
        assertEquals(UiText.plural(R.plurals.share_people_can_see_you, 2, 2), audienceLabel(SharingAudience(false, emptyList(), 2)))
        assertEquals(UiText(R.string.share_location_unknown_audience), audienceLabel(SharingAudience(false, emptyList(), 0, known = false)))
    }

    @Test fun remainingTimeLabels() {
        assertEquals(UiText(R.string.recipients_ending_now), remainingLabel(0))
        assertEquals(UiText.plural(R.plurals.share_minutes_left, 42, 42), remainingLabel(42))
        assertEquals(UiText.plural(R.plurals.share_hours_left, 1, 1L), remainingLabel(60))
        assertEquals(UiText.plural(R.plurals.share_hours_minutes_left, 1, 1L, 5L), remainingLabel(65))
    }
}
