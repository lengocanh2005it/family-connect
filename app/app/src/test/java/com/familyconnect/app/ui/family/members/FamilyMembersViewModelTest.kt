package com.familyconnect.app.ui.family.members

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.testing.FakeFamilyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyMembersViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeFamilyRepository()
    private val anna = FamilyMemberDto("u1", "Anna", "OWNER")
    private val binh = FamilyMemberDto("u2", "Binh", "MEMBER")
    private val members = listOf(anna, binh)

    private fun viewModel() = FamilyMembersViewModel(SavedStateHandle(mapOf(FamilyMembersViewModel.ARG_FAMILY_ID to "family-1")), repository)

    private fun FamilyMembersViewModel.content() = state.value as FamilyMembersUiState.Content

    /** Loaded view model with the signed-in user [me] and the default member list. */
    private fun kotlinx.coroutines.test.TestScope.loaded(me: String = "u1", list: List<FamilyMemberDto> = members): FamilyMembersViewModel {
        repository.currentUserResult = ApiResult.Success(me)
        repository.membersResult = ApiResult.Success(list)
        return viewModel().also { advanceUntilIdle() }
    }

    @Test fun loadsMembersOfTheFamilyFromTheRoute() = runTest(dispatcher) {
        repository.membersResult = ApiResult.Success(members)
        viewModel().state.test {
            assertEquals(FamilyMembersUiState.Loading, awaitItem())
            assertEquals(FamilyMembersUiState.Content(members, myUserId = "u1"), awaitItem())
        }
        assertEquals(listOf("family-1"), repository.memberCalls)
    }

    @Test fun networkFailureCanBeRetried() = runTest(dispatcher) {
        repository.membersResult = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.state.test {
            assertEquals(FamilyMembersUiState.Loading, awaitItem())
            assertEquals(true, (awaitItem() as FamilyMembersUiState.Error).canRetry)
            repository.membersResult = ApiResult.Success(members)
            vm.retry()
            assertEquals(FamilyMembersUiState.Loading, awaitItem())
            assertEquals(FamilyMembersUiState.Content(members, myUserId = "u1"), awaitItem())
        }
    }

    @Test fun notFoundIsFinalAndForgetsTheFamily() = runTest(dispatcher) {
        repository.membersResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(false, (vm.state.value as FamilyMembersUiState.Error).canRetry)
        // A removed member's saved share and caches for this family are dropped.
        assertEquals(listOf("family-1"), repository.forgotten)
        vm.retry()
        advanceUntilIdle()
        assertEquals(1, repository.memberCalls.size)
    }

    @Test fun memberLeavesAfterConfirmingAndGoesHome() = runTest(dispatcher) {
        val vm = loaded(me = "u2")
        assertTrue(!vm.content().isOwner)

        vm.requestLeave()
        assertEquals(MembersDialog.ConfirmLeave(dissolves = false), vm.content().dialog)
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("family-1"), repository.leaveCalls)
        assertEquals(FamilyMembersUiState.Left, vm.state.value)
        assertEquals(listOf("family-1"), repository.forgotten)
    }

    @Test fun dismissingTheDialogChangesNothing() = runTest(dispatcher) {
        val vm = loaded(me = "u2")
        vm.requestLeave()
        vm.dismissDialog()
        vm.confirm()
        advanceUntilIdle()
        assertNull(vm.content().dialog)
        assertTrue(repository.leaveCalls.isEmpty())
    }

    @Test fun ownerWithOtherMembersIsToldToTransferFirstWithoutCallingTheServer() = runTest(dispatcher) {
        val vm = loaded(me = "u1")
        vm.requestLeave()
        assertEquals(MembersDialog.TransferRequired, vm.content().dialog)
        vm.confirm()
        advanceUntilIdle()
        assertNull(vm.content().dialog)
        assertTrue(repository.leaveCalls.isEmpty())
    }

    @Test fun lastOwnerIsWarnedThatLeavingEndsTheFamily() = runTest(dispatcher) {
        val vm = loaded(me = "u1", list = listOf(anna))
        vm.requestLeave()
        assertEquals(MembersDialog.ConfirmLeave(dissolves = true), vm.content().dialog)
        vm.confirm()
        advanceUntilIdle()
        assertEquals(FamilyMembersUiState.Left, vm.state.value)
    }

    @Test fun ownerTransferRequiredFromTheServerShowsTheExplanationAndReloads() = runTest(dispatcher) {
        // The list said Anna was alone, but someone joined before she confirmed.
        val vm = loaded(me = "u1", list = listOf(anna))
        repository.leaveResult = ApiResult.Failure(ApiError.Unexpected(409, "OWNER_TRANSFER_REQUIRED"))
        repository.membersResult = ApiResult.Success(members)
        vm.requestLeave()
        vm.confirm()
        advanceUntilIdle()

        assertEquals(FamilyMembersUiState.Content(members, "u1", dialog = MembersDialog.TransferRequired), vm.state.value)
        assertTrue(repository.forgotten.isEmpty())
    }

    @Test fun leaveThatFindsTheUserAlreadyGoneStillGoesHome() = runTest(dispatcher) {
        val vm = loaded(me = "u2")
        repository.leaveResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        vm.requestLeave()
        vm.confirm()
        advanceUntilIdle()
        assertEquals(FamilyMembersUiState.Left, vm.state.value)
        assertEquals(listOf("family-1"), repository.forgotten)
    }

    @Test fun leaveOfflineKeepsTheUserHereWithAMessage() = runTest(dispatcher) {
        val vm = loaded(me = "u2")
        repository.leaveResult = ApiResult.Failure(ApiError.Network)
        vm.requestLeave()
        vm.confirm()
        advanceUntilIdle()
        assertEquals(false, vm.content().busy)
        assertTrue(vm.content().message!!.contains("Couldn't reach the server"))
        vm.messageShown()
        assertNull(vm.content().message)
        assertTrue(repository.forgotten.isEmpty())
    }

    @Test fun ownerRemovesAMemberAndTheListReloads() = runTest(dispatcher) {
        val vm = loaded(me = "u1")
        vm.requestRemove("u2")
        assertEquals(MembersDialog.ConfirmRemove(binh), vm.content().dialog)
        repository.membersResult = ApiResult.Success(listOf(anna))
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("family-1" to "u2"), repository.removeCalls)
        assertEquals(FamilyMembersUiState.Content(listOf(anna), "u1"), vm.state.value)
        // Removing someone else clears nothing on the Owner's device.
        assertTrue(repository.forgotten.isEmpty())
    }

    @Test fun ownerTransfersOwnershipAndBecomesAMember() = runTest(dispatcher) {
        val vm = loaded(me = "u1")
        vm.requestTransfer("u2")
        assertEquals(MembersDialog.ConfirmTransfer(binh), vm.content().dialog)
        repository.membersResult = ApiResult.Success(listOf(anna.copy(role = "MEMBER"), binh.copy(role = "OWNER")))
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("family-1" to "u2"), repository.transferCalls)
        assertEquals(false, vm.content().isOwner)
    }

    @Test fun nonOwnerAndSelfTargetsOpenNoDialog() = runTest(dispatcher) {
        val member = loaded(me = "u2")
        member.requestRemove("u1")
        member.requestTransfer("u1")
        assertNull(member.content().dialog)

        val owner = loaded(me = "u1")
        owner.requestRemove("u1")
        owner.requestTransfer("u1")
        owner.requestRemove("unknown")
        assertNull(owner.content().dialog)
    }

    @Test fun forbiddenRemoveShowsAMessageAndReloads() = runTest(dispatcher) {
        val vm = loaded(me = "u1")
        repository.removeResult = ApiResult.Failure(ApiError.Unexpected(403, "FORBIDDEN"))
        vm.requestRemove("u2")
        vm.confirm()
        advanceUntilIdle()
        assertEquals("Only the family owner can do that.", vm.content().message)
        assertEquals(2, repository.memberCalls.size)
    }
}
