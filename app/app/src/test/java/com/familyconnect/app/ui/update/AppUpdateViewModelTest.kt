package com.familyconnect.app.ui.update

import app.cash.turbine.test
import com.familyconnect.app.core.update.AppUpdateGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val gate = AppUpdateGate()

    @Test fun supportedBuildShowsNothingUntilTheServerAnswers426() = runTest(dispatcher) {
        val vm = AppUpdateViewModel(gate)
        vm.state.test {
            assertEquals(AppUpdateUiState.Hidden, awaitItem())
            gate.updateRequired("1.2.0")
            assertEquals(AppUpdateUiState.Blocking("1.2.0"), awaitItem())
        }
    }

    @Test fun gateRaisedBeforeScreenOpensStartsBlocking() = runTest(dispatcher) {
        gate.updateRequired("1.2.0")
        assertEquals(AppUpdateUiState.Blocking("1.2.0"), AppUpdateViewModel(gate).state.value)
    }

    @Test fun viewSavedDataKeepsCachedScreensReadableBehindABanner() = runTest(dispatcher) {
        gate.updateRequired("1.2.0")
        val vm = AppUpdateViewModel(gate)
        vm.state.test {
            assertEquals(AppUpdateUiState.Blocking("1.2.0"), awaitItem())
            vm.viewSavedData()
            assertEquals(AppUpdateUiState.ReadOnly("1.2.0"), awaitItem())
            gate.updateRequired("1.3.0")
            assertEquals(AppUpdateUiState.ReadOnly("1.3.0"), awaitItem())
            vm.showUpdateScreen()
            assertEquals(AppUpdateUiState.Blocking("1.3.0"), awaitItem())
        }
    }

    @Test fun viewSavedDataDoesNothingOnASupportedBuild() = runTest(dispatcher) {
        val vm = AppUpdateViewModel(gate)
        vm.viewSavedData()
        gate.updateRequired(null)
        assertEquals(AppUpdateUiState.Blocking(null), vm.state.value)
    }
}
