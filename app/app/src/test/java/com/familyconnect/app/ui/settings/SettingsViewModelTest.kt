package com.familyconnect.app.ui.settings

import app.cash.turbine.test
import com.familyconnect.app.testing.FakeAuthRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsViewModelTest {
    @Test fun signOutDelegatesOnceAndDisablesDuplicateRequests() = runTest {
        val repository = FakeAuthRepository()
        val vm = SettingsViewModel(repository)
        vm.signingOut.test {
            assertEquals(false, awaitItem())
            vm.signOut()
            assertEquals(true, awaitItem())
            vm.signOut()
            expectNoEvents()
            assertEquals(1, repository.signOutCalls)
        }
    }
}
