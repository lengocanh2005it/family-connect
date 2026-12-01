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
    private val members = listOf(FamilyMemberDto("u1", "Anna", "OWNER"), FamilyMemberDto("u2", "Binh", "MEMBER"))

    private fun viewModel() = FamilyMembersViewModel(SavedStateHandle(mapOf(FamilyMembersViewModel.ARG_FAMILY_ID to "family-1")), repository)

    @Test fun loadsMembersOfTheFamilyFromTheRoute() = runTest(dispatcher) {
        repository.membersResult = ApiResult.Success(members)
        viewModel().state.test {
            assertEquals(FamilyMembersUiState.Loading, awaitItem())
            assertEquals(FamilyMembersUiState.Content(members), awaitItem())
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
            assertEquals(FamilyMembersUiState.Content(members), awaitItem())
        }
    }

    @Test fun notFoundIsFinalAndNotRetried() = runTest(dispatcher) {
        repository.membersResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(false, (vm.state.value as FamilyMembersUiState.Error).canRetry)
        vm.retry()
        advanceUntilIdle()
        assertEquals(1, repository.memberCalls.size)
    }
}
