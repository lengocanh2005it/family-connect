package com.familyconnect.app.ui.moments.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.moments.COMMENT_MAX_LENGTH
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.moments.isGone
import com.familyconnect.app.ui.moments.momentErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface CommentsLoad {
    data object Loading : CommentsLoad

    data object Loaded : CommentsLoad

    data class Failed(val message: com.familyconnect.app.ui.common.model.UiText) : CommentsLoad
}

internal data class MomentDetailUiState(
    val comments: List<MomentComment> = emptyList(),
    val load: CommentsLoad = CommentsLoad.Loading,
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val sending: Boolean = false,
    val editing: MomentComment? = null,
    val deletingMoment: Boolean = false,
    val myProfileId: String? = null,
) {
    val canLoadMore: Boolean get() = nextCursor != null
}

internal sealed interface MomentDetailEvent {
    data class Show(val message: MomentMessage) : MomentDetailEvent

    data class Close(val message: MomentMessage?) : MomentDetailEvent
}

@HiltViewModel
internal class MomentDetailViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
) : ViewModel() {
    private val momentId: String = checkNotNull(savedState[MOMENT_ID_ARG])
    private val status = MutableStateFlow(MomentDetailUiState())
    private val events = Channel<MomentDetailEvent>(Channel.BUFFERED)
    private var closing = false
    /**
     * The id of the comment being sent, kept after a failure so a resend of the
     * same text is a retry the server can deduplicate (#333); dropped once it
     * succeeds or the text changes.
     */
    private var pendingCommentId: String? = null
    private var pendingCommentText: String? = null
    private var hadMoment = repository.moments.value.any { it.id == momentId }

    val moment: StateFlow<Moment?> = repository.moments
        .map { list -> list.firstOrNull { it.id == momentId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repository.moments.value.firstOrNull { it.id == momentId })

    val state: StateFlow<MomentDetailUiState> = combine(status, repository.myProfileId) { status, me ->
        status.copy(myProfileId = me)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, status.value.copy(myProfileId = repository.myProfileId.value))

    val draft: StateFlow<String> = savedState.getStateFlow(DRAFT_KEY, "")

    val eventFlow: Flow<MomentDetailEvent> = events.receiveAsFlow()

    init {
        viewModelScope.launch {
            moment.collect {
                if (it != null) hadMoment = true
                else if (hadMoment) close(MomentMessage(MOMENT_GONE_MESSAGE))
            }
        }
        retryComments()
    }

    fun isMine(comment: MomentComment): Boolean = comment.authorId == repository.myProfileId.value

    fun toggleReaction(type: ReactionType) {
        val current = repository.moments.value.firstOrNull { it.id == momentId }?.reactions?.myReaction
        val target = if (current == type) null else type
        viewModelScope.launch {
            val result = repository.setReaction(momentId, target)
            if (result is ApiResult.Failure) failed(result.error)
        }
    }

    fun updateDraft(value: String) {
        savedState[DRAFT_KEY] = value.take(COMMENT_MAX_LENGTH)
    }

    fun retryComments() {
        if (repository.moments.value.any { it.id == momentId }) return loadComments()
        status.update { it.copy(load = CommentsLoad.Loading) }
        viewModelScope.launch {
            val familyId = savedState.get<String>("familyId")
            if (familyId == null) {
                close(MomentMessage(MOMENT_GONE_MESSAGE))
                return@launch
            }
            when (val result = repository.restoreMoment(momentId, familyId)) {
                is ApiResult.Success -> loadComments()
                is ApiResult.Failure -> {
                    status.update { it.copy(load = CommentsLoad.Failed(momentErrorMessage(result.error))) }
                    if (result.error.isGone) close(MomentMessage(MOMENT_GONE_MESSAGE))
                }
            }
        }
    }

    fun loadMoreComments() {
        val current = status.value
        val cursor = current.nextCursor ?: return
        if (current.loadingMore) return
        status.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            when (val result = repository.loadComments(momentId, cursor)) {
                is ApiResult.Failure -> {
                    status.update { it.copy(loadingMore = false) }
                    failed(result.error)
                }
                is ApiResult.Success -> status.update { state ->
                    val known = state.comments.mapTo(HashSet()) { it.id }
                    state.copy(
                        comments = state.comments + result.value.items.filterNot { it.id in known },
                        nextCursor = result.value.nextCursor,
                        loadingMore = false,
                    )
                }
            }
        }
    }

    fun submit() {
        if (status.value.editing != null) saveEdit() else send()
    }

    fun startEditing(comment: MomentComment) {
        if (!isMine(comment) || comment.pending) return
        setEditing(comment)
        updateDraft(comment.text)
    }

    fun cancelEditing() {
        if (status.value.editing == null) return
        setEditing(null)
        updateDraft("")
    }

    fun deleteComment(comment: MomentComment) {
        if (!isMine(comment) || comment.pending) return
        val index = status.value.comments.indexOfFirst { it.id == comment.id }
        if (index < 0) return
        if (status.value.editing?.id == comment.id) cancelEditing()
        status.update { it.copy(comments = it.comments.filterNot { c -> c.id == comment.id }) }
        viewModelScope.launch {
            val result = repository.deleteComment(momentId, comment.id)
            if (result is ApiResult.Failure) {
                if (result.error.isGone) {
                    emit(MomentDetailEvent.Show(MomentMessage(COMMENT_GONE_MESSAGE)))
                } else {
                    status.update { state ->
                        val list = state.comments.toMutableList()
                        list.add(index.coerceAtMost(list.size), comment)
                        state.copy(comments = list)
                    }
                    failed(result.error)
                }
            }
        }
    }

    fun deleteMoment() {
        if (status.value.deletingMoment) return
        status.update { it.copy(deletingMoment = true) }
        closing = true
        viewModelScope.launch {
            when (val result = repository.deleteMoment(momentId)) {
                is ApiResult.Success -> emit(MomentDetailEvent.Close(MomentMessage(com.familyconnect.app.ui.common.model.UiText(com.familyconnect.app.R.string.moments_deleted), isError = false)))
                is ApiResult.Failure -> {
                    if (result.error.isGone) {
                        emit(MomentDetailEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)))
                    } else {
                        closing = false
                        status.update { it.copy(deletingMoment = false) }
                        emit(MomentDetailEvent.Show(MomentMessage(momentErrorMessage(result.error))))
                    }
                }
            }
        }
    }

    private fun loadComments() {
        val existingIds = status.value.comments.mapTo(HashSet()) { it.id }
        status.update { it.copy(load = CommentsLoad.Loading) }
        viewModelScope.launch {
            when (val result = repository.loadComments(momentId)) {
                is ApiResult.Failure -> {
                    status.update { it.copy(load = CommentsLoad.Failed(com.familyconnect.app.ui.common.model.UiText(com.familyconnect.app.R.string.moments_error_comments))) }
                    if (result.error.isGone) close(MomentMessage(MOMENT_GONE_MESSAGE))
                }
                is ApiResult.Success -> {
                    status.update { state ->
                        val loaded = result.value.items
                        val known = loaded.mapTo(HashSet()) { it.id }
                        state.copy(
                            // An older GET must not discard a POST that completed while it was in flight.
                            comments = loaded + state.comments.filter {
                                (it.pending || it.id !in existingIds) && it.id !in known
                            },
                            nextCursor = result.value.nextCursor,
                            load = CommentsLoad.Loaded,
                        )
                    }
                    restoreEditing()
                }
            }
        }
    }

    private fun restoreEditing() {
        val id = savedState.get<String>(EDITING_KEY) ?: return
        if (status.value.editing != null) return
        val comment = status.value.comments.firstOrNull { it.id == id }
        if (comment != null && isMine(comment)) {
            status.update { it.copy(editing = comment) }
        } else {
            setEditing(null)
            updateDraft("")
        }
    }

    private fun setEditing(comment: MomentComment?) {
        status.update { it.copy(editing = comment) }
        savedState[EDITING_KEY] = comment?.id
    }

    private fun send() {
        val text = draft.value.trim()
        if (text.isEmpty() || status.value.sending) return
        val clientCommentId = if (pendingCommentText == text && pendingCommentId != null) {
            pendingCommentId!!
        } else {
            UUID.randomUUID().toString()
        }
        pendingCommentId = clientCommentId
        pendingCommentText = text
        val now = Instant.now()
        val temp = MomentComment(
            id = "local-${UUID.randomUUID()}",
            momentId = momentId,
            authorId = repository.myProfileId.value.orEmpty(),
            authorName = "You",
            text = text,
            createdAt = now,
            pending = true,
        )
        status.update { it.copy(comments = it.comments + temp, sending = true) }
        updateDraft("")
        viewModelScope.launch {
            when (val result = repository.addComment(momentId, text, clientCommentId)) {
                is ApiResult.Success -> {
                    pendingCommentId = null
                    pendingCommentText = null
                    status.update { state ->
                        val real = result.value
                        val list = if (state.comments.any { it.id == temp.id }) {
                            state.comments.map { if (it.id == temp.id) real else it }
                        } else {
                            state.comments + real
                        }
                        state.copy(comments = list.distinctBy { it.id }, sending = false)
                    }
                }
                is ApiResult.Failure -> {
                    status.update { state -> state.copy(comments = state.comments.filterNot { it.id == temp.id }, sending = false) }
                    if (draft.value.isBlank()) updateDraft(text)
                    failed(result.error)
                }
            }
        }
    }

    private fun saveEdit() {
        val original = status.value.editing ?: return
        val text = draft.value.trim()
        if (text.isEmpty()) return
        setEditing(null)
        updateDraft("")
        if (text == original.text) return
        replaceComment(original.id) { it.copy(text = text, pending = true) }
        viewModelScope.launch {
            when (val result = repository.editComment(original.id, text)) {
                is ApiResult.Success -> replaceComment(original.id) { result.value }
                is ApiResult.Failure -> {
                    if (result.error.isGone) {
                        status.update { state -> state.copy(comments = state.comments.filterNot { it.id == original.id }) }
                        emit(MomentDetailEvent.Show(MomentMessage(COMMENT_GONE_MESSAGE)))
                    } else {
                        replaceComment(original.id) { original }
                        failed(result.error)
                    }
                }
            }
        }
    }

    private fun replaceComment(id: String, change: (MomentComment) -> MomentComment) {
        status.update { state -> state.copy(comments = state.comments.map { if (it.id == id) change(it) else it }) }
    }

    private fun failed(error: ApiError) {
        if (error.isGone) close(MomentMessage(MOMENT_GONE_MESSAGE))
        else emit(MomentDetailEvent.Show(MomentMessage(momentErrorMessage(error))))
    }

    private fun close(message: MomentMessage?) {
        if (closing) return
        closing = true
        emit(MomentDetailEvent.Close(message))
    }

    private fun emit(event: MomentDetailEvent) {
        events.trySend(event)
    }

    companion object {
        const val MOMENT_ID_ARG = "momentId"
        private const val DRAFT_KEY = "commentDraft"
        private const val EDITING_KEY = "editingCommentId"
        private val COMMENT_GONE_MESSAGE = com.familyconnect.app.ui.common.model.UiText(com.familyconnect.app.R.string.moments_comment_gone)
    }
}
