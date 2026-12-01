package com.familyconnect.app.ui.moments.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentResponse
import com.familyconnect.app.dto.MomentResponse
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.momentsrepository.MomentsOutbox
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.repository.momentsrepository.PendingComment
import com.familyconnect.app.ui.moments.PhotoLoader
import com.familyconnect.app.ui.moments.ReactionSender
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class CommentStatus { Sent, Pending, Failed }

/** A shown comment. A comment not acknowledged yet has [requestId] and a temporary id. */
internal data class CommentRow(val comment: CommentResponse, val status: CommentStatus = CommentStatus.Sent, val requestId: String? = null)

internal sealed interface MomentDetailUiState {
    data object Loading : MomentDetailUiState
    data class Failed(val error: ApiError) : MomentDetailUiState

    /** Deleted, never existed or not visible to the caller: the API answers 404 to all three. */
    data object Gone : MomentDetailUiState
    data class Ready(
        val context: FamilyContext,
        val moment: MomentResponse,
        /** Oldest first, as the API pages them. */
        val comments: List<CommentRow>,
        val nextCursor: String?,
        val loadingMore: Boolean = false,
        /** The comment whose text is in the composer for editing, or null when composing a new one. */
        val editingId: String? = null,
        /** When the server last answered for this moment's comments, for the offline banner's age. */
        val savedAt: Instant? = null,
    ) : MomentDetailUiState {
        val isMine get() = moment.authorId == context.myUserId
    }
}

/**
 * One moment with its comments (F12 delete, F14 comments): optimistic edit and delete with rollback.
 * The cached copy is shown first, then the server's (#38). A new comment goes through the outbox with
 * its requestId, so one written offline is sent when the device is back online (#41).
 */
@HiltViewModel
internal class MomentDetailViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
    private val outbox: MomentsOutbox,
) : ViewModel() {
    private val momentId: String = checkNotNull(savedState[MOMENT_ID])
    private val _state = MutableStateFlow<MomentDetailUiState>(MomentDetailUiState.Loading)
    val state = _state.asStateFlow()
    val draft = savedState.getStateFlow(DRAFT, "")
    private val noticeChannel = Channel<String>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()
    private val photoLoader = PhotoLoader(viewModelScope, repository::photo)
    val photos = photoLoader.photos
    private val reactions = ReactionSender(
        viewModelScope,
        repository,
        read = { (_state.value as? MomentDetailUiState.Ready)?.moment?.reactions },
        write = { _, summary -> updateReady { it.copy(moment = it.moment.copy(reactions = summary)) } },
        onFailure = { _, error ->
            if (error.isNotFound) _state.value = MomentDetailUiState.Gone
            else noticeChannel.send("Could not save your reaction.")
        },
    )

    /** Comments of this moment still in the outbox, shown after the sent ones. */
    private var pending: List<PendingComment> = emptyList()

    init {
        load()
        viewModelScope.launch {
            outbox.pendingComments(momentId).collect { rows ->
                // A comment left the outbox: sent and cached (or discarded), so show the cached comments.
                val sent = pending.any { old -> rows.none { it.requestId == old.requestId } }
                pending = rows
                if (sent) repository.cachedMoment(momentId)?.let { saved ->
                    updateReady { it.copy(comments = saved.comments.items.map(::CommentRow)) }
                }
                updateReady(::withPending)
            }
        }
    }

    fun load() {
        _state.value = MomentDetailUiState.Loading
        viewModelScope.launch {
            repository.cachedMoment(momentId)?.let { saved ->
                val context = (repository.context(saved.moment.familyId) as? ApiResult.Success)?.value ?: return@let
                _state.value = withPending(
                    MomentDetailUiState.Ready(context, saved.moment, saved.comments.items.map(::CommentRow), saved.comments.nextCursor, savedAt = saved.savedAt),
                )
            }
            val moment = when (val result = repository.moment(momentId)) {
                is ApiResult.Failure -> return@launch failed(result.error)
                is ApiResult.Success -> result.value
            }
            val context = when (val result = repository.context(moment.familyId)) {
                is ApiResult.Failure -> return@launch failed(result.error)
                is ApiResult.Success -> result.value ?: return@launch run { _state.value = MomentDetailUiState.Gone }
            }
            when (val page = repository.comments(momentId, null)) {
                is ApiResult.Failure -> failed(page.error)
                is ApiResult.Success -> _state.value = withPending(
                    MomentDetailUiState.Ready(context, moment, page.value.items.map(::CommentRow), page.value.nextCursor, savedAt = Instant.now()),
                )
            }
        }
    }

    /** Loads the next (newer) page of comments. */
    fun loadMore() {
        val ready = _state.value as? MomentDetailUiState.Ready ?: return
        val cursor = ready.nextCursor ?: return
        if (ready.loadingMore) return
        _state.value = ready.copy(loadingMore = true)
        viewModelScope.launch {
            val page = repository.comments(momentId, cursor)
            updateReady { shown ->
                if (page !is ApiResult.Success) return@updateReady shown.copy(loadingMore = false)
                val known = shown.comments.mapTo(HashSet()) { it.comment.id }
                val sent = shown.comments.filter { it.status == CommentStatus.Sent }
                val waiting = shown.comments - sent.toSet()
                // New pages go before comments still being sent, which stay at the bottom.
                shown.copy(comments = sent + page.value.items.filter { it.id !in known }.map(::CommentRow) + waiting, nextCursor = page.value.nextCursor, loadingMore = false)
            }
            if (page is ApiResult.Failure) noticeChannel.send("Could not load more comments.")
        }
    }

    fun loadPhoto(mediaId: String) = photoLoader.load(mediaId)

    /** Adds, changes or (same type again) removes my reaction, optimistically. */
    fun react(type: ReactionType) = reactions.toggle(momentId, type)

    fun updateDraft(value: String) { savedState[DRAFT] = value }

    /** Puts one of my comments in the composer. */
    fun startEdit(commentId: String) {
        val row = (_state.value as? MomentDetailUiState.Ready)?.comments?.firstOrNull { it.comment.id == commentId } ?: return
        updateReady { it.copy(editingId = commentId) }
        updateDraft(row.comment.body)
    }

    fun cancelEdit() {
        updateReady { it.copy(editingId = null) }
        updateDraft("")
    }

    /** Sends the composer: a new comment, or the edit of [MomentDetailUiState.Ready.editingId]. */
    fun send() {
        val ready = _state.value as? MomentDetailUiState.Ready ?: return
        val body = draft.value.trim()
        if (body.isEmpty() || body.length > MAX_COMMENT) return
        updateDraft("")
        val editing = ready.editingId
        if (editing != null) return edit(editing, body)
        viewModelScope.launch { outbox.addComment(momentId, UUID.randomUUID().toString(), body) }
    }

    /** Retries a failed comment with its first requestId, so it is added at most once. */
    fun retry(requestId: String) {
        viewModelScope.launch { outbox.retry(requestId) }
    }

    /** Drops a comment that failed to send. */
    fun discard(requestId: String) {
        viewModelScope.launch { outbox.discard(requestId) }
    }

    /** [ready] with the outbox's comments after the sent ones: "Sending…" while queued, retry or discard once failed. */
    private fun withPending(ready: MomentDetailUiState.Ready) = ready.copy(
        comments = ready.comments.filter { it.requestId == null } + pending.map {
            val comment = CommentResponse("pending:${it.requestId}", momentId, ready.context.myUserId, it.body, "", "")
            CommentRow(comment, if (it.failed) CommentStatus.Failed else CommentStatus.Pending, it.requestId)
        },
    )

    private fun edit(commentId: String, body: String) {
        val before = (_state.value as? MomentDetailUiState.Ready)?.comments?.firstOrNull { it.comment.id == commentId }?.comment ?: return
        replaceComment(commentId, before.copy(body = body))
        updateReady { it.copy(editingId = null) }
        viewModelScope.launch {
            when (val result = repository.editComment(momentId, commentId, body)) {
                is ApiResult.Success -> replaceComment(commentId, result.value)
                is ApiResult.Failure -> {
                    replaceComment(commentId, before)
                    noticeChannel.send("Could not edit the comment.")
                }
            }
        }
    }

    /** Removes my comment at once and puts it back if the server refuses. A 404 means it is already gone. */
    fun deleteComment(commentId: String) {
        val ready = _state.value as? MomentDetailUiState.Ready ?: return
        val index = ready.comments.indexOfFirst { it.comment.id == commentId }.takeIf { it >= 0 } ?: return
        val row = ready.comments[index]
        updateReady { shown -> shown.copy(comments = shown.comments.filterNot { it.comment.id == commentId }) }
        viewModelScope.launch {
            val result = repository.deleteComment(momentId, commentId)
            if (result is ApiResult.Failure && !result.error.isNotFound) {
                updateReady { shown -> shown.copy(comments = shown.comments.toMutableList().apply { add(index.coerceAtMost(size), row) }) }
                noticeChannel.send("Could not delete the comment.")
            }
        }
    }

    /** Soft-deletes my moment. The screen closes on [MomentDetailUiState.Gone]. */
    fun deleteMoment() {
        if (_state.value !is MomentDetailUiState.Ready) return
        viewModelScope.launch {
            when (val result = repository.deleteMoment(momentId)) {
                is ApiResult.Success -> _state.value = MomentDetailUiState.Gone
                is ApiResult.Failure ->
                    if (result.error.isNotFound) _state.value = MomentDetailUiState.Gone
                    else noticeChannel.send("Could not delete the moment.")
            }
        }
    }

    /** A 404 closes the moment (its cache is already dropped); any other failure keeps a cached copy on screen. */
    private fun failed(error: ApiError) {
        _state.update {
            when {
                error.isNotFound -> MomentDetailUiState.Gone
                it is MomentDetailUiState.Ready -> it
                else -> MomentDetailUiState.Failed(error)
            }
        }
    }

    private fun replaceComment(commentId: String, comment: CommentResponse) = updateReady { shown ->
        shown.copy(comments = shown.comments.map { if (it.comment.id == commentId) it.copy(comment = comment) else it })
    }

    private inline fun updateReady(crossinline transform: (MomentDetailUiState.Ready) -> MomentDetailUiState.Ready) =
        _state.update { (it as? MomentDetailUiState.Ready)?.let(transform) ?: it }

    companion object {
        const val MOMENT_ID = "momentId"
        const val MAX_COMMENT = 1000
        private const val DRAFT = "draft"
    }
}

private val ApiError.isNotFound get() = this is ApiError.Unexpected && status == 404
