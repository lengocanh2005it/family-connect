package com.familyconnect.app.ui.auth

import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.testing.FakeAuthRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import app.cash.turbine.test
import com.familyconnect.app.testing.nextTestText
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    @Test
    fun emailEmitsRandomEditsButDoesNotRepeatIdenticalValues() = runTest {
        val vm = LoginViewModel(SavedStateHandle(), FakeAuthRepository())
        val random = Random(1201)
        vm.email.test {
            assertEquals("", awaitItem())
            repeat(30) { index ->
                val email = "${random.nextTestText(20)}$index@example.com"
                vm.updateEmail(email)
                assertEquals(email, awaitItem())
                vm.updateEmail(email)
                expectNoEvents()
            }
            vm.updateEmail("")
            assertEquals("", awaitItem())
        }
    }

    @Test
    fun recreationRetainsEmailButNeverPersistsPassword() {
        val random = Random(1202)
        repeat(30) { index ->
            val state = SavedStateHandle()
            val vm = LoginViewModel(state, FakeAuthRepository())
            val email = "user$index@example.com"
            vm.updateEmail(email)
            vm.updatePassword(random.nextTestText(random.nextInt(1, 100)))

            val restored = LoginViewModel(state, FakeAuthRepository())
            assertEquals(email, restored.email.value)
            assertEquals("", restored.password)
            assertFalse(state.contains("password"))
            assertEquals(setOf("email"), state.keys())
        }
    }

    @Test
    fun emailWrittenByRegisterIntoTheEntryStateIsPrefilled() = runTest {
        val state = SavedStateHandle()
        val vm = LoginViewModel(state, FakeAuthRepository())
        vm.email.test {
            assertEquals("", awaitItem())
            state["email"] = "new.user@example.com"
            assertEquals("new.user@example.com", awaitItem())
        }
        assertEquals("", vm.password)
    }

    @Test
    fun clearingPasswordDoesNotChangeEmailOrOtherInstances() {
        val first = LoginViewModel(SavedStateHandle(), FakeAuthRepository())
        val second = LoginViewModel(SavedStateHandle(), FakeAuthRepository())
        first.updateEmail("lorem@example.com")
        first.updatePassword("Lorem ipsum")
        first.updatePassword("")

        assertEquals("", first.password)
        assertEquals("lorem@example.com", first.email.value)
        assertEquals("", second.email.value)
        assertEquals("", second.password)
    }

    @Test fun signInTrimsEmailPreservesPasswordAndIgnoresDuplicateTaps() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<Unit>>()
        val repository = FakeAuthRepository().apply { login = { response.await() } }
        val vm = LoginViewModel(SavedStateHandle(), repository)
        vm.updateEmail("  test@example.com  ")
        vm.updatePassword("  synthetic password  ")
        vm.state.test {
            assertEquals(LoginUiState.Idle, awaitItem())
            vm.signIn()
            assertEquals(LoginUiState.Submitting, awaitItem())
            vm.signIn()
            runCurrent()
            assertEquals(1, repository.signInCalls)
            assertEquals("test@example.com", repository.email)
            assertEquals("  synthetic password  ", repository.password)
            response.complete(ApiResult.Success(Unit))
            assertEquals(LoginUiState.SignedIn, awaitItem())
        }
    }

    @Test fun signInFailureCanBeDismissedAndRetried() = runTest(dispatcher) {
        val repository = FakeAuthRepository().apply { login = { ApiResult.Failure(ApiError.Unauthorized) } }
        val vm = LoginViewModel(SavedStateHandle(), repository)
        vm.state.test {
            assertEquals(LoginUiState.Idle, awaitItem())
            vm.signIn()
            assertEquals(LoginUiState.Submitting, awaitItem())
            assertEquals(LoginUiState.Failed(ApiError.Unauthorized), awaitItem())
            vm.errorShown()
            assertEquals(LoginUiState.Idle, awaitItem())
            repository.login = { ApiResult.Success(Unit) }
            vm.signIn()
            assertEquals(LoginUiState.Submitting, awaitItem())
            assertEquals(LoginUiState.SignedIn, awaitItem())
        }
    }
}
