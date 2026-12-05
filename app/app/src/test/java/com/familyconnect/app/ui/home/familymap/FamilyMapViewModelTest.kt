package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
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

    @Test fun visibleMapRefreshesAndRemovesRevokedLocations() = runTest(dispatcher) {
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        val refresh = backgroundScope.launch { vm.refreshWhileVisible() }
        advanceTimeBy(101)
        runCurrent()
        assertEquals(FamilyMapUiState.Content(members), vm.state.value)
        repository.result = emptyList()
        advanceTimeBy(15_100)
        runCurrent()
        assertEquals(FamilyMapUiState.Content(emptyList()), vm.state.value)
        assertEquals(2, repository.calls)
        refresh.cancel()
        runCurrent()
        assertEquals(FamilyMapUiState.Loading, vm.state.value)
        val calls = repository.calls
        advanceTimeBy(30_000)
        assertEquals(calls, repository.calls)
    }

    @Test fun refreshFailureClearsCachedLocationsAndResumeReloads() = runTest(dispatcher) {
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        val refresh = backgroundScope.launch { vm.refreshWhileVisible() }
        advanceTimeBy(101)
        runCurrent()
        repository.failure = IOException("offline")
        advanceTimeBy(15_100)
        runCurrent()
        assertEquals(FamilyMapUiState.Error, vm.state.value)
        refresh.cancel()
        runCurrent()
        repository.failure = null
        backgroundScope.launch { vm.refreshWhileVisible() }
        advanceTimeBy(101)
        runCurrent()
        assertEquals(FamilyMapUiState.Content(members), vm.state.value)
    }

    @Test fun leavingDuringRefreshCancelsInFlightResult() = runTest(dispatcher) {
        val vm = FamilyMapViewModel(repository, SavedStateHandle())
        val refresh = backgroundScope.launch { vm.refreshWhileVisible() }
        runCurrent()
        refresh.cancel()
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals(FamilyMapUiState.Loading, vm.state.value)
    }

    private inner class FakeRepository : FamilyMapRepository {
        var calls = 0
        var failure: Exception? = null
        var result = members
        override suspend fun loadMembers(): List<MemberPin> {
            calls++
            delay(100)
            failure?.let { throw it }
            return result
        }
    }
}
