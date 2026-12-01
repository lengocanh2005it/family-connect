package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.testing.FakeFamilyRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class CreateGroupViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeFamilyRepository()

    @Test fun nameIsCappedAt60Characters() = runTest(dispatcher) {
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.name.test {
            assertEquals("", awaitItem())
            vm.updateName("a".repeat(80))
            assertEquals("a".repeat(60), awaitItem())
        }
    }

    @Test fun createSendsTrimmedNameAndEmitsCreated() = runTest(dispatcher) {
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("  Nguyen family ")
        vm.state.test {
            assertEquals(CreateFamilyUiState.Editing, awaitItem())
            vm.create()
            assertEquals(CreateFamilyUiState.Submitting, awaitItem())
            val created = awaitItem()
            val (name, requestId) = repository.createCalls.single()
            assertEquals("Nguyen family", name)
            assertEquals(CreateFamilyUiState.Created("family-$requestId"), created)
        }
    }

    @Test fun blankNameAndDoubleTapSendNothingExtra() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        repository.createResult = { name, id -> gate.await(); ApiResult.Success(FamilyDto(id, name)) }
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("   ")
        vm.create()
        advanceUntilIdle()
        assertEquals(0, repository.createCalls.size)

        vm.updateName("Family")
        vm.create()
        vm.create()
        advanceUntilIdle()
        assertEquals(1, repository.createCalls.size)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repository.createCalls.size)
    }

    @Test fun retryAfterNetworkFailureReusesTheSameRequestId() = runTest(dispatcher) {
        repository.createResult = { _, _ -> ApiResult.Failure(ApiError.Network) }
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("Family")
        vm.state.test {
            assertEquals(CreateFamilyUiState.Editing, awaitItem())
            vm.create()
            assertEquals(CreateFamilyUiState.Submitting, awaitItem())
            assertEquals(true, awaitItem() is CreateFamilyUiState.Failed)

            repository.createResult = { name, id -> ApiResult.Success(FamilyDto(id, name)) }
            vm.create()
            assertEquals(CreateFamilyUiState.Submitting, awaitItem())
            assertEquals(true, awaitItem() is CreateFamilyUiState.Created)
        }
        val (first, second) = repository.createCalls
        assertEquals(first, second)
    }

    @Test fun requestIdSurvivesProcessDeathForTheSameName() = runTest(dispatcher) {
        repository.createResult = { _, _ -> ApiResult.Failure(ApiError.Network) }
        val saved = SavedStateHandle()
        CreateGroupViewModel(saved, repository).apply { updateName("Family"); create() }
        advanceUntilIdle()

        val restored = CreateGroupViewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }), repository)
        assertEquals("Family", restored.name.value)
        restored.create()
        advanceUntilIdle()
        assertEquals(repository.createCalls[0].second, repository.createCalls[1].second)
    }

    @Test fun changedNameOrConflictStartsANewCreateAction() = runTest(dispatcher) {
        repository.createResult = { _, _ -> ApiResult.Failure(ApiError.Network) }
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("Family")
        vm.create()
        advanceUntilIdle()
        vm.updateName("Family 2")
        vm.create()
        advanceUntilIdle()
        assertNotEquals(repository.createCalls[0].second, repository.createCalls[1].second)

        repository.createResult = { _, _ -> ApiResult.Failure(ApiError.Unexpected(409, "REQUEST_ID_CONFLICT")) }
        vm.create()
        advanceUntilIdle()
        vm.create()
        advanceUntilIdle()
        assertNotEquals(repository.createCalls[2].second, repository.createCalls[3].second)
    }
}
