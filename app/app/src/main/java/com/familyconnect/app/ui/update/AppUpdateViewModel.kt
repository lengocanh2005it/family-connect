package com.familyconnect.app.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.update.AppUpdateGate
import com.familyconnect.app.core.update.AppUpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

internal sealed interface AppUpdateUiState {
    /** This build is still supported (no 426 seen). */
    data object Hidden : AppUpdateUiState

    /** Full-screen "Update required" screen that covers the app. */
    data class Blocking(val minimumVersion: String?) : AppUpdateUiState

    /** The user chose to keep reading cached data; a banner keeps the update one tap away. */
    data class ReadOnly(val minimumVersion: String?) : AppUpdateUiState
}

@HiltViewModel
internal class AppUpdateViewModel @Inject constructor(gate: AppUpdateGate) : ViewModel() {
    private val readOnly = MutableStateFlow(false)

    val state: StateFlow<AppUpdateUiState> = combine(gate.state, readOnly) { update, keepReading ->
        when (update) {
            AppUpdateState.Supported -> AppUpdateUiState.Hidden
            is AppUpdateState.Required ->
                if (keepReading) AppUpdateUiState.ReadOnly(update.minimumVersion)
                else AppUpdateUiState.Blocking(update.minimumVersion)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initial(gate.state.value))

    /** Hides the blocking screen so saved data stays readable. Requests keep failing with 426. */
    fun viewSavedData() {
        if (state.value is AppUpdateUiState.Blocking) readOnly.value = true
    }

    fun showUpdateScreen() {
        readOnly.value = false
    }

    private fun initial(update: AppUpdateState): AppUpdateUiState = when (update) {
        AppUpdateState.Supported -> AppUpdateUiState.Hidden
        is AppUpdateState.Required -> AppUpdateUiState.Blocking(update.minimumVersion)
    }
}
