package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DirectConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.testing.FakeChatRepository
import com.familyconnect.app.testing.FakeRealtimeEvents
import com.familyconnect.app.testing.messageHint
import com.familyconnect.app.testing.ME
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val realtime = FakeRealtimeEvents()
    private val home = MyFamilyResponse("family-1", "Home", "OWNER")
    private val grandma = MyFamilyResponse("family-2", "Grandma's", "MEMBER")

    private fun member(id: String, name: String) = FamilyMemberResponse(id, name, "MEMBER")
    private fun dm(id: String, peer: String) = DirectConversationResponse(id, "family-1", "DIRECT", "2026-12-01T10:00:00Z", peer)

    private fun repository() = FakeChatRepository().apply {
        familyList = ApiResult.Success(listOf(home, grandma))
        memberList = { listOf(member(ME, "Me"), member("mom", "Mom"), member("dad", "Dad")).let { ApiResult.Success(it) } }
        directList = { ApiResult.Success(listOf(dm("dm-mom", "mom"), dm("dm-gone", "left"))) }
    }

    private fun MessagesViewModel.loaded(): MessagesUiState.Ready { load(); dispatcher.scheduler.runCurrent(); return state.value as MessagesUiState.Ready }

    @Test fun showsTheFirstFamilyGroupThenDmsThenMembersWithoutADm() = runTest(dispatcher) {
        val vm = MessagesViewModel(SavedStateHandle(), repository(), realtime.dispatcher)
        vm.state.test {
            assertEquals(MessagesUiState.Loading, awaitItem())
            vm.load()
            val ready = awaitItem() as MessagesUiState.Ready
            assertEquals(home.id, ready.family.id)
            assertEquals(2, ready.families.size)
            assertEquals("group-family-1", ready.groupConversationId)
            assertEquals(listOf(DirectRow("dm-mom", "Mom"), DirectRow("dm-gone", "Former member")), ready.directs)
            assertEquals(listOf(MemberRow("dad", "Dad")), ready.members)
        }
    }

    @Test fun noFamilyShowsTheEmptyState() = runTest(dispatcher) {
        val vm = MessagesViewModel(SavedStateHandle(), FakeChatRepository(), realtime.dispatcher)
        vm.load()
        runCurrent()
        assertEquals(MessagesUiState.NoFamily, vm.state.value)
    }

    @Test fun anyFailedCallFailsTheLoadAndCanBeRetried() = runTest(dispatcher) {
        val repository = repository().apply { directList = { ApiResult.Failure(ApiError.Network) } }
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        vm.load()
        runCurrent()
        assertEquals(MessagesUiState.Failed(ApiError.Network), vm.state.value)
        repository.directList = { ApiResult.Success(emptyList()) }
        vm.load()
        runCurrent()
        assertEquals(emptyList<DirectRow>(), (vm.state.value as MessagesUiState.Ready).directs)
    }

    @Test fun selectingAFamilyLoadsItsChatsAndIsRemembered() = runTest(dispatcher) {
        val state = SavedStateHandle()
        val vm = MessagesViewModel(state, repository(), realtime.dispatcher)
        vm.loaded()
        vm.selectFamily(grandma.id)
        runCurrent()
        assertEquals("group-family-2", (vm.state.value as MessagesUiState.Ready).groupConversationId)
        assertEquals(grandma.id, MessagesViewModel(state, repository(), realtime.dispatcher).loaded().family.id)
    }

    @Test fun openingTheGroupOrADmEmitsItsConversation() = runTest(dispatcher) {
        val vm = MessagesViewModel(SavedStateHandle(), repository(), realtime.dispatcher)
        val ready = vm.loaded()
        vm.openChat.test {
            vm.openGroup()
            assertEquals(OpenChat("group-family-1", "Home"), awaitItem())
            vm.openDirect(ready.directs.first())
            assertEquals(OpenChat("dm-mom", "Mom"), awaitItem())
        }
    }

    @Test fun startingADmGetsOrCreatesItOnceThenOpensIt() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<String>>()
        val repository = repository().apply { openDirect = { _, _ -> response.await() } }
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        val dad = vm.loaded().members.single()
        vm.openChat.test {
            vm.startDirect(dad)
            vm.startDirect(dad)
            runCurrent()
            assertEquals(true, (vm.state.value as MessagesUiState.Ready).opening)
            response.complete(ApiResult.Success("dm-dad"))
            assertEquals(OpenChat("dm-dad", "Dad"), awaitItem())
        }
        assertEquals(listOf("family-1" to "dad"), repository.opened)
        assertEquals(false, (vm.state.value as MessagesUiState.Ready).opening)
    }

    @Test fun aFailedDmStartShowsAnError() = runTest(dispatcher) {
        val repository = repository().apply { openDirect = { _, _ -> ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) } }
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        val dad = vm.loaded().members.single()
        vm.startDirect(dad)
        runCurrent()
        val ready = vm.state.value as MessagesUiState.Ready
        assertEquals(true, ready.openFailed)
        assertEquals(false, ready.opening)
    }

    @Test fun aMessageHintInTheShownFamilyReloadsTheListInPlace() = runTest(dispatcher) {
        val repository = repository()
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        vm.loaded()
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        // Dad started a DM with me: it moves from "members" to "directs".
        repository.directList = { ApiResult.Success(listOf(dm("dm-dad", "dad"), dm("dm-mom", "mom"))) }
        vm.state.test {
            awaitItem()
            realtime.hint(messageHint("dm-dad", "m1", familyId = home.id))
            val ready = awaitItem() as MessagesUiState.Ready
            assertEquals(listOf(DirectRow("dm-dad", "Dad"), DirectRow("dm-mom", "Mom")), ready.directs)
            assertEquals(emptyList<MemberRow>(), ready.members)
        }
    }

    @Test fun aMessageHintInAnotherFamilyIsIgnored() = runTest(dispatcher) {
        val repository = repository()
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        val before = vm.loaded()
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        repository.directList = { ApiResult.Success(emptyList()) }
        realtime.hint(messageHint("group-family-2", "m1", familyId = grandma.id))
        runCurrent()
        assertEquals(before, vm.state.value)
    }

    @Test fun aReloadStillInFlightNeverUndoesAFamilySwitch() = runTest(dispatcher) {
        val repository = repository()
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        vm.loaded()
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        // A hint reloads the shown family (Home); its members call is slow.
        val slowHome = CompletableDeferred<Unit>()
        val members = repository.memberList
        repository.memberList = { familyId -> if (familyId == home.id) slowHome.await(); members(familyId) }
        realtime.hint(messageHint("group-family-1", "m1", familyId = home.id))
        runCurrent()
        // Meanwhile the user switches to Grandma's, which loads at once.
        vm.selectFamily(grandma.id)
        runCurrent()
        assertEquals(grandma.id, (vm.state.value as MessagesUiState.Ready).family.id)

        slowHome.complete(Unit)
        runCurrent()
        assertEquals(grandma.id, (vm.state.value as MessagesUiState.Ready).family.id)
    }

    @Test fun aTabReloadStillInFlightNeverUndoesAFamilySwitch() = runTest(dispatcher) {
        val repository = repository()
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        vm.loaded()
        val slowHome = CompletableDeferred<Unit>()
        val members = repository.memberList
        repository.memberList = { familyId -> if (familyId == home.id) slowHome.await(); members(familyId) }
        vm.load()
        runCurrent()
        vm.selectFamily(grandma.id)
        runCurrent()
        slowHome.complete(Unit)
        runCurrent()
        assertEquals(grandma.id, (vm.state.value as MessagesUiState.Ready).family.id)
    }

    @Test fun refetchEverythingReloadsAndAFailedReloadKeepsTheList() = runTest(dispatcher) {
        val repository = repository()
        val vm = MessagesViewModel(SavedStateHandle(), repository, realtime.dispatcher)
        val before = vm.loaded()
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        repository.directList = { ApiResult.Failure(ApiError.Network) }
        realtime.ready()
        runCurrent()
        assertEquals(before, vm.state.value)
        repository.directList = { ApiResult.Success(emptyList()) }
        realtime.ready()
        runCurrent()
        assertEquals(emptyList<DirectRow>(), (vm.state.value as MessagesUiState.Ready).directs)
    }
}
