package com.familyconnect.app.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.HealthApi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// Smoke test for app -> api wiring (base URL, cleartext, JSON). Replace with real screens.
@HiltViewModel
class HomeViewModel @Inject constructor(private val api: HealthApi) : ViewModel() {
    private val _status = MutableStateFlow("Checking API...")
    val status: StateFlow<String> = _status

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _status.value = runCatching { api.health().status }
                .fold({ "API: $it" }, { "API unreachable: ${it.message}" })
        }
    }
}
