package com.familyconnect.app.ui.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.repository.authrepository.AuthRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface LoginUiState {
    data object Idle : LoginUiState
    data object Submitting : LoginUiState
    data object SignedIn : LoginUiState
    data class Failed(val error: ApiError) : LoginUiState
}

@HiltViewModel
internal class LoginViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: AuthRepository,
) : ViewModel() {
    val email = savedState.getStateFlow("email", "")
    var password by mutableStateOf("")
        private set
    private val _state = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    val state = _state.asStateFlow()

    fun updateEmail(value: String) { savedState["email"] = value }
    fun updatePassword(value: String) { password = value }

    fun signIn() {
        if (_state.value == LoginUiState.Submitting) return
        _state.value = LoginUiState.Submitting
        viewModelScope.launch {
            _state.value = when (val result = repository.signIn(email.value.trim(), password)) {
                is ApiResult.Success -> LoginUiState.SignedIn
                is ApiResult.Failure -> LoginUiState.Failed(result.error)
            }
        }
    }

    fun errorShown() {
        if (_state.value is LoginUiState.Failed) _state.value = LoginUiState.Idle
    }
}
