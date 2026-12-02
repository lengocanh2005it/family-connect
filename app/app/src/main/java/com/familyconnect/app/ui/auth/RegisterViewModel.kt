package com.familyconnect.app.ui.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.authrepository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class RegisterFieldErrors(
    val email: AuthFieldError? = null,
    val displayName: AuthFieldError? = null,
    val password: AuthFieldError? = null,
) {
    val isEmpty get() = email == null && displayName == null && password == null
}

internal sealed interface RegisterUiState {
    data class Editing(val errors: RegisterFieldErrors = RegisterFieldErrors()) : RegisterUiState
    data object Submitting : RegisterUiState
    /** The Profile exists; open sign-in with [email] prefilled. */
    data class Registered(val email: String) : RegisterUiState
    data class Failed(val error: ApiError) : RegisterUiState
}

@HiltViewModel
internal class RegisterViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: AuthRepository,
) : ViewModel() {
    val email = savedState.getStateFlow(EMAIL, "")
    val displayName = savedState.getStateFlow(DISPLAY_NAME, "")
    var password by mutableStateOf("")
        private set
    private val _state = MutableStateFlow<RegisterUiState>(RegisterUiState.Editing())
    val state = _state.asStateFlow()

    fun updateEmail(value: String) {
        savedState[EMAIL] = value
        clearError { it.copy(email = null) }
    }

    fun updateDisplayName(value: String) {
        savedState[DISPLAY_NAME] = value
        clearError { it.copy(displayName = null) }
    }

    fun updatePassword(value: String) {
        password = value
        clearError { it.copy(password = null) }
    }

    fun register() {
        if (_state.value == RegisterUiState.Submitting || _state.value is RegisterUiState.Registered) return
        val normalizedEmail = AuthFieldRules.normalizeEmail(email.value)
        val trimmedName = displayName.value.trim()
        val submittedPassword = password
        val errors = RegisterFieldErrors(
            email = AuthFieldRules.emailError(normalizedEmail),
            displayName = AuthFieldRules.displayNameError(trimmedName),
            password = AuthFieldRules.passwordError(submittedPassword),
        )
        if (!errors.isEmpty) {
            _state.value = RegisterUiState.Editing(errors)
            return
        }
        _state.value = RegisterUiState.Submitting
        viewModelScope.launch {
            val result = repository.register(normalizedEmail, submittedPassword, trimmedName)
            _state.value = when (result) {
                is ApiResult.Success -> RegisterUiState.Registered(normalizedEmail)
                is ApiResult.Failure -> if (result.error == ApiError.EmailAlreadyExists) {
                    RegisterUiState.Editing(RegisterFieldErrors(email = AuthFieldError.EmailTaken))
                } else {
                    RegisterUiState.Failed(result.error)
                }
            }
        }
    }

    fun errorShown() {
        if (_state.value is RegisterUiState.Failed) _state.value = RegisterUiState.Editing()
    }

    private fun clearError(update: (RegisterFieldErrors) -> RegisterFieldErrors) {
        val current = _state.value as? RegisterUiState.Editing ?: return
        val next = update(current.errors)
        if (next != current.errors) _state.value = RegisterUiState.Editing(next)
    }

    private companion object {
        const val EMAIL = "email"
        const val DISPLAY_NAME = "displayName"
    }
}
