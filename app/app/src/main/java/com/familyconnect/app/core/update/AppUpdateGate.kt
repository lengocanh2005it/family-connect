package com.familyconnect.app.core.update

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface AppUpdateState {
    data object Supported : AppUpdateState

    /** The server answered 426 APP_UPDATE_REQUIRED. [minimumVersion] is null when the message did not name one. */
    data class Required(val minimumVersion: String?) : AppUpdateState
}

/** App-wide flag raised by any 426 response. It stays raised until the process restarts with a newer build. */
@Singleton
class AppUpdateGate @Inject constructor() {
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Supported)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    fun updateRequired(minimumVersion: String?) {
        val known = minimumVersion ?: (_state.value as? AppUpdateState.Required)?.minimumVersion
        _state.value = AppUpdateState.Required(known)
    }
}
