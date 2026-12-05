package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.moments.isGone
import com.familyconnect.app.ui.moments.momentErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class FeedLoadStatus(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val noFamily: Boolean = false,
    val error: String? = null,
    val pageFailed: Boolean = false,
)

@HiltViewModel
internal class FeedViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val families: FamilyRepository,
) : ViewModel() {
    private val status = MutableStateFlow(FeedLoadStatus(loading = true))
    private var familyId: String? = null
    private var job: Job? = null

    private val deletingId = MutableStateFlow<String?>(null)
    private val events = Channel<MomentMessage>(Channel.BUFFERED)

    val messages: Flow<MomentMessage> = events.receiveAsFlow()

    val state: StateFlow<FeedUiState> = combine(repository.moments, status, repository.myProfileId, deletingId) { moments, loadStatus, me, deleting ->
        when {
            loadStatus.noFamily -> FeedUiState.Empty(noFamily = true, myProfileId = me, deletingId = deleting)
            loadStatus.loading -> if (moments.isNotEmpty()) {
                FeedUiState.Content(
                    moments = moments,
                    refreshing = true,
                    canLoadMore = loadStatus.canLoadMore,
                    myProfileId = me,
                    deletingId = deleting,
                )
            } else {
                FeedUiState.Loading(myProfileId = me, deletingId = deleting)
            }
            loadStatus.error != null -> if (moments.isNotEmpty()) {
                FeedUiState.Content(
                    moments = moments,
                    canLoadMore = loadStatus.canLoadMore,
                    error = loadStatus.error,
                    myProfileId = me,
                    deletingId = deleting,
                )
            } else {
                FeedUiState.Error(message = loadStatus.error, myProfileId = me, deletingId = deleting)
            }
            moments.isEmpty() -> FeedUiState.Empty(noFamily = false, myProfileId = me, deletingId = deleting)
            else -> FeedUiState.Content(
                moments = moments,
                loadingMore = loadStatus.loadingMore,
                canLoadMore = loadStatus.canLoadMore,
                myProfileId = me,
                deletingId = deleting,
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        FeedUiState.Loading(myProfileId = repository.myProfileId.value),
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
        status.update { it.copy(loading = true, noFamily = false, error = null, pageFailed = false) }
        job = viewModelScope.launch {
            val family = familyId ?: when (val result = families.list()) {
                is ApiResult.Failure -> return@launch fail(result.error)
                is ApiResult.Success -> result.value.singleOrNull()?.id?.also { familyId = it }
                    ?: run {
                        repository.clear()
                        return@launch status.update { FeedLoadStatus(noFamily = true) }
                    }
            }
            val previous = repository.moments.value
            when (val result = repository.refresh(family)) {
                is ApiResult.Failure -> fail(result.error)
                is ApiResult.Success -> {
                    status.value = FeedLoadStatus(canLoadMore = repository.hasMore)
                    notifyIfMomentDisappeared(previous, family)
                }
            }
        }
    }

    private fun notifyIfMomentDisappeared(previous: List<Moment>, familyId: String) {
        val updated = repository.moments.value
        val currentIds = updated.mapTo(HashSet()) { it.id }
        val oldest = updated.lastOrNull()
        val disappeared = previous.any { moment ->
            moment.familyId == familyId && moment.id !in currentIds &&
                (!repository.hasMore || (oldest != null && moment.createdAt > oldest.createdAt))
        }
        if (disappeared) events.trySend(MomentMessage(MOMENT_GONE_MESSAGE))
    }

    fun retry() {
        if (status.value.pageFailed) loadMore() else refresh()
    }

    fun loadMore() {
        if (job?.isActive == true || !repository.hasMore) return
        status.update { it.copy(loadingMore = true, error = null, pageFailed = false) }
        job = viewModelScope.launch {
            val result = repository.loadMore()
            if (result is ApiResult.Failure) return@launch fail(result.error, loadingPage = true)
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

    private fun fail(error: ApiError, loadingPage: Boolean = false) {
        if (error.isGone) familyId = null
        status.value = FeedLoadStatus(
            canLoadMore = repository.hasMore,
            error = message(error),
            pageFailed = loadingPage && repository.hasMore,
        )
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
