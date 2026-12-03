package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.moments.isGone
import com.familyconnect.app.ui.moments.momentErrorMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class FeedUiState(
    val moments: List<Moment> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val noFamily: Boolean = false,
    val error: String? = null,
    val myProfileId: String? = null,
    val deletingId: String? = null,
)

@HiltViewModel
internal class FeedViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val families: FamilyRepository,
) : ViewModel() {
    private val status = MutableStateFlow(FeedUiState(loading = true))
    private var familyId: String? = null
    private var job: Job? = null

    private val deletingId = MutableStateFlow<String?>(null)
    private val events = Channel<MomentMessage>(Channel.BUFFERED)

    val messages: Flow<MomentMessage> = events.receiveAsFlow()

    val state: StateFlow<FeedUiState> = combine(repository.moments, status, repository.myProfileId, deletingId) { moments, status, me, deleting ->
        status.copy(moments = moments, myProfileId = me, deletingId = deleting)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        status.value.copy(moments = repository.moments.value, myProfileId = repository.myProfileId.value),
    )

    init {
        refresh()
        viewModelScope.launch {
            savedState.getStateFlow(REFRESH_ARG, false).collect { requested ->
                if (requested) {
                    savedState[REFRESH_ARG] = false
                    job?.cancel()
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        if (job?.isActive == true) return
        status.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val family = familyId ?: when (val result = families.list()) {
                is ApiResult.Failure -> return@launch fail(result.error)
                is ApiResult.Success -> result.value.firstOrNull()?.id?.also { familyId = it }
                    ?: run {
                        repository.clear()
                        return@launch status.update { FeedUiState(noFamily = true) }
                    }
            }
            when (val result = repository.refresh(family)) {
                is ApiResult.Failure -> fail(result.error)
                is ApiResult.Success -> status.update { FeedUiState(canLoadMore = repository.hasMore) }
            }
        }
    }

    fun loadMore() {
        if (job?.isActive == true || !repository.hasMore) return
        status.update { it.copy(loadingMore = true, error = null) }
        job = viewModelScope.launch {
            val result = repository.loadMore()
            if (result is ApiResult.Failure) return@launch fail(result.error)
            status.update {
                it.copy(
                    loadingMore = false,
                    canLoadMore = repository.hasMore,
                )
            }
        }
    }

    fun toggleLike(momentId: String) = repository.toggleLike(momentId)

    fun deleteMoment(momentId: String) {
        if (deletingId.value != null) return
        deletingId.value = momentId
        viewModelScope.launch {
            val result = repository.deleteMoment(momentId)
            deletingId.value = null
            events.trySend(
                when (result) {
                    is ApiResult.Success -> MomentMessage("Moment deleted.", isError = false)
                    is ApiResult.Failure ->
                        MomentMessage(if (result.error.isGone) MOMENT_GONE_MESSAGE else momentErrorMessage(result.error))
                },
            )
        }
    }

    private fun fail(error: ApiError) {
        if ((error as? ApiError.Unexpected)?.status == 404) familyId = null
        status.update { it.copy(loading = false, loadingMore = false, canLoadMore = repository.hasMore, error = message(error)) }
    }

    private fun message(error: ApiError) = when (error) {
        ApiError.Network -> "No connection. Pull down to try again."
        ApiError.Unauthorized -> "Your session has expired. Sign in again."
        else -> "Unable to load moments right now."
    }

    companion object {
        const val REFRESH_ARG = "refreshFeed"
    }
}
