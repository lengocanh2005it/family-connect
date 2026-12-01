package com.familyconnect.app.ui.home.familymap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    private val _state = MutableStateFlow<FamilyMapUiState>(FamilyMapUiState.Loading)
    val state = _state.asStateFlow()

    val selectedUserId: StateFlow<String?> = savedState.getStateFlow(KEY_SELECTED_USER, null)

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (loadJob?.isActive == true) return
        _state.value = FamilyMapUiState.Loading
        loadJob = viewModelScope.launch {
            _state.value = try {
                FamilyMapUiState.Content(repository.loadMembers().map { it.freshAt(clock.instant()) })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                FamilyMapUiState.Error
            }
        }
    }

    fun select(userId: String?) {
        savedState[KEY_SELECTED_USER] = userId
    }

    private companion object {
        const val KEY_SELECTED_USER = "selectedUserId"
    }
}
