package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface FamilyMapUiState {
    data object Loading : FamilyMapUiState
    data class Content(val members: List<MemberPin>) : FamilyMapUiState
    data object Error : FamilyMapUiState
}

private fun MemberPin.withoutLive(): MemberPin =
    if (freshness == Freshness.FRESH) copy(freshness = Freshness.STALE) else this

@HiltViewModel
internal class FamilyMapViewModel @Inject constructor(
    private val repository: FamilyMapRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow<FamilyMapUiState>(FamilyMapUiState.Loading)
    val state = _state.asStateFlow()

    val selectedUserId: StateFlow<String?> = savedState.getStateFlow(KEY_SELECTED_USER, null)

    private var loadJob: Job? = null
    private var autoRefreshJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (loadJob?.isActive == true) return
        _state.value = FamilyMapUiState.Loading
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

    /**
     * Reloads without showing the loading state. If it fails, the last members stay on screen but no one
     * is still called Live: the server can no longer confirm it, so FRESH pins drop to STALE.
     */
    fun refresh() {
        if (loadJob?.isActive == true) return
        val shown = _state.value as? FamilyMapUiState.Content ?: return load()
        loadJob = viewModelScope.launch {
            try {
                _state.value = FamilyMapUiState.Content(repository.loadMembers())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = FamilyMapUiState.Content(shown.members.map(MemberPin::withoutLive))
            }
        }
    }

    /**
     * Refreshes now and then every [REFRESH_INTERVAL_MS] until [stopAutoRefresh]. Senders publish at most
     * every 90 s and FRESH lasts 2 minutes (F10, F29), so a 30 s poll shows a stale member within 2.5 minutes.
     */
    // TODO(#28): also refresh on the realtime location hint once the WebSocket dispatcher is on main.
    fun startAutoRefresh() {
        if (autoRefreshJob?.isActive == true) return
        autoRefreshJob = viewModelScope.launch {
            while (true) {
                refresh()
                delay(REFRESH_INTERVAL_MS)
            }
        }
    }

    fun stopAutoRefresh() {
        autoRefreshJob?.cancel()
        autoRefreshJob = null
    }

    fun select(userId: String?) {
        savedState[KEY_SELECTED_USER] = userId
    }

    internal companion object {
        const val REFRESH_INTERVAL_MS = 30_000L
        private const val KEY_SELECTED_USER = "selectedUserId"
    }
}
