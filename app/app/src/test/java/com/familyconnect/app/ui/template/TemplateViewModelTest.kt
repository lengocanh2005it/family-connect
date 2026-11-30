package com.familyconnect.app.ui.template

import app.cash.turbine.test
import com.familyconnect.app.repository.templaterepository.TemplateRepository
import com.familyconnect.app.repository.templaterepository.TemplateRepositoryImpl
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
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
class TemplateViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = mockk<TemplateRepository>()
    private val items = listOf("Lorem ipsum.", "Dolor sit amet.")

    @Test fun initialLoadEmitsLoadingThenContent() = runTest(dispatcher) {
        coEvery { repository.load(any()) } coAnswers { delay(100); items }
        val vm = TemplateViewModel(repository)
        vm.state.test {
            assertEquals(TemplateUiState.Initial, awaitItem())
            vm.load(TemplateRepository.Scenario.Content)
            assertEquals(TemplateUiState.Loading(TemplateUiState.Initial), awaitItem())
            advanceUntilIdle()
            assertEquals(TemplateUiState.Content(items), awaitItem())
        }
    }

    @Test fun emptyResultBecomesEmptyRatherThanError() = runTest(dispatcher) {
        coEvery { repository.load(any()) } returns emptyList()
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.Empty)
        advanceUntilIdle()
        assertEquals(TemplateUiState.Empty, vm.state.value)
    }

    @Test fun initialFailureRetainsInitialBackgroundAndRetryCanRecover() = runTest(dispatcher) {
        coEvery { repository.load(any()) } throws IOException("offline") andThen items
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.TransientError)
        advanceUntilIdle()
        val error = vm.state.value as TemplateUiState.Error
        assertEquals(TemplateUiState.Initial, error.previous)
        assertTrue(error.message.isNotBlank())
        vm.retry()
        assertEquals(TemplateUiState.Loading(TemplateUiState.Initial), vm.state.value)
        advanceUntilIdle()
        assertEquals(TemplateUiState.Content(items), vm.state.value)
        coVerify(exactly = 2) { repository.load(TemplateRepository.Scenario.TransientError) }
    }

    @Test fun refreshFailureAndRepeatedRetryRetainPreviousContent() = runTest(dispatcher) {
        coEvery { repository.load(any()) } returns items andThenThrows IOException("offline") andThenThrows IOException("still offline") andThen listOf("Consectetur.")
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.Content)
        advanceUntilIdle()
        val content = vm.state.value
        vm.load(TemplateRepository.Scenario.TransientError)
        assertEquals(TemplateUiState.Loading(content), vm.state.value)
        advanceUntilIdle()
        assertEquals(content, (vm.state.value as TemplateUiState.Error).previous)
        vm.retry()
        advanceUntilIdle()
        assertEquals(content, (vm.state.value as TemplateUiState.Error).previous)
        vm.retry()
        advanceUntilIdle()
        assertEquals(TemplateUiState.Content(listOf("Consectetur.")), vm.state.value)
    }

    @Test fun failureAfterEmptyKeepsEmptyBackground() = runTest(dispatcher) {
        coEvery { repository.load(any()) } returns emptyList() andThenThrows IOException()
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.Empty)
        advanceUntilIdle()
        vm.load(TemplateRepository.Scenario.TransientError)
        advanceUntilIdle()
        assertEquals(TemplateUiState.Empty, (vm.state.value as TemplateUiState.Error).previous)
    }

    @Test fun repeatedTapsDuringLoadingDoNotStartMoreRequests() = runTest(dispatcher) {
        coEvery { repository.load(any()) } coAnswers { delay(1000); items }
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.Content)
        vm.load(TemplateRepository.Scenario.Empty)
        vm.retry()
        advanceUntilIdle()
        assertEquals(TemplateUiState.Content(items), vm.state.value)
        coVerify(exactly = 1) { repository.load(TemplateRepository.Scenario.Content) }
        coVerify(exactly = 0) { repository.load(TemplateRepository.Scenario.Empty) }
    }

    @Test fun retryWithoutFailureDoesNothing() = runTest(dispatcher) {
        val vm = TemplateViewModel(repository)
        vm.retry()
        advanceUntilIdle()
        assertEquals(TemplateUiState.Initial, vm.state.value)
        coVerify(exactly = 0) { repository.load(any()) }
    }

    @Test fun cancellationDoesNotBecomeError() = runTest(dispatcher) {
        coEvery { repository.load(any()) } returns items andThenThrows CancellationException()
        val vm = TemplateViewModel(repository)
        vm.load(TemplateRepository.Scenario.Content)
        advanceUntilIdle()
        val content = vm.state.value
        vm.load(TemplateRepository.Scenario.Content)
        advanceUntilIdle()
        assertEquals(content, vm.state.value)
    }

    @Test fun fakeRepositoryDemonstratesContentEmptyFailureAndRetry() = runTest(dispatcher) {
        val fake = TemplateRepositoryImpl()
        assertTrue(fake.load(TemplateRepository.Scenario.Content).isNotEmpty())
        assertTrue(fake.load(TemplateRepository.Scenario.Empty).isEmpty())
        try {
            fake.load(TemplateRepository.Scenario.TransientError)
            fail("First transient request must fail")
        } catch (_: IOException) {
            assertTrue(fake.load(TemplateRepository.Scenario.TransientError).isNotEmpty())
        }
    }
}
