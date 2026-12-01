package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.moments.PhotoLoader
import com.familyconnect.app.ui.moments.ReactionSender
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface FeedUiState {
    data object Loading : FeedUiState
    data object NoFamily : FeedUiState
    data class Failed(val error: ApiError) : FeedUiState

    /** An empty [moments] list is the empty state. */
    data class Ready(
        val context: FamilyContext,
        val moments: List<MomentResponse>,
        val nextCursor: String?,
        val refreshing: Boolean = false,
        val loadingMore: Boolean = false,
        val moreFailed: Boolean = false,
    ) : FeedUiState
}

/** The family Moments feed (F11): newest first, cursor paged, pull to refresh. */
@HiltViewModel
internal class FeedViewModel @Inject constructor(private val repository: MomentsRepository) : ViewModel() {
    private val _state = MutableStateFlow<FeedUiState>(FeedUiState.Loading)
    val state = _state.asStateFlow()
    private val noticeChannel = Channel<String>(Channel.BUFFERED)

    /** One-off messages for a toast. */
    val notices = noticeChannel.receiveAsFlow()
    private val photoLoader = PhotoLoader(viewModelScope, repository::photo)
    val photos = photoLoader.photos
    private val reactions = ReactionSender(
        viewModelScope,
        repository,
        read = { id -> (_state.value as? FeedUiState.Ready)?.moments?.firstOrNull { it.id == id }?.reactions },
        write = { id, summary ->
            _state.update { current ->
                (current as? FeedUiState.Ready)?.copy(moments = current.moments.map { if (it.id == id) it.copy(reactions = summary) else it }) ?: current
            }
        },
        onFailure = { _, _ -> noticeChannel.send("Could not save your reaction.") },
    )

    init { load() }

    fun load() {
        _state.value = FeedUiState.Loading
        viewModelScope.launch {
            val context = when (val result = repository.context()) {
                is ApiResult.Failure -> return@launch run { _state.value = FeedUiState.Failed(result.error) }
                is ApiResult.Success -> result.value ?: return@launch run { _state.value = FeedUiState.NoFamily }
            }
            _state.value = when (val page = repository.feed(context.familyId, null)) {
                is ApiResult.Failure -> FeedUiState.Failed(page.error)
                is ApiResult.Success -> FeedUiState.Ready(context, page.value.items, page.value.nextCursor)
            }
        }
    }

    /** Reloads the newest page. Keeps the shown moments if it fails. */
    fun refresh() {
        val ready = _state.value as? FeedUiState.Ready ?: return load()
        if (ready.refreshing) return
        _state.value = ready.copy(refreshing = true)
        viewModelScope.launch {
            when (val page = repository.feed(ready.context.familyId, null)) {
                is ApiResult.Success -> _state.update {
                    (it as? FeedUiState.Ready)?.copy(moments = page.value.items, nextCursor = page.value.nextCursor, refreshing = false, moreFailed = false) ?: it
                }
                is ApiResult.Failure -> {
                    _state.update { (it as? FeedUiState.Ready)?.copy(refreshing = false) ?: it }
                    noticeChannel.send("Could not refresh the feed.")
                }
            }
        }
    }

    /** Appends the next (older) page; moments already shown are skipped. */
    fun loadMore() {
        val ready = _state.value as? FeedUiState.Ready ?: return
        val cursor = ready.nextCursor ?: return
        if (ready.loadingMore || ready.refreshing) return
        _state.value = ready.copy(loadingMore = true, moreFailed = false)
        viewModelScope.launch {
            val page = repository.feed(ready.context.familyId, cursor)
            _state.update { current ->
                val shown = current as? FeedUiState.Ready ?: return@update current
                when (page) {
                    is ApiResult.Failure -> shown.copy(loadingMore = false, moreFailed = true)
                    is ApiResult.Success -> {
                        val known = shown.moments.mapTo(HashSet()) { it.id }
                        shown.copy(
                            moments = shown.moments + page.value.items.filter { it.id !in known },
                            nextCursor = page.value.nextCursor,
                            loadingMore = false,
                        )
                    }
                }
            }
        }
    }

    fun loadPhoto(mediaId: String) = photoLoader.load(mediaId)

    /** Adds, changes or (same type again) removes my reaction on one moment, optimistically. */
    fun react(momentId: String, type: ReactionType) = reactions.toggle(momentId, type)
}
