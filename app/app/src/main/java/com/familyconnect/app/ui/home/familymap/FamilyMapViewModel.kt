package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.core.realtime.refetchSignals
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface FamilyMapUiState {
    data object Loading : FamilyMapUiState
    data class Content(val members: List<MemberPin>) : FamilyMapUiState
    data object Error : FamilyMapUiState
}

@HiltViewModel
internal class FamilyMapViewModel @Inject constructor(
    private val repository: FamilyMapRepository,
    private val savedState: SavedStateHandle,
    private val hints: RealtimeHints,
) : ViewModel() {
    private val _state = MutableStateFlow<FamilyMapUiState>(FamilyMapUiState.Loading)
    val state = _state.asStateFlow()

    val selectedUserId: StateFlow<String?> = savedState.getStateFlow(KEY_SELECTED_USER, null)

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load(showLoading: Boolean = true) {
        if (loadJob?.isActive == true) return
        if (showLoading) _state.value = FamilyMapUiState.Loading
        loadJob = viewModelScope.launch {
            _state.value = try {
                FamilyMapUiState.Content(repository.loadMembers())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                FamilyMapUiState.Error
            }
        }
    }

    /** Polls, and refetches at once on a `location.updated` hint; the hint itself places no pin. */
    suspend fun refreshWhileVisible(): Unit = coroutineScope {
        launch {
            hints.refetchSignals { it is RealtimeEvent.LocationUpdated }.collect {
                loadJob?.join()
                load(showLoading = false)
            }
        }
        try {
            while (currentCoroutineContext().isActive) {
                load(showLoading = false)
                loadJob?.join()
                delay(REFRESH_INTERVAL_MS)
            }
        } finally {
            loadJob?.cancel()
            _state.value = FamilyMapUiState.Loading
        }
    }

    fun select(userId: String?) {
        savedState[KEY_SELECTED_USER] = userId
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 15_000L
        const val KEY_SELECTED_USER = "selectedUserId"
    }
}
