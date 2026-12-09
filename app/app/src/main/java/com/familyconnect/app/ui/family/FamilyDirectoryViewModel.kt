package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface FamilyDirectoryState {
    data class Loading(val previous: Content? = null) : FamilyDirectoryState
    data object Unavailable : FamilyDirectoryState
    data class Error(val previous: Content?) : FamilyDirectoryState
    sealed interface Content : FamilyDirectoryState
    data class Families(val families: List<MyFamily>) : Content
    data class Members(val family: MyFamily, val members: List<FamilyMember>) : Content
}

internal val FamilyDirectoryState.content: FamilyDirectoryState.Content?
    get() = when (this) {
        is FamilyDirectoryState.Content -> this
        is FamilyDirectoryState.Loading -> previous
        is FamilyDirectoryState.Error -> previous
        FamilyDirectoryState.Unavailable -> null
    }

@HiltViewModel
internal class FamilyDirectoryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: FamilyRepository,
) : ViewModel() {
    private val familyId = savedState.get<String>("familyId")
    private val _state = MutableStateFlow<FamilyDirectoryState>(FamilyDirectoryState.Loading())
    val state = _state.asStateFlow()
    private var loadJob: Job? = null

    init { load(refresh = false) }

    fun load(refresh: Boolean = true) {
        if (loadJob?.isActive == true) return
        val previous = _state.value.content
        _state.value = FamilyDirectoryState.Loading(previous)
        loadJob = viewModelScope.launch {
            _state.value = when (val result = repository.list(networkOnly = refresh)) {
                is ApiResult.Failure -> FamilyDirectoryState.Error(previous)
                is ApiResult.Success -> if (familyId == null) {
                    FamilyDirectoryState.Families(result.value)
                } else {
                    val selected = result.value.firstOrNull { it.id == familyId }
                    if (selected == null) FamilyDirectoryState.Unavailable else loadMembers(selected, previous, refresh)
                }
            }
        }
    }

    private suspend fun loadMembers(family: MyFamily, previous: FamilyDirectoryState.Content?, refresh: Boolean): FamilyDirectoryState =
        when (val result = repository.members(family.id, refresh)) {
            is ApiResult.Success -> FamilyDirectoryState.Members(family, result.value)
            is ApiResult.Failure -> if ((result.error as? ApiError.Unexpected)?.status == 404) {
                FamilyDirectoryState.Unavailable
            } else {
                FamilyDirectoryState.Error(previous)
            }
        }
}
