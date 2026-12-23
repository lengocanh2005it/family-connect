package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MomentOutbox
import com.familyconnect.app.core.outbox.OutboxMoment
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.moments.isGone
import com.familyconnect.app.ui.moments.momentErrorMessage
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class FeedLoadStatus(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val noFamily: Boolean = false,
    val error: UiText? = null,
    val pageFailed: Boolean = false,
)

@HiltViewModel
internal class FeedViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val families: FamilyRepository,
    private val outbox: MomentOutbox,
) : ViewModel() {
    private val status = MutableStateFlow(FeedLoadStatus(loading = true))
    private var familyId: String? = null
    private var job: Job? = null
    private var outboxJob: Job? = null
    private var observedFamilyId: String? = null
    private val _pendingPosts = MutableStateFlow<List<OutboxMoment>>(emptyList())
    val pendingPosts = _pendingPosts.asStateFlow()
    private val _pendingActionId = MutableStateFlow<String?>(null)
    val pendingActionId = _pendingActionId.asStateFlow()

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
        job = viewModelScope.launch { load() }
    }

    private suspend fun load(recheckFamily: Boolean = false) {
        if (recheckFamily) familyId = null
        val family = familyId ?: when (val result = families.list(networkOnly = recheckFamily)) {
            is ApiResult.Failure -> return fail(result.error)
            is ApiResult.Success -> result.value.singleOrNull()?.id?.also { familyId = it }
                ?: run {
                    watchOutbox(null)
                    repository.clear()
                    return status.update { FeedLoadStatus(noFamily = true) }
                }
        }
        watchOutbox(family)
        val previous = repository.moments.value
        when (val result = repository.refresh(family)) {
            is ApiResult.Failure ->
                if (result.error.isGone && !recheckFamily) load(recheckFamily = true) else fail(result.error)
            is ApiResult.Success -> {
                status.value = FeedLoadStatus(canLoadMore = repository.hasMore)
                notifyIfMomentDisappeared(previous, family)
            }
        }
    }

    private fun watchOutbox(family: String?) {
        if (family == observedFamilyId && outboxJob?.isActive == true) return
        outboxJob?.cancel()
        observedFamilyId = family
        _pendingPosts.value = emptyList()
        if (family == null) return
        outboxJob = viewModelScope.launch {
            var sentIds = emptySet<String>()
            outbox.moments(family).collect { items ->
                _pendingPosts.value = items.filter { it.state != OutboxState.SENT }
                val sent = items.filter { it.state == OutboxState.SENT }.mapTo(HashSet()) { it.requestId }
                val delivered = sent.any { it !in sentIds }
                sentIds = sent
                if (delivered) {
                    job?.cancel()
                    refresh()
                }
            }
        }
    }

    fun retryPendingPost(requestId: String) = changePendingPost(requestId, discard = false)

    fun discardPendingPost(requestId: String) = changePendingPost(requestId, discard = true)

    private fun changePendingPost(requestId: String, discard: Boolean) {
        val family = familyId ?: return
        if (_pendingActionId.value != null) return
        val post = _pendingPosts.value.firstOrNull { it.requestId == requestId && it.state == OutboxState.FAILED } ?: return
        if (!discard && !post.canRetry) return
        _pendingActionId.value = requestId
        viewModelScope.launch {
            try {
                val changed = if (discard) outbox.discard(family, requestId) else outbox.retry(family, requestId)
                events.trySend(when {
                    !changed -> MomentMessage(UiText(R.string.moments_saved_post_changed))
                    discard -> MomentMessage(UiText(R.string.moments_saved_post_removed), isError = false)
                    else -> MomentMessage(UiText(R.string.moments_queued), isError = false)
                })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                events.trySend(MomentMessage(UiText(R.string.moments_saved_post_update_error)))
            } finally {
                _pendingActionId.value = null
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
            if (result is ApiResult.Failure) {
                return@launch if (result.error.isGone) load(recheckFamily = true) else fail(result.error, loadingPage = true)
            }
            status.update {
                it.copy(
                    loadingMore = false,
                    canLoadMore = repository.hasMore,
                )
            }
        }
    }

    fun toggleReaction(momentId: String, type: ReactionType) {
        val current = repository.moments.value.firstOrNull { it.id == momentId }?.reactions?.myReaction
        val target = if (current == type) null else type
        viewModelScope.launch {
            val result = repository.setReaction(momentId, target)
            if (result is ApiResult.Failure) {
                events.trySend(
                    MomentMessage(
                        if (result.error.isGone) MOMENT_GONE_MESSAGE else momentErrorMessage(result.error)
                    )
                )
            }
        }
    }

    fun deleteMoment(momentId: String) {
        if (deletingId.value != null) return
        deletingId.value = momentId
        viewModelScope.launch {
            val result = repository.deleteMoment(momentId)
            deletingId.value = null
            events.trySend(
                when (result) {
                    is ApiResult.Success -> MomentMessage(UiText(R.string.moments_deleted), isError = false)
                    is ApiResult.Failure ->
                        MomentMessage(if (result.error.isGone) MOMENT_GONE_MESSAGE else momentErrorMessage(result.error))
                },
            )
        }
    }

    private fun fail(error: ApiError, loadingPage: Boolean = false) {
        if (error.isGone) {
            familyId = null
            watchOutbox(null)
        }
        status.value = FeedLoadStatus(
            canLoadMore = repository.hasMore,
            error = message(error),
            pageFailed = loadingPage && repository.hasMore,
        )
    }

    private fun message(error: ApiError) = when (error) {
        ApiError.Network -> UiText(R.string.moments_feed_network)
        ApiError.Unauthorized -> UiText(R.string.moments_error_session)
        else -> UiText(R.string.moments_feed_error)
    }

    companion object {
        const val REFRESH_ARG = "refreshFeed"
    }
}
