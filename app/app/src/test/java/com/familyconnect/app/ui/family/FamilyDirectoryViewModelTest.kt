package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyDirectoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val actions = FakeActionStore()

    private class FakeActionStore : FamilyActionStore {
        var profileId = "profile-a"
        var readFails = false
        var writeFails = false
        var clearFails = false
        val entries = mutableMapOf<Pair<String, String>, PendingFamilyAction>()
        override fun currentProfileId() = profileId
        override suspend fun read(profileId: String, familyId: String): PendingFamilyAction? {
            if (readFails) throw IOException("disk unavailable")
            return entries[profileId to familyId]
        }
        override suspend fun write(profileId: String, familyId: String, pending: PendingFamilyAction?) {
            if (writeFails || (pending == null && clearFails)) throw IOException("disk unavailable")
            if (pending == null) entries.remove(profileId to familyId)
            else entries[profileId to familyId] = pending
        }
    }

    @Before fun setMain() = Dispatchers.setMain(dispatcher)
    @After fun resetMain() = Dispatchers.resetMain()

    private class FakeRepository(
        var families: List<MyFamily>,
        var members: List<FamilyMember>,
    ) : FamilyRepository {
        var listError: ApiError? = null
        var membersError: ApiError? = null
        var leaveResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var dissolveResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var removeResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var onLeaveSuccess: () -> Unit = {}
        var onDissolveSuccess: () -> Unit = {}
        var onRemoveSuccess: () -> Unit = {}
        val leaves = mutableListOf<Triple<String, String, String?>>()
        val dissolves = mutableListOf<Pair<String, String>>()
        val removes = mutableListOf<Triple<String, String, String>>()
        var listCalls = 0
        val networkOnlyLists = mutableListOf<Boolean>()
        val memberRefreshes = mutableListOf<Boolean>()
        var beforeList: suspend () -> Unit = {}
        var beforeLeave: suspend () -> Unit = {}

        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> {
            listCalls++
            networkOnlyLists += networkOnly
            beforeList()
            return listError?.let { ApiResult.Failure(it) } ?: ApiResult.Success(families)
        }
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
            memberRefreshes += refresh
            return membersError?.let { ApiResult.Failure(it) } ?: ApiResult.Success(members)
        }
        override suspend fun leave(
            familyId: String,
            requestId: String,
            transferToUserId: String?,
        ): ApiResult<Unit> {
            leaves += Triple(familyId, requestId, transferToUserId)
            beforeLeave()
            return leaveResult.also { if (it is ApiResult.Success) onLeaveSuccess() }
        }
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> {
            dissolves += familyId to requestId
            return dissolveResult.also { if (it is ApiResult.Success) onDissolveSuccess() }
        }
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> {
            removes += Triple(familyId, userId, requestId)
            return removeResult.also { if (it is ApiResult.Success) onRemoveSuccess() }
        }
    }

    private val ownerRow = FamilyMember("owner", "Owner", FamilyRole.OWNER)
    private val memberRow = FamilyMember("member", "Member", FamilyRole.MEMBER)
    private val member2Row = FamilyMember("member2", "Member Two", FamilyRole.MEMBER)

    private fun savedState(familyId: String) = SavedStateHandle(mapOf("familyId" to familyId))

    private fun membersVm(
        saved: SavedStateHandle,
        repo: FakeRepository,
    ): FamilyDirectoryViewModel = FamilyDirectoryViewModel(saved, repo, actions)

    private val FamilyDirectoryViewModel.members: FamilyDirectoryState.Members
        get() = state.value.content as FamilyDirectoryState.Members

    @Test fun refreshClearsMembersWhenTheOpenFamilyBecomesUnavailable() = runTest(dispatcher) {
        val family = MyFamily("family-b", "Family B", FamilyRole.OWNER)
        val owner = FamilyMember("profile-a", "Owner A", FamilyRole.OWNER)
        val visited = mutableListOf<String>()
        var result: ApiResult<List<FamilyMember>> = ApiResult.Success(listOf(owner))
        val repository = object : FamilyRepository {
            override suspend fun list(networkOnly: Boolean) = ApiResult.Success(listOf(family))
            override suspend fun create(name: String, requestId: String) = error("Unexpected creation")
            override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
                visited += familyId
                return result
            }
            override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
            override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
            override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
        }
        val vm = FamilyDirectoryViewModel(SavedStateHandle(mapOf("familyId" to family.id)), repository, actions)
        vm.state.test {
            val members = FamilyDirectoryState.Members(family, listOf(owner))
            assertEquals(FamilyDirectoryState.Loading(), awaitItem())
            advanceUntilIdle()
            assertEquals(members, awaitItem())
            result = ApiResult.Failure(ApiError.Network)
            vm.load()
            assertEquals(FamilyDirectoryState.Loading(members), awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyDirectoryState.Error(members), awaitItem())
            result = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
            vm.load()
            assertEquals(FamilyDirectoryState.Loading(members), awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyDirectoryState.Unavailable, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("family-b", "family-b", "family-b"), visited)
    }

    @Test fun memberLeaveRefetchesAfterSuccessAndClearsPending() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.onLeaveSuccess = { repo.families = emptyList() }
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        val listsBefore = repo.listCalls

        vm.leave()
        advanceUntilIdle()

        assertEquals(1, repo.leaves.size)
        assertEquals("family", repo.leaves[0].first)
        assertTrue(repo.leaves[0].second.isNotBlank())
        assertNull(repo.leaves[0].third)
        assertTrue(repo.listCalls > listsBefore)
        assertEquals(listOf(false, true), repo.networkOnlyLists)
        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)

        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.leaves.size)
    }

    @Test fun memberLeaveWithTransferIsRejectedWithoutCallingTheRepository() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.leave("member2")
        advanceUntilIdle()

        assertTrue(repo.leaves.isEmpty())
        assertEquals(UiText(R.string.family_action_only_owner_transfer), vm.members.message)
    }

    @Test fun offlineLeaveStaysUnconfirmedAndRetryReusesTheSameRequestId() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.leaveResult = ApiResult.Failure(ApiError.Network)
        repo.onLeaveSuccess = { repo.families = emptyList() }
        val saved = savedState(family.id)
        val vm = membersVm(saved, repo)
        advanceUntilIdle()

        vm.leave()
        advanceUntilIdle()

        assertEquals(FamilyDirectoryState.Members::class.java, vm.members::class.java)
        assertEquals(PendingFamilyActionKind.LEAVE, vm.members.pending?.kind)
        assertEquals(family, vm.members.family)
        val requestId = vm.members.pending?.requestId
        assertNotNull(requestId)

        repo.leaveResult = ApiResult.Success(Unit)
        vm.retryPending()
        advanceUntilIdle()

        assertEquals(2, repo.leaves.size)
        assertEquals(requestId, repo.leaves[0].second)
        assertEquals(requestId, repo.leaves[1].second)
        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
    }

    @Test fun pendingLeaveSurvivesRestartWithNewSavedState() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.leaveResult = ApiResult.Failure(ApiError.Network)
        val saved = savedState(family.id)
        val first = membersVm(saved, repo)
        advanceUntilIdle()
        first.leave()
        advanceUntilIdle()
        val requestId = first.members.pending?.requestId
        assertNotNull(requestId)

        repo.leaveResult = ApiResult.Success(Unit)
        val restarted = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        assertEquals(requestId, restarted.members.pending?.requestId)

        restarted.retryPending()
        advanceUntilIdle()
        assertEquals(2, repo.leaves.size)
        assertEquals(requestId, repo.leaves[1].second)
    }

    @Test fun requestIdConflictClearsPendingInsteadOfRetryingForever() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.leaveResult = ApiResult.Failure(ApiError.Unexpected(409, "REQUEST_ID_CONFLICT"))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.leave()
        advanceUntilIdle()

        assertNull(vm.members.pending)
        assertEquals(UiText(R.string.family_action_conflict), vm.members.message)
        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.leaves.size)
    }

    @Test fun ownerTransferLeaveRequiresAnEligibleMember() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.leave()
        advanceUntilIdle()
        assertTrue(repo.leaves.isEmpty())
        assertEquals(UiText(R.string.family_action_choose_transfer_member), vm.members.message)

        vm.leave("owner")
        advanceUntilIdle()
        assertTrue(repo.leaves.isEmpty())
        assertEquals(UiText(R.string.family_action_choose_transfer_member), vm.members.message)
    }

    @Test fun ownerTransferLeaveSendsTheTargetAndRefetches() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow, member2Row))
        repo.onLeaveSuccess = { repo.families = emptyList() }
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.leave("member")
        advanceUntilIdle()

        assertEquals(1, repo.leaves.size)
        assertEquals("member", repo.leaves[0].third)
        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
    }

    @Test fun ownerDissolveSucceedsAndMemberDissolveIsRejectedLocally() = runTest(dispatcher) {
        val ownerFamily = MyFamily("family", "Home", FamilyRole.OWNER)
        val ownerRepo = FakeRepository(listOf(ownerFamily), listOf(ownerRow, memberRow))
        ownerRepo.onDissolveSuccess = { ownerRepo.families = emptyList() }
        val ownerVm = membersVm(savedState(ownerFamily.id), ownerRepo)
        advanceUntilIdle()
        ownerVm.dissolve()
        advanceUntilIdle()
        assertEquals(1, ownerRepo.dissolves.size)
        assertEquals(FamilyDirectoryState.Unavailable, ownerVm.state.value)

        val memberFamily = MyFamily("family", "Home", FamilyRole.MEMBER)
        val memberRepo = FakeRepository(listOf(memberFamily), listOf(ownerRow, memberRow))
        val memberVm = membersVm(savedState(memberFamily.id), memberRepo)
        advanceUntilIdle()
        memberVm.dissolve()
        advanceUntilIdle()
        assertTrue(memberRepo.dissolves.isEmpty())
        assertEquals(UiText(R.string.family_action_only_owner_dissolve), memberVm.members.message)
    }

    @Test fun ownerRemoveRefetchesAndInvalidRemovalsAreRejectedLocally() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow, member2Row))
        repo.onRemoveSuccess = { repo.members = listOf(ownerRow, member2Row) }
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.removeMember("owner")
        advanceUntilIdle()
        assertTrue(repo.removes.isEmpty())
        assertEquals(UiText(R.string.family_action_invalid_removal), vm.members.message)

        vm.removeMember("member")
        advanceUntilIdle()
        assertEquals(1, repo.removes.size)
        assertEquals("family", repo.removes[0].first)
        assertEquals("member", repo.removes[0].second)
        assertTrue(repo.removes[0].third.isNotBlank())
        assertEquals(listOf(ownerRow, member2Row), vm.members.members)
        assertEquals(listOf(false, true), repo.networkOnlyLists)
        assertEquals(listOf(false, true), repo.memberRefreshes)
        assertNull(vm.members.pending)

        val memberFamily = MyFamily("family", "Home", FamilyRole.MEMBER)
        val memberRepo = FakeRepository(listOf(memberFamily), listOf(ownerRow, memberRow))
        val memberVm = membersVm(savedState(memberFamily.id), memberRepo)
        advanceUntilIdle()
        memberVm.removeMember("member")
        advanceUntilIdle()
        assertTrue(memberRepo.removes.isEmpty())
        assertEquals(UiText(R.string.family_action_only_owner_remove), memberVm.members.message)
    }

    @Test fun offlineRemoveStaysUnconfirmedAndRetryReusesTheSameRequestId() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow, member2Row))
        repo.removeResult = ApiResult.Failure(ApiError.Network)
        repo.onRemoveSuccess = { repo.members = listOf(ownerRow, member2Row) }
        val saved = savedState(family.id)
        val vm = membersVm(saved, repo)
        advanceUntilIdle()

        vm.removeMember("member")
        advanceUntilIdle()

        assertEquals(PendingFamilyActionKind.REMOVE, vm.members.pending?.kind)
        assertEquals("member", vm.members.pending?.targetUserId)
        assertEquals(
            UiText(R.string.family_pending_retry_notice, UiText(R.string.family_pending_remove_label)),
            vm.members.message,
        )
        assertEquals(listOf(ownerRow, memberRow, member2Row), vm.members.members)
        val requestId = vm.members.pending?.requestId
        assertNotNull(requestId)

        repo.removeResult = ApiResult.Success(Unit)
        vm.retryPending()
        advanceUntilIdle()

        assertEquals(2, repo.removes.size)
        assertEquals(requestId, repo.removes[0].third)
        assertEquals(requestId, repo.removes[1].third)
        assertEquals(listOf(ownerRow, member2Row), vm.members.members)
        assertNull(vm.members.pending)
    }

    @Test fun pendingRemoveSurvivesRestartWithNewSavedState() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.removeResult = ApiResult.Failure(ApiError.Network)
        val saved = savedState(family.id)
        val first = membersVm(saved, repo)
        advanceUntilIdle()
        first.removeMember("member")
        advanceUntilIdle()
        val requestId = first.members.pending?.requestId
        assertNotNull(requestId)

        repo.removeResult = ApiResult.Success(Unit)
        val restarted = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        assertEquals(requestId, restarted.members.pending?.requestId)

        restarted.retryPending()
        advanceUntilIdle()
        assertEquals(2, repo.removes.size)
        assertEquals(requestId, repo.removes[1].third)
    }

    @Test fun forbiddenRejectionClearsPendingAndReEnablesActions() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.removeResult = ApiResult.Failure(ApiError.Unexpected(403, "FORBIDDEN"))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.removeMember("member")
        advanceUntilIdle()

        assertNull(vm.members.pending)
        assertEquals(UiText(R.string.family_action_forbidden), vm.members.message)
        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.removes.size)
    }

    @Test fun validationDoesNotExposeServerText() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.removeResult = ApiResult.Failure(ApiError.Validation("server detail"))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.removeMember("member")
        advanceUntilIdle()

        assertNull(vm.members.pending)
        assertEquals(UiText(R.string.family_action_failed), vm.members.message)
    }

    @Test fun savedRequestIdIsReusedOnlyForTheExactSamePendingCommand() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow, member2Row))
        repo.leaveResult = ApiResult.Failure(ApiError.Network)
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        // Offline transfer-leave to "member" persists a pending command.
        vm.leave("member")
        advanceUntilIdle()
        val firstId = vm.members.pending?.requestId
        assertNotNull(firstId)

        // Re-invoking the exact same command reuses the saved request ID.
        vm.leave("member")
        advanceUntilIdle()
        assertEquals(2, repo.leaves.size)
        assertEquals(firstId, repo.leaves[1].second)

        // A different transfer target must not reuse it.
        vm.leave("member2")
        advanceUntilIdle()
        assertEquals(3, repo.leaves.size)
        assertEquals("member2", repo.leaves[2].third)
        assertTrue(repo.leaves[2].second != firstId)

        // A different kind (dissolve) must not reuse the leave ID either.
        val dissolveIdBefore = repo.leaves[2].second
        repo.dissolveResult = ApiResult.Failure(ApiError.Network)
        vm.dissolve()
        advanceUntilIdle()
        assertEquals(1, repo.dissolves.size)
        assertTrue(repo.dissolves[0].second != dissolveIdBefore)
    }

    @Test fun removeRequestIdIsNotReusedForADifferentTarget() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow, member2Row))
        repo.removeResult = ApiResult.Failure(ApiError.Network)
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.removeMember("member")
        advanceUntilIdle()
        val firstId = vm.members.pending?.requestId
        assertNotNull(firstId)

        vm.removeMember("member2")
        advanceUntilIdle()
        assertEquals(2, repo.removes.size)
        assertEquals("member2", repo.removes[1].second)
        assertTrue(repo.removes[1].third != firstId)
    }

    @Test fun successfulLeaveWithFailingRefetchDoesNotResurrectPending() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        // Server confirms the leave (204), but the refetch then fails.
        repo.listError = ApiError.Network
        vm.leave()
        advanceUntilIdle()

        assertEquals(1, repo.leaves.size)
        val error = vm.state.value as FamilyDirectoryState.Error
        val fallback = error.previous as FamilyDirectoryState.Members
        assertNull(fallback.pending)
        assertTrue(!fallback.busy)
        // No retry affordance for the already-confirmed command.
        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.leaves.size)
    }

    @Test fun successfulLeaveWithFailingMembersRefetchDoesNotResurrectPending() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        repo.membersError = ApiError.Network
        vm.leave()
        advanceUntilIdle()

        assertEquals(1, repo.leaves.size)
        val error = vm.state.value as FamilyDirectoryState.Error
        val fallback = error.previous as FamilyDirectoryState.Members
        assertNull(fallback.pending)
        assertTrue(!fallback.busy)
    }

    @Test fun removeConflictClearsPending() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        repo.removeResult = ApiResult.Failure(ApiError.Unexpected(409, "REQUEST_ID_CONFLICT"))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        vm.removeMember("member")
        advanceUntilIdle()

        assertNull(vm.members.pending)
        assertEquals(UiText(R.string.family_action_conflict), vm.members.message)
        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.removes.size)
    }

    @Test fun notFoundWithFailingRefetchClearsPendingAndBusy() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        repo.leaveResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        repo.listError = ApiError.Network

        vm.leave()
        advanceUntilIdle()

        val fallback = (vm.state.value as FamilyDirectoryState.Error).previous as FamilyDirectoryState.Members
        assertNull(fallback.pending)
        assertTrue(!fallback.busy)
        vm.retryPending()
        advanceUntilIdle()
        assertEquals(1, repo.leaves.size)
    }

    @Test fun mutationCancelsAnOlderRefreshAndRefetchesAfterSuccess() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        val olderRefresh = CompletableDeferred<Unit>()
        repo.beforeList = { olderRefresh.await() }
        vm.load()
        runCurrent()
        repo.beforeList = {}
        repo.onLeaveSuccess = { repo.families = emptyList() }

        vm.leave()
        advanceUntilIdle()

        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
        olderRefresh.complete(Unit)
        advanceUntilIdle()
        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
        assertEquals(3, repo.listCalls)
    }

    @Test fun refreshDoesNotReplaceAnInFlightMutation() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        val response = CompletableDeferred<Unit>()
        repo.beforeLeave = { response.await() }
        repo.onLeaveSuccess = { repo.families = emptyList() }
        vm.leave()
        runCurrent()

        vm.load()
        runCurrent()

        assertTrue(vm.members.busy)
        assertEquals(1, repo.listCalls)
        response.complete(Unit)
        advanceUntilIdle()
        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
        assertEquals(2, repo.listCalls)
    }

    @Test fun unreadablePendingStorageBlocksFamilyActions() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        actions.readFails = true
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()

        assertEquals(FamilyDirectoryState.Error(null), vm.state.value)
        vm.leave()
        advanceUntilIdle()
        assertTrue(repo.leaves.isEmpty())
    }

    @Test fun failedPendingWriteKeepsMembershipAndDoesNotSendTheRequest() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        actions.writeFails = true

        vm.leave()
        advanceUntilIdle()

        assertTrue(repo.leaves.isEmpty())
        assertEquals(family, vm.members.family)
        assertNull(vm.members.pending)
        assertTrue(!vm.members.busy)
        assertEquals(UiText(R.string.family_action_storage_unavailable), vm.members.message)
    }

    @Test fun failedPendingClearRetainsTheOriginalRequestForRetryAfterRestart() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.OWNER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        actions.clearFails = true

        vm.removeMember(memberRow.userId)
        advanceUntilIdle()
        val requestId = repo.removes.single().third
        assertEquals(requestId, vm.members.pending?.requestId)

        actions.clearFails = false
        val restarted = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        restarted.retryPending()
        advanceUntilIdle()

        assertEquals(listOf(requestId, requestId), repo.removes.map { it.third })
        assertNull(restarted.members.pending)
        assertTrue(actions.entries.isEmpty())
    }

    @Test fun changingProfileBeforeMutationPreventsSendingTheOldProfilesAction() = runTest(dispatcher) {
        val family = MyFamily("family", "Home", FamilyRole.MEMBER)
        val repo = FakeRepository(listOf(family), listOf(ownerRow, memberRow))
        val vm = membersVm(savedState(family.id), repo)
        advanceUntilIdle()
        actions.profileId = "profile-b"

        vm.leave()
        advanceUntilIdle()

        assertTrue(repo.leaves.isEmpty())
        assertTrue(actions.entries.isEmpty())
    }

    @Test fun manualRefreshRechecksFamilyMembershipBeforeLoadingMembers() = runTest(dispatcher) {
        val family = MyFamily("family-b", "Family B", FamilyRole.OWNER)
        val repository = object : FamilyRepository {
            var memberCalls = 0
            override suspend fun list(networkOnly: Boolean) =
                ApiResult.Success(if (networkOnly) emptyList() else listOf(family))
            override suspend fun create(name: String, requestId: String) = error("Unexpected creation")
            override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
                memberCalls++
                return ApiResult.Success(emptyList())
            }
            override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
            override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
            override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
        }
        val vm = FamilyDirectoryViewModel(savedState(family.id), repository, actions)
        runCurrent()
        assertEquals(FamilyDirectoryState.Members(family, emptyList()), vm.state.value)

        vm.load()
        runCurrent()

        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
        assertEquals(1, repository.memberCalls)
    }
}
