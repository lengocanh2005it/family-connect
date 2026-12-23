package com.familyconnect.app.ui.auth

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.RegisteredProfile
import com.familyconnect.app.testing.FakeAuthRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class RegisterViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val validPassword = "correct horse battery"

    private fun viewModel(repository: FakeAuthRepository = FakeAuthRepository(), state: SavedStateHandle = SavedStateHandle()) =
        RegisterViewModel(state, repository).apply {
            updateDisplayName("  Synthetic User  ")
            updateEmail("  Test.User@Example.COM ")
            updatePassword(validPassword)
        }

    @Test fun registerSendsNormalizedFieldsAndOpensSignInWithEmail() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<RegisteredProfile>>()
        val repository = FakeAuthRepository().apply { registration = { response.await() } }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(RegisterUiState.Editing(), awaitItem())
            vm.register()
            assertEquals(RegisterUiState.Submitting, awaitItem())
            vm.register()
            runCurrent()
            assertEquals(1, repository.registerCalls)
            assertEquals("test.user@example.com", repository.email)
            assertEquals("Synthetic User", repository.displayName)
            assertEquals(validPassword, repository.password)
            response.complete(ApiResult.Success(RegisteredProfile("id")))
            assertEquals(RegisterUiState.Registered("test.user@example.com"), awaitItem())
        }
        assertEquals(0, repository.signInCalls)
    }

    @Test fun invalidFieldsAreReportedWithoutCallingTheServer() = runTest(dispatcher) {
        val repository = FakeAuthRepository()
        val vm = RegisterViewModel(SavedStateHandle(), repository)
        vm.updateEmail("not-an-email")
        vm.updateDisplayName("   ")
        vm.updatePassword("short pass")
        vm.register()
        runCurrent()
        assertEquals(
            RegisterUiState.Editing(
                RegisterFieldErrors(
                    email = AuthFieldError.EmailInvalid,
                    displayName = AuthFieldError.DisplayNameRequired,
                    password = AuthFieldError.PasswordTooShort,
                ),
            ),
            vm.state.value,
        )
        assertEquals(0, repository.registerCalls)

        vm.updatePassword(validPassword)
        assertEquals(AuthFieldError.EmailInvalid, (vm.state.value as RegisterUiState.Editing).errors.email)
        assertEquals(null, (vm.state.value as RegisterUiState.Editing).errors.password)
    }

    @Test fun duplicateEmailBecomesAnEmailFieldErrorThatClearsOnEdit() = runTest(dispatcher) {
        val repository = FakeAuthRepository().apply { registration = { ApiResult.Failure(ApiError.EmailAlreadyExists) } }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(RegisterUiState.Editing(), awaitItem())
            vm.register()
            assertEquals(RegisterUiState.Submitting, awaitItem())
            assertEquals(RegisterUiState.Editing(RegisterFieldErrors(email = AuthFieldError.EmailTaken)), awaitItem())
            vm.updateEmail("other@example.com")
            assertEquals(RegisterUiState.Editing(), awaitItem())
        }
    }

    @Test fun otherFailuresAreShownOnceAndCanBeRetried() = runTest(dispatcher) {
        val repository = FakeAuthRepository().apply { registration = { ApiResult.Failure(ApiError.Network) } }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(RegisterUiState.Editing(), awaitItem())
            vm.register()
            assertEquals(RegisterUiState.Submitting, awaitItem())
            assertEquals(RegisterUiState.Failed(ApiError.Network), awaitItem())
            vm.errorShown()
            assertEquals(RegisterUiState.Editing(), awaitItem())
            repository.registration = { ApiResult.Success(RegisteredProfile("id")) }
            vm.register()
            assertEquals(RegisterUiState.Submitting, awaitItem())
            assertEquals(RegisterUiState.Registered("test.user@example.com"), awaitItem())
        }
        assertEquals(2, repository.registerCalls)
    }

    @Test fun recreationKeepsEmailAndNameButNeverPersistsPassword() {
        val state = SavedStateHandle()
        viewModel(state = state)
        val restored = RegisterViewModel(state, FakeAuthRepository())
        assertEquals("  Test.User@Example.COM ", restored.email.value)
        assertEquals("  Synthetic User  ", restored.displayName.value)
        assertEquals("", restored.password)
        assertFalse(state.contains("password"))
    }

    @Test fun errorMessagesCoverEveryFailureTheServerDocuments() {
        // Verify the mapping produces distinct, non-zero resource ids.
        // We cannot compare raw R ids across test/main builds; we check the mapping structure.
        val emailTaken = ApiError.EmailAlreadyExists.registerMessage()
        assertTrue(emailTaken.id != 0)
        assertTrue(emailTaken.args.isEmpty())

        val unauthorized = ApiError.Unauthorized.loginMessage()
        assertTrue(unauthorized.id != 0)
        assertTrue(unauthorized.id != emailTaken.id)

        assertEquals(ApiError.Network.loginMessage(), ApiError.Network.registerMessage())

        val validationNull = ApiError.Validation(null).registerMessage()
        assertTrue(validationNull.id != 0)
        assertTrue(validationNull.id != emailTaken.id)

        // ApiError.Validation must never yield the server's text.
        val validation = ApiError.Validation("server text")
        assertTrue(validation.loginMessage().id != 0)
        assertTrue(validation.registerMessage().id != 0)
        // The server text must not appear in the args either.
        assertFalse(validation.loginMessage().args.contains("server text"))
        assertFalse(validation.registerMessage().args.contains("server text"))
    }
}
