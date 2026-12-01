package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyMapViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val members = listOf(MemberPin("member", "Member"))
    private val live = MemberPin("live", "Live", latitude = 1.0, longitude = 2.0, freshness = Freshness.FRESH)
    private val repository = FakeRepository()

    @Test fun initialLoadAndRepeatedLoadUseOneRequest() = runTest(dispatcher) {
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        vm.state.test {
            assertEquals(FamilyMapUiState.Loading, awaitItem())
            vm.load()
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(members), awaitItem())
            assertEquals(1, repository.calls)
        }
    }

    @Test fun failedLoadCanBeRetried() = runTest(dispatcher) {
        repository.failure = IOException("offline")
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        vm.state.test {
            assertEquals(FamilyMapUiState.Loading, awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Error, awaitItem())
            repository.failure = null
            vm.load()
            assertEquals(FamilyMapUiState.Loading, awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(members), awaitItem())
        }
    }

    @Test fun selectionIsSavedRestoredAndCleared() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = FamilyMapViewModel(repository, saved)
        vm.selectedUserId.test {
            assertNull(awaitItem())
            vm.select("member")
            assertEquals("member", awaitItem())
            val restored = FamilyMapViewModel(repository, SavedStateHandle(mapOf("selectedUserId" to saved.get<String>("selectedUserId"))))
            assertEquals("member", restored.selectedUserId.value)
            vm.select(null)
            assertNull(awaitItem())
        }
        advanceUntilIdle()
    }

    @Test fun cancellationDoesNotBecomeErrorAndAllowsAnotherLoad() = runTest(dispatcher) {
        repository.failure = CancellationException()
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        advanceUntilIdle()
        assertEquals(FamilyMapUiState.Loading, vm.state.value)
        repository.failure = null
        vm.load()
        advanceUntilIdle()
        assertEquals(FamilyMapUiState.Content(members), vm.state.value)
    }

    @Test fun refreshKeepsContentVisibleAndShowsNewServerFreshness() = runTest(dispatcher) {
        repository.result = listOf(live)
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        vm.state.test {
            assertEquals(FamilyMapUiState.Loading, awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(listOf(live)), awaitItem())
            repository.result = listOf(live.copy(freshness = Freshness.STALE))
            vm.refresh()
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(listOf(live.copy(freshness = Freshness.STALE))), awaitItem())
        }
    }

    @Test fun failedRefreshKeepsMembersButNoLongerCallsAnyoneLive() = runTest(dispatcher) {
        val off = MemberPin("off", "Off", freshness = Freshness.SHARING_OFF)
        repository.result = listOf(live, off)
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        vm.state.test {
            assertEquals(FamilyMapUiState.Loading, awaitItem())
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(listOf(live, off)), awaitItem())
            repository.failure = IOException("offline")
            vm.refresh()
            advanceUntilIdle()
            assertEquals(FamilyMapUiState.Content(listOf(live.copy(freshness = Freshness.STALE), off)), awaitItem())
        }
    }

    @Test fun refreshBeforeFirstContentShowsLoading() = runTest(dispatcher) {
        repository.failure = IOException("offline")
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        advanceUntilIdle()
        assertEquals(FamilyMapUiState.Error, vm.state.value)
        repository.failure = null
        vm.refresh()
        assertEquals(FamilyMapUiState.Loading, vm.state.value)
        advanceUntilIdle()
        assertEquals(FamilyMapUiState.Content(members), vm.state.value)
    }

    @Test fun autoRefreshPollsEveryIntervalOnlyWhileStarted() = runTest(dispatcher) {
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        advanceUntilIdle()
        assertEquals(1, repository.calls)
        vm.startAutoRefresh()
        vm.startAutoRefresh()
        advanceTimeBy(1_000)
        assertEquals(2, repository.calls)
        advanceTimeBy(FamilyMapViewModel.REFRESH_INTERVAL_MS)
        assertEquals(3, repository.calls)
        vm.stopAutoRefresh()
        advanceTimeBy(FamilyMapViewModel.REFRESH_INTERVAL_MS * 3)
        assertEquals(3, repository.calls)
    }

    private inner class FakeRepository : FamilyMapRepository {
        var calls = 0
        var failure: Exception? = null
        var result: List<MemberPin> = members
        override suspend fun loadMembers(): List<MemberPin> {
            calls++
            delay(100)
            failure?.let { throw it }
            return result
        }
    }
}
