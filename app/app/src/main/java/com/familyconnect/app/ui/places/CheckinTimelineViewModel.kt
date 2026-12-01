package com.familyconnect.app.ui.places

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.placesrepository.PlacesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface TimelineUiState {
    data object Loading : TimelineUiState
    data object NoFamily : TimelineUiState
    data class Failed(val error: ApiError) : TimelineUiState

    /** An empty [items] list is the empty state. */
    data class Ready(
        val context: FamilyContext,
        val items: List<CheckinResponse>,
        val nextCursor: String?,
        val loadingMore: Boolean = false,
        val moreFailed: Boolean = false,
    ) : TimelineUiState
}

/** The family check-in timeline (F09): shared places, plus my own private ones, newest first. */
@HiltViewModel
internal class CheckinTimelineViewModel @Inject constructor(private val repository: PlacesRepository) : ViewModel() {
    private val _state = MutableStateFlow<TimelineUiState>(TimelineUiState.Loading)
    val state = _state.asStateFlow()

    init { load() }

    fun load() {
        _state.value = TimelineUiState.Loading
        viewModelScope.launch {
            val context = when (val result = repository.context()) {
                is ApiResult.Failure -> return@launch run { _state.value = TimelineUiState.Failed(result.error) }
                is ApiResult.Success -> result.value ?: return@launch run { _state.value = TimelineUiState.NoFamily }
            }
            _state.value = when (val page = repository.timeline(context.familyId, null)) {
                is ApiResult.Failure -> TimelineUiState.Failed(page.error)
                is ApiResult.Success -> TimelineUiState.Ready(context, page.value.items, page.value.nextCursor)
            }
        }
    }

    /** Appends the next (older) page; entries already shown are skipped. */
    fun loadMore() {
        val ready = _state.value as? TimelineUiState.Ready ?: return
        val cursor = ready.nextCursor ?: return
        if (ready.loadingMore) return
        _state.value = ready.copy(loadingMore = true, moreFailed = false)
        viewModelScope.launch {
            val page = repository.timeline(ready.context.familyId, cursor)
            _state.update { current ->
                val shown = current as? TimelineUiState.Ready ?: return@update current
                when (page) {
                    is ApiResult.Failure -> shown.copy(loadingMore = false, moreFailed = true)
                    is ApiResult.Success -> {
                        val known = shown.items.mapTo(HashSet()) { it.id }
                        shown.copy(items = shown.items + page.value.items.filter { it.id !in known }, nextCursor = page.value.nextCursor, loadingMore = false)
                    }
                }
            }
        }
    }
}
