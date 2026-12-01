package com.familyconnect.app.ui.family.members

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.repository.familyrepository.FamilyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface FamilyMembersUiState {
    data object Loading : FamilyMembersUiState
    data class Content(val members: List<FamilyMemberDto>) : FamilyMembersUiState
    data class Error(val message: String, val canRetry: Boolean) : FamilyMembersUiState
}

/** F02 member list: `GET /v1/families/{familyId}/members`, owner first as the server orders it. */
@HiltViewModel
internal class FamilyMembersViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState[ARG_FAMILY_ID])
    private val _state = MutableStateFlow<FamilyMembersUiState>(FamilyMembersUiState.Loading)
    val state: StateFlow<FamilyMembersUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retry() {
        if ((_state.value as? FamilyMembersUiState.Error)?.canRetry == true) load()
    }

    private fun load() {
        _state.value = FamilyMembersUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.members(familyId)) {
                is ApiResult.Success -> FamilyMembersUiState.Content(result.value)
                is ApiResult.Failure -> result.error.toUiState()
            }
        }
    }

    private fun ApiError.toUiState(): FamilyMembersUiState.Error = when {
        // Outsiders, removed members and missing families all get the same 404.
        this is ApiError.Unexpected && status == 404 -> FamilyMembersUiState.Error("You are not a member of this family.", canRetry = false)
        this is ApiError.Network -> FamilyMembersUiState.Error("Couldn't reach the server. Check your connection and try again.", canRetry = true)
        else -> FamilyMembersUiState.Error("Couldn't load the members. Please try again.", canRetry = true)
    }

    companion object {
        const val ARG_FAMILY_ID = "familyId"
    }
}
