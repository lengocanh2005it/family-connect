package com.familyconnect.app.ui.home.share

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepositoryImpl
import com.familyconnect.app.testing.FakeProfileSource
import com.familyconnect.app.testing.FakeShareApi
import com.familyconnect.app.testing.FakeShareSessionRepository
import com.familyconnect.app.testing.FixedFixSource
import com.familyconnect.app.testing.MemoryActiveShareStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class SharingStatusViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val now = Instant.parse("2026-11-28T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val sessions = FakeShareSessionRepository()
    private val share = ActiveShare("share-1", "u1", "family-1", now.plusSeconds(600))

    @Test fun stopEndsTheShare() = runTest(dispatcher) {
        sessions.activeShare.value = share
        val vm = SharingStatusViewModel(sessions, clock)
        vm.state.test {
            assertEquals(SharingStatusUiState.NotSharing, awaitItem())
            assertEquals(SharingStatusUiState.Sharing(share), awaitItem())
            vm.stopSharing()
            assertEquals(SharingStatusUiState.Sharing(share, stopping = true), awaitItem())
            assertEquals(SharingStatusUiState.NotSharing, awaitItem())
        }
        assertEquals(1, sessions.stopCalls)
    }

    @Test fun failedStopKeepsTheButtonAndCanBeRetried() = runTest(dispatcher) {
        sessions.activeShare.value = share
        sessions.stopResult = { ApiResult.Failure(ApiError.Network) }
        val vm = SharingStatusViewModel(sessions, clock)
        runCurrent()
        vm.stopSharing()
        vm.stopSharing()
        runCurrent()
        assertNotNull((vm.state.value as SharingStatusUiState.Sharing).stopError)
        assertEquals(1, sessions.stopCalls)

        sessions.stopResult = { ApiResult.Success(Unit) }
        vm.stopSharing()
        runCurrent()
        assertEquals(SharingStatusUiState.NotSharing, vm.state.value)
    }

    @Test fun shareIsForgottenAtExpiry() = runTest(dispatcher) {
        sessions.activeShare.value = share
        val vm = SharingStatusViewModel(sessions, clock)
        advanceTimeBy(599_000)
        assertEquals(SharingStatusUiState.Sharing(share), vm.state.value)
        advanceUntilIdle()
        assertEquals(listOf("share-1"), sessions.expired)
        assertEquals(SharingStatusUiState.NotSharing, vm.state.value)
    }

    @Test fun stopBarComesBackAfterTheProcessIsRecreated() = runTest(dispatcher) {
        val restored = FakeShareSessionRepository(saved = share)
        val vm = SharingStatusViewModel(restored, clock)
        runCurrent()
        assertEquals(SharingStatusUiState.Sharing(share), vm.state.value)
    }

    @Test fun anotherProfilesSavedShareShowsNoStopBar() = runTest(dispatcher) {
        val store = MemoryActiveShareStore().apply { share = ActiveShare("share-a", "profile-a", "family-1", now.plusSeconds(600)) }
        val api = FakeShareApi()
        val repository = ShareSessionRepositoryImpl(api, FixedFixSource(sessions.fix), store, FakeProfileSource("profile-b"), clock)
        val vm = SharingStatusViewModel(repository, clock)
        runCurrent()
        assertEquals(SharingStatusUiState.NotSharing, vm.state.value)
        assertNull(store.share)
        assertEquals(emptyList<String>(), api.stopped)
    }
}
