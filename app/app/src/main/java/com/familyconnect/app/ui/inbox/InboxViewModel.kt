package com.familyconnect.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.notifications.NotificationDto
import com.familyconnect.app.api.notifications.NotificationsRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.core.realtime.refetchSignals
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** The inbox (F19): the caller's notifications, newest first. */
@HiltViewModel
internal class InboxViewModel @Inject constructor(
    private val repository: NotificationsRepository,
    hints: RealtimeHints,
) : ViewModel() {
    private val _state = MutableStateFlow<InboxUiState>(InboxUiState.Loading)
    val state: StateFlow<InboxUiState> = _state.asStateFlow()

    private val noticeEvents = Channel<InboxNotice>(Channel.BUFFERED)
    val notices: Flow<InboxNotice> = noticeEvents.receiveAsFlow()
    private val targetEvents = Channel<InboxTarget>(Channel.BUFFERED)
    val openEvents: Flow<InboxTarget> = targetEvents.receiveAsFlow()

    /** Every row shown, newest first like the server's (latestAt, id) order. */
    private var rows: List<NotificationDto> = emptyList()
    private var olderCursor: String? = null
    private var loadedOlderPages = false
    /** The list request in flight: first load, refresh or an older page. One at a time. */
    private var listJob: Job? = null
    private var loadingMore = false
    private var opening: Job? = null
    private var markingAllRead: Job? = null

    init {
        retry()
        viewModelScope.launch {
            hints.refetchSignals(::changesInbox).collect {
                // The request in flight may have read the server before the change, so it is not enough.
                listJob?.join()
                refresh()
            }
        }
    }

    fun retry() {
        listJob?.cancel()
        loadingMore = false
        _state.value = InboxUiState.Loading
        listJob = viewModelScope.launch {
            when (val result = repository.list(null)) {
                is ApiResult.Success -> {
                    rows = result.value.items
                    olderCursor = result.value.nextCursor
                    loadedOlderPages = false
                    publish()
                }
                is ApiResult.Failure -> _state.value = InboxUiState.Error(inboxErrorMessage(result.error))
            }
        }
    }

    /**
     * Refetches the first page without a spinner (on return to the screen, or after a realtime hint).
     * An unread group row changes in place and moves to the top, so rows are matched by id; a row the
     * server no longer lists within the first page (deleted target, read in the chat) goes away.
     */
    fun refresh() {
        when (_state.value) {
            InboxUiState.Loading -> return
            is InboxUiState.Error -> return retry()
            else -> if (listJob?.isActive == true) return
        }
        listJob = viewModelScope.launch {
            val page = (repository.list(null) as? ApiResult.Success)?.value ?: return@launch
            val oldest = page.items.lastOrNull()
            rows = if (loadedOlderPages && page.nextCursor != null && oldest != null) {
                // Older pages stay as loaded, and the cursor past them stays valid.
                val ids = page.items.mapTo(HashSet()) { it.id }
                page.items + rows.filter { it.id !in ids && byLatest.compare(it, oldest) < 0 }
            } else {
                olderCursor = page.nextCursor
                loadedOlderPages = false
                page.items
            }
            publish()
        }
    }

    fun loadMore() {
        val cursor = olderCursor ?: return
        if (_state.value !is InboxUiState.Content || listJob?.isActive == true) return
        loadingMore = true
        publish()
        listJob = viewModelScope.launch {
            try {
                when (val result = repository.list(cursor)) {
                    is ApiResult.Success -> {
                        val ids = rows.mapTo(HashSet()) { it.id }
                        rows = rows + result.value.items.filter { it.id !in ids }
                        olderCursor = result.value.nextCursor
                        loadedOlderPages = true
                    }
                    is ApiResult.Failure -> notify(result.error, ::loadMore)
                }
            } finally {
                loadingMore = false
                publish()
            }
        }
    }

    /**
     * Marks the row read, then opens its target. Mark read doubles as the existence check: the server
     * answers 404 when the target was deleted, so the row is dropped with a message instead. A row
     * that names no target (its moment or sender is gone) is read and says the same.
     */
    fun open(id: String) {
        val row = rows.firstOrNull { it.id == id } ?: return
        if (opening?.isActive == true) return
        if (row.kind == NotificationType.Unknown) {
            noticeEvents.trySend(InboxNotice("Update the app to open this."))
            return
        }
        val target = row.target()
        opening = viewModelScope.launch {
            when (val result = repository.markRead(id)) {
                is ApiResult.Success -> {
                    markReadLocally { it.id == id }
                    if (target == null) noticeEvents.send(InboxNotice(NO_LONGER_AVAILABLE)) else targetEvents.send(target)
                }
                is ApiResult.Failure -> when {
                    (result.error as? ApiError.Unexpected)?.status == 404 -> {
                        rows = rows.filterNot { it.id == id }
                        publish()
                        noticeEvents.send(InboxNotice(NO_LONGER_AVAILABLE))
                    }
                    // The target would fail the same way.
                    result.error == ApiError.Unauthorized || result.error == ApiError.AppUpdateRequired ->
                        notify(result.error)
                    // Offline or a server error: the target screen reports its own errors; the row stays unread.
                    else -> if (target == null) notify(result.error) else targetEvents.send(target)
                }
            }
        }
    }

    fun markAllRead() {
        if (rows.none { it.readAt == null } || markingAllRead?.isActive == true) return
        markingAllRead = viewModelScope.launch {
            when (val result = repository.markAllRead()) {
                is ApiResult.Success -> markReadLocally { true }
                is ApiResult.Failure -> notify(result.error, ::markAllRead)
            }
        }
    }

    /** A refresh sent before the read would bring the rows back unread, so it is sent again. */
    private fun markReadLocally(which: (NotificationDto) -> Boolean) {
        val now = Instant.now().toString()
        rows = rows.map { if (it.readAt == null && which(it)) it.copy(readAt = now) else it }
        publish()
        if (!loadingMore && listJob?.isActive == true) {
            listJob?.cancel()
            refresh()
        }
    }

    private fun publish() {
        _state.value = if (rows.isEmpty()) {
            InboxUiState.Empty
        } else {
            InboxUiState.Content(rows.map { it.toItem() }, canLoadMore = olderCursor != null, loadingMore = loadingMore)
        }
    }

    private fun notify(error: ApiError, retry: (() -> Unit)? = null) {
        noticeEvents.trySend(InboxNotice(inboxErrorMessage(error), retry))
    }
}

internal fun inboxErrorMessage(error: ApiError): String = when (error) {
    ApiError.Network -> "Couldn't reach the server. Check your connection and try again."
    ApiError.Unauthorized -> "Your session has expired. Sign in again."
    ApiError.AppUpdateRequired -> "Update the app to keep using it."
    else -> "Something went wrong. Please try again."
}

private const val NO_LONGER_AVAILABLE = "This is no longer available. It may have been deleted."

/** Oldest first; rows are listed in the reverse order. */
private val byLatest: Comparator<NotificationDto> =
    compareBy<NotificationDto> { Instant.parse(it.latestAt) }.thenBy { it.id }

/** The Swagger enum `NotificationType`; [Unknown] keeps rows of a newer server readable. */
private enum class NotificationType { MEMBER_JOINED, COMMENT_ADDED, CHECKIN_CREATED, DM_RECEIVED, GROUP_MESSAGES, HELP_REQUESTED, Unknown }

private val NotificationDto.kind: NotificationType
    get() = NotificationType.entries.firstOrNull { it.name == type } ?: NotificationType.Unknown

private fun NotificationDto.target(): InboxTarget? = when (kind) {
    NotificationType.MEMBER_JOINED -> InboxTarget.FamilyMembers(familyId)
    NotificationType.COMMENT_ADDED -> parentId?.let { InboxTarget.Moment(momentId = it, familyId = familyId) }
    NotificationType.GROUP_MESSAGES, NotificationType.HELP_REQUESTED -> InboxTarget.GroupChat(familyId)
    NotificationType.DM_RECEIVED -> actorId?.let { InboxTarget.DirectChat(familyId, peerUserId = it, peerName = actorDisplayName) }
    NotificationType.CHECKIN_CREATED -> InboxTarget.CheckIns(familyId)
    NotificationType.Unknown -> null
}

private fun NotificationDto.toItem(): InboxItem {
    val actor = actorDisplayName ?: "A former member"
    val (title, detail) = when (kind) {
        NotificationType.GROUP_MESSAGES ->
            (if (count == 1) "1 new message in the family chat" else "$count new messages in the family chat") to
                actorDisplayName?.let { "Latest from $it" }
        NotificationType.COMMENT_ADDED -> "$actor commented on a moment" to null
        NotificationType.MEMBER_JOINED -> "$actor joined the family" to null
        NotificationType.CHECKIN_CREATED -> "$actor checked in" to null
        NotificationType.DM_RECEIVED -> "$actor sent you a message" to null
        // One row per help message, never part of the "new messages" row.
        NotificationType.HELP_REQUESTED -> "$actor asked for help" to "In the family chat"
        NotificationType.Unknown -> "New activity" to null
    }
    return InboxItem(id, title, detail, Instant.parse(latestAt), readAt == null, isHelp = kind == NotificationType.HELP_REQUESTED)
}
