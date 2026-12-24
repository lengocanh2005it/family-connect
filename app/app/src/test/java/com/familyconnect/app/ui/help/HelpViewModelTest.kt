package com.familyconnect.app.ui.help

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.help.HelpDelivery
import com.familyconnect.app.core.help.HelpMessages
import com.familyconnect.app.core.help.HelpRequest
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.ui.common.model.UiText
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

private val family = MyFamily("family", "Synthetic Family", FamilyRole.MEMBER)
private val now = Instant.parse("2026-12-18T09:00:00Z")
private val here = LocationSnapshotDto(10.5, 106.5, 12.0, now.toString())

private class FakeFamilies : FamilyRepository {
    var result: ApiResult<List<MyFamily>> = ApiResult.Success(listOf(family))
    override suspend fun list(networkOnly: Boolean) = result
    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
}

private class FakeHelp : HelpMessages {
    val rows = MutableStateFlow<List<HelpRequest>>(emptyList())
    val sends = mutableListOf<Pair<String, HelpRequest>>()
    var outcome: SendOutcome = SendOutcome.Queued
    var gate: CompletableDeferred<Unit>? = null
    var storedBeforeReturn: CompletableDeferred<Unit>? = null
    var throws = false
    override suspend fun send(familyId: String, clientMessageId: String, text: String, location: LocationSnapshotDto?): SendOutcome {
        val request = HelpRequest(clientMessageId, text, location, HelpDelivery.WAITING)
        sends += familyId to request
        gate?.await()
        if (throws) error("storage unavailable")
        if (outcome !is SendOutcome.Rejected) {
            rows.value = rows.value.filterNot { it.clientMessageId == clientMessageId } + request.copy(delivery = when (outcome) {
                SendOutcome.Failed -> HelpDelivery.FAILED
                is SendOutcome.Sent -> HelpDelivery.STORED
                else -> HelpDelivery.WAITING
            })
        }
        storedBeforeReturn?.let { gate ->
            rows.value = rows.value.map { if (it.clientMessageId == clientMessageId) it.copy(delivery = HelpDelivery.STORED) else it }
            gate.await()
        }
        return outcome
    }
    override fun requests(familyId: String) = rows
    override fun delivery(clientMessageId: String) = rows.map { it.firstOrNull { row -> row.clientMessageId == clientMessageId }?.delivery }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HelpViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val families = FakeFamilies()
    private val help = FakeHelp()
    private val store = ViewModelStore()
    private var nextVm = 0

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() { store.clear(); Dispatchers.resetMain() }

    private fun viewModel(
        saved: SavedStateHandle = SavedStateHandle(),
        fix: LocationFixSource = LocationFixSource { LocationFix(here.lat, here.lon, here.accuracy.toFloat(), now) },
    ) = HelpViewModel(families, help, fix, Clock.fixed(now, ZoneOffset.UTC), saved).also { store.put("${nextVm++}", it) }

    private fun HelpViewModel.ready() = state.value as HelpUiState.Ready
    private fun HelpViewModel.submit(text: String = "Please call me") { updateText(text); review(); confirm() }

    @Test fun confirmationIsRequiredAndCancelNeverSends() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            assertEquals(HelpUiState.Loading, awaitItem())
            assertEquals(family, (awaitItem() as HelpUiState.Ready).family)
            vm.confirm()
            vm.updateText("Please call me")
            assertEquals("Please call me", (awaitItem() as HelpUiState.Ready).text)
            vm.review()
            assertTrue((awaitItem() as HelpUiState.Ready).confirming)
            vm.cancelConfirmation()
            assertFalse((awaitItem() as HelpUiState.Ready).confirming)
            vm.confirm()
            assertTrue(help.sends.isEmpty())
        }
    }

    @Test fun blankOrOverlongMessagesCannotBeConfirmed() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        listOf("", " \n ", "a".repeat(4001)).forEach { text ->
            vm.updateText(text); vm.review(); vm.confirm()
            assertFalse(vm.ready().confirming)
            assertFalse(vm.ready().canReview)
        }
        assertTrue(help.sends.isEmpty())
    }

    @Test fun doubleConfirmQueuesOnlyOnceWithOptionalLocationAndClearsComposer() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        vm.captureLocation(false); advanceUntilIdle()
        help.gate = CompletableDeferred()
        vm.updateText("  Please call me  "); vm.review()
        vm.confirm(); vm.confirm(); vm.review(); vm.confirm()
        runCurrent()
        assertEquals(1, help.sends.size)
        assertTrue(vm.ready().sending)
        help.gate!!.complete(Unit); advanceUntilIdle()
        val request = help.sends.single().second
        assertEquals("family", help.sends.single().first)
        assertEquals("Please call me", request.text)
        assertEquals(here, request.location)
        assertEquals(UUID.fromString(request.clientMessageId).toString(), request.clientMessageId)
        assertEquals("", vm.ready().text)
        assertNull(vm.ready().location)
        assertEquals(HelpDelivery.WAITING, vm.ready().requests.single().delivery)
        assertEquals(UiText(R.string.help_waiting_notice), vm.ready().notice)
        assertFalse(vm.ready().noticeFailed)
    }

    @Test fun sendingWithoutLocationNeverRequestsGps() = runTest(dispatcher) {
        val vm = viewModel(fix = { error("Must not request location without consent") }); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        assertNull(help.sends.single().second.location)
    }

    @Test fun missingPermissionAndRevokedPermissionAllowAnExplicitSendWithoutLocation() = runTest(dispatcher) {
        val vm = viewModel(fix = { throw SecurityException("revoked") }); advanceUntilIdle()
        vm.captureLocation(null)
        assertNotNull(vm.ready().locationError)
        vm.captureLocation(true); advanceUntilIdle()
        assertFalse(vm.ready().locating)
        assertNotNull(vm.ready().locationError)
        vm.submit(); advanceUntilIdle()
        assertNull(help.sends.single().second.location)
    }

    @Test fun gpsTimeoutCanRetryThenRemoveLocationWithoutSending() = runTest(dispatcher) {
        var calls = 0
        val vm = viewModel(fix = { if (++calls == 1) awaitCancellation() else LocationFix(10.5, 106.5, 12f, now) })
        advanceUntilIdle()
        vm.captureLocation(true); runCurrent()
        assertTrue(vm.ready().locating)
        vm.updateText("Help"); vm.review(); vm.confirm()
        assertTrue(help.sends.isEmpty())
        advanceTimeBy(15_000); runCurrent()
        assertNotNull(vm.ready().locationError)
        vm.captureLocation(false); advanceUntilIdle()
        assertEquals(here, vm.ready().location)
        vm.removeLocation()
        assertNull(vm.ready().location)
        assertTrue(help.sends.isEmpty())
    }

    @Test fun unknownAccuracyStaleAndInvalidFixesAreNotAttached() = runTest(dispatcher) {
        val fixes = listOf(
            LocationFix(10.5, 106.5, null, now), LocationFix(10.5, 106.5, 12f, now.minusSeconds(121)),
            LocationFix(10.5, 106.5, 12f, now.plusSeconds(301)), LocationFix(Double.NaN, 106.5, 12f, now),
            LocationFix(10.5, 106.5, -1f, now), LocationFix(91.0, 106.5, 12f, now),
        )
        for (fix in fixes) {
            val vm = viewModel(fix = { fix }); advanceUntilIdle()
            vm.captureLocation(true); advanceUntilIdle()
            assertNull(vm.ready().location)
            assertNotNull(vm.ready().locationError)
        }
    }

    @Test fun removingLocationCancelsAnInFlightCapture() = runTest(dispatcher) {
        val vm = viewModel(fix = { awaitCancellation() }); advanceUntilIdle()
        vm.captureLocation(true); runCurrent()
        vm.removeLocation(); advanceUntilIdle()
        assertFalse(vm.ready().locating)
        assertNull(vm.ready().location)
        assertNull(vm.ready().locationError)
    }

    @Test fun reopeningRestoresFailedRequestsAndRetryUsesExactPayloadWithoutChangingNewDraft() = runTest(dispatcher) {
        val original = HelpRequest("same-id", "Original help", here, HelpDelivery.FAILED)
        help.rows.value = listOf(original)
        val vm = viewModel(); advanceUntilIdle()
        assertEquals(original, vm.ready().requests.single())
        vm.updateText("A different draft")
        vm.retry("missing-id"); vm.retry("same-id"); vm.retry("same-id")
        advanceUntilIdle()
        assertEquals(original.copy(delivery = HelpDelivery.WAITING), help.sends.single().second)
        assertEquals("A different draft", vm.ready().text)
        help.rows.value = listOf(original.copy(delivery = HelpDelivery.STORED)); advanceUntilIdle()
        vm.retry("same-id"); advanceUntilIdle()
        assertEquals(1, help.sends.size)
    }

    @Test fun waitingToNullIsNotReportedAsSentAndStoredExpiryIsNotReportedAsRejection() = runTest(dispatcher) {
        val row = HelpRequest("id", "Help", null, HelpDelivery.WAITING)
        help.rows.value = listOf(row)
        val vm = viewModel(); advanceUntilIdle()
        vm.state.test {
            awaitItem()
            help.rows.value = emptyList()
            assertEquals(UiText(R.string.help_waiting_request_removed), (awaitItem() as HelpUiState.Ready).notice)
        }
        val other = viewModel(); advanceUntilIdle()
        help.rows.value = listOf(row.copy(delivery = HelpDelivery.STORED)); advanceUntilIdle()
        help.rows.value = emptyList(); advanceUntilIdle()
        assertNull(other.ready().notice)
    }

    private fun setDelivery(clientMessageId: String, delivery: HelpDelivery) {
        help.rows.value = help.rows.value.map { if (it.clientMessageId == clientMessageId) it.copy(delivery = delivery) else it }
    }

    @Test fun queuedNoticeSaysStoredOnceTheRequestIsDelivered() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        vm.state.test {
            assertEquals(UiText(R.string.help_waiting_notice), (awaitItem() as HelpUiState.Ready).notice)
            setDelivery(help.sends.single().second.clientMessageId, HelpDelivery.STORED)
            val delivered = awaitItem() as HelpUiState.Ready
            assertEquals(HelpDelivery.STORED, delivered.requests.single().delivery)
            assertEquals(UiText(R.string.help_stored_notice), delivered.notice)
            assertFalse(delivered.noticeFailed)
        }
    }

    @Test fun queuedNoticeSaysNotSentOnceRetriesStop() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        vm.state.test {
            assertEquals(UiText(R.string.help_waiting_notice), (awaitItem() as HelpUiState.Ready).notice)
            setDelivery(help.sends.single().second.clientMessageId, HelpDelivery.FAILED)
            val failed = awaitItem() as HelpUiState.Ready
            assertEquals(UiText(R.string.help_failed_notice), failed.notice)
            assertTrue(failed.noticeFailed)
        }
    }

    @Test fun queuedNoticeFollowsOnlyTheLatestRequest() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        vm.submit("First"); advanceUntilIdle()
        vm.submit("Second"); advanceUntilIdle()
        val (first, second) = help.sends.map { it.second.clientMessageId }
        setDelivery(first, HelpDelivery.STORED); advanceUntilIdle()
        assertEquals(UiText(R.string.help_waiting_notice), vm.ready().notice)
        setDelivery(second, HelpDelivery.STORED); advanceUntilIdle()
        assertEquals(UiText(R.string.help_stored_notice), vm.ready().notice)
    }

    @Test fun deliveryDoesNotBringBackADismissedNotice() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        vm.updateText("Another draft")
        setDelivery(help.sends.single().second.clientMessageId, HelpDelivery.STORED); advanceUntilIdle()
        assertNull(vm.ready().notice)
    }

    @Test fun deliveryBeforeSendReturnsQueuedIsNotShownAsWaiting() = runTest(dispatcher) {
        val vm = viewModel(); advanceUntilIdle()
        help.storedBeforeReturn = CompletableDeferred()
        vm.submit(); advanceUntilIdle()
        assertTrue(vm.ready().sending)
        assertEquals(HelpDelivery.STORED, vm.ready().requests.single().delivery)
        help.storedBeforeReturn!!.complete(Unit); advanceUntilIdle()
        assertEquals(UiText(R.string.help_stored_notice), vm.ready().notice)
    }

    @Test fun retryingAFailedRequestShowsWaitingAgain() = runTest(dispatcher) {
        help.rows.value = listOf(HelpRequest("id", "Help", null, HelpDelivery.FAILED))
        val vm = viewModel(); advanceUntilIdle()
        vm.retry("id"); advanceUntilIdle()
        assertEquals(UiText(R.string.help_waiting_notice), vm.ready().notice)
        assertFalse(vm.ready().noticeFailed)
    }

    @Test fun rejectedSendHasNoSuccessStateAndKeepsTheDraft() = runTest(dispatcher) {
        help.outcome = SendOutcome.Rejected(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        assertEquals(UiText(R.string.help_send_rejected), vm.ready().notice)
        assertTrue(vm.ready().noticeFailed)
        assertEquals("Please call me", vm.ready().text)
        assertTrue(vm.ready().requests.isEmpty())
        assertFalse(vm.ready().sending)
    }

    @Test fun validationRejectionUsesTheAppMessageInsteadOfServerText() = runTest(dispatcher) {
        help.outcome = SendOutcome.Rejected(ApiError.Validation("private server detail"))
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()

        assertEquals(UiText(R.string.help_send_rejected), vm.ready().notice)
        assertTrue(vm.ready().noticeFailed)
    }

    @Test fun reusedIdConflictIsExplicitAndNeverShownAsDelivered() = runTest(dispatcher) {
        help.outcome = SendOutcome.Rejected(ApiError.Unexpected(409, "CLIENT_MESSAGE_ID_REUSED"))
        val vm = viewModel(); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        assertEquals(UiText(R.string.help_send_id_conflict), vm.ready().notice)
        assertTrue(vm.ready().requests.isEmpty())
        assertEquals("Please call me", vm.ready().text)
    }

    @Test fun unknownSendFailureRetriesSameIdAndPayload() = runTest(dispatcher) {
        help.throws = true
        val vm = viewModel(); advanceUntilIdle()
        vm.captureLocation(true); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        val retry = checkNotNull(vm.ready().retryRequest)
        assertEquals(HelpDelivery.FAILED, retry.delivery)
        assertFalse(vm.ready().canReview)
        help.throws = false
        vm.retry(retry.clientMessageId); advanceUntilIdle()
        assertEquals(help.sends.first(), help.sends.last())
        assertNull(vm.ready().retryRequest)
        assertEquals("", vm.ready().text)
    }

    @Test fun retryFailureDoesNotTurnAnUnrelatedDraftIntoTheConfirmedRequest() = runTest(dispatcher) {
        val request = HelpRequest("same-id", "Original help", here, HelpDelivery.FAILED)
        help.rows.value = listOf(request)
        val saved = SavedStateHandle()
        val vm = viewModel(saved); advanceUntilIdle()
        vm.updateText("A different draft")
        help.throws = true
        vm.retry(request.clientMessageId); advanceUntilIdle()
        assertNull(vm.ready().retryRequest)
        help.throws = false
        vm.retry(request.clientMessageId); advanceUntilIdle()
        assertEquals("A different draft", vm.ready().text)
        assertEquals("A different draft", viewModel(saved).also { advanceUntilIdle() }.ready().text)
        assertEquals(help.sends.first(), help.sends.last())
    }

    @Test fun noFamilyAndLoadFailureAreExplicitAndRetryable() = runTest(dispatcher) {
        families.result = ApiResult.Failure(ApiError.Network)
        val vm = viewModel(); advanceUntilIdle()
        assertEquals(HelpUiState.LoadError, vm.state.value)
        families.result = ApiResult.Success(emptyList())
        vm.load(); advanceUntilIdle()
        assertEquals(HelpUiState.NoFamily, vm.state.value)
        families.result = ApiResult.Success(listOf(family))
        vm.load(); advanceUntilIdle()
        assertEquals(family, vm.ready().family)
    }

    @Test fun recreationReconcilesTheConfirmedRequestWithEveryRetainedDeliveryState() = runTest(dispatcher) {
        for (delivery in HelpDelivery.entries) {
            help.rows.value = emptyList()
            val saved = SavedStateHandle()
            val vm = viewModel(saved); advanceUntilIdle()
            vm.captureLocation(true); advanceUntilIdle()
            help.gate = CompletableDeferred()
            vm.submit(); runCurrent()
            val request = help.sends.last().second
            help.rows.value = listOf(request.copy(delivery = delivery)); runCurrent()
            val restored = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
            store.clear()
            val recreated = viewModel(restored); advanceUntilIdle()
            assertEquals("", recreated.ready().text)
            assertNull(recreated.ready().retryRequest)
            assertEquals(request.copy(delivery = delivery), recreated.ready().requests.single())
            recreated.review(); recreated.confirm(); runCurrent()
            assertEquals(delivery.ordinal + 1, help.sends.size)
            store.clear()
        }
    }

    @Test fun recreationBeforeEnqueueRetriesTheConfirmedIdAndExactLocation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved); advanceUntilIdle()
        vm.captureLocation(true); advanceUntilIdle()
        help.gate = CompletableDeferred()
        vm.submit(); runCurrent()
        val request = help.sends.single().second
        val restored = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        store.clear()
        val recreated = viewModel(restored); advanceUntilIdle()
        assertEquals(request.copy(delivery = HelpDelivery.FAILED), recreated.ready().retryRequest)
        assertFalse(recreated.ready().canReview)
        recreated.updateText("Changed"); recreated.review(); recreated.confirm(); runCurrent()
        assertEquals(1, help.sends.size)
        help.gate = null
        recreated.retry(request.clientMessageId); advanceUntilIdle()
        assertEquals(help.sends.first(), help.sends.last())
        assertEquals("", recreated.ready().text)
        assertNull(viewModel(restored).also { advanceUntilIdle() }.ready().retryRequest)
    }

    @Test fun restoredRequestAppearingLaterClearsTheConfirmedDraft() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved); advanceUntilIdle()
        help.gate = CompletableDeferred()
        vm.submit(); runCurrent()
        val request = help.sends.single().second
        store.clear()
        val recreated = viewModel(saved); advanceUntilIdle()
        assertNotNull(recreated.ready().retryRequest)
        help.rows.value = listOf(request); advanceUntilIdle()
        assertNull(recreated.ready().retryRequest)
        assertEquals("", recreated.ready().text)
        recreated.updateText("A new request")
        help.rows.value = listOf(request.copy(delivery = HelpDelivery.STORED)); advanceUntilIdle()
        assertEquals("A new request", recreated.ready().text)
    }

    @Test fun rejectedRequestRestoresAsAnEditableDraft() = runTest(dispatcher) {
        help.outcome = SendOutcome.Rejected(ApiError.Unexpected(404, "NOT_FOUND"))
        val saved = SavedStateHandle()
        val vm = viewModel(saved); advanceUntilIdle()
        vm.submit(); advanceUntilIdle()
        store.clear()
        val recreated = viewModel(saved); advanceUntilIdle()
        assertEquals("Please call me", recreated.ready().text)
        assertNull(recreated.ready().retryRequest)
        assertTrue(recreated.ready().canReview)
    }

    @Test fun recreationKeepsDraftButRequiresNewLocationConsentAndConfirmation() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved); advanceUntilIdle()
        vm.updateText("Help"); vm.captureLocation(true); advanceUntilIdle(); vm.review()
        val recreated = viewModel(saved); advanceUntilIdle()
        assertEquals("Help", recreated.ready().text)
        assertNull(recreated.ready().location)
        assertFalse(recreated.ready().confirming)
        assertTrue(help.sends.isEmpty())
    }
}
