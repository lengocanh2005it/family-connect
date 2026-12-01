package com.familyconnect.app.ui.settings

import app.cash.turbine.test
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.testing.FakeAuthRepository
import com.familyconnect.app.testing.FakeShareSessionRepository
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    @Test fun signOutDelegatesOnceAndDisablesDuplicateRequests() = runTest(dispatcher) {
        val repository = FakeAuthRepository()
        val vm = SettingsViewModel(repository, FakeShareSessionRepository())
        vm.signingOut.test {
            assertEquals(false, awaitItem())
            vm.signOut()
            assertEquals(true, awaitItem())
            vm.signOut()
            advanceUntilIdle()
            expectNoEvents()
            assertEquals(1, repository.signOutCalls)
        }
    }

    @Test fun signOutStopsTheActiveShareBeforeEndingTheSession() = runTest(dispatcher) {
        val shares = FakeShareSessionRepository(saved = ActiveShare("share-1", "u1", "family-1", Instant.parse("2030-01-01T00:00:00Z")))
        shares.restore()
        var stoppedBeforeSignOut: Boolean? = null
        val auth = object : com.familyconnect.app.repository.authrepository.AuthRepository by FakeAuthRepository() {
            override fun signOut() {
                stoppedBeforeSignOut = shares.log == listOf("stopForSignOut") && shares.activeShare.value == null
            }
        }
        SettingsViewModel(auth, shares).signOut()
        advanceUntilIdle()
        assertEquals(true, stoppedBeforeSignOut)
        assertNull(shares.saved)
    }
}
