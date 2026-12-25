package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.LOCATION
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.chat.PHOTO
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.drafts.DraftStore
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.OutboxMessage
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.core.outbox.isRetryable
import com.familyconnect.app.core.network.valueOr
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.model.ChatMessage
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val MESSAGE_MAX_LENGTH = 4000

internal sealed interface ChatUiState {
    data object Loading : ChatUiState
    data class Error(val message: UiText, val canRetry: Boolean = true) : ChatUiState
    data class Content(
        val messages: List<ChatMessage>,
        val canLoadMore: Boolean,
        val loadingOlder: Boolean = false,
        val members: MemberNames = MemberNames.Unavailable,
        val isDirect: Boolean = false,
        val capturingSnapshot: Boolean = false,
        val sendingPhoto: Boolean = false,
        val mapSnapshot: LocationSnapshotDto? = null,
    ) : ChatUiState {
        val showsSenders: Boolean get() = !isDirect

        fun senderAt(index: Int): Sender? =
            if (showsSenders && startsSenderRun(messages, index)) members.senderOf(messages[index].senderId) else null
    }
}

internal data class ChatNotice(val text: UiText, val retry: (() -> Unit)? = null)

private data class OpenConversation(val id: String, val myUserId: String)

private enum class Reopen { SAME, MOVED, CLOSED, UNREACHABLE }

@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
    private val families: FamilyRepository,
    private val outbox: MessageOutbox,
    private val hints: RealtimeHints,
    private val fixes: LocationFixSource,
    private val drafts: DraftStore,
    private val uploads: MomentUploadRepository,
    private val encoder: UploadPhotoEncoder,
) : ViewModel() {
    private val familyId: String = checkNotNull(savedState["familyId"])
    val peerUserId: String? = savedState["peer"]
    val title: UiText = (savedState["name"] as String?)?.let { UiText(R.string.chat_person_title, it) }
        ?: UiText(R.string.chat_family_chat)
    val draft = savedState.getStateFlow("draft", "")
    private val draftEpoch = drafts.epoch()
    private var hasCurrentDraft = false

    private val _state = MutableStateFlow<ChatUiState>(ChatUiState.Loading)
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val events = Channel<ChatNotice>(Channel.BUFFERED)
    val notices: Flow<ChatNotice> = events.receiveAsFlow()

    private var openConversation: OpenConversation? = null
    private var members: MemberNames = MemberNames.Unavailable
    private var membersJob: Job? = null
    private var olderCursor: String? = null
    private var outboxJob: Job? = null
    private var watchedConversationId: String? = null
    private var refreshJob: Job? = null
    private var outboxItems = emptyList<OutboxMessage>()
    private var observedOutboxIds = emptySet<String>()
    private val sentIds = HashSet<String>()
    private var visible = false
    private var readUpTo: Pair<String, String?>? = null

    init {
        load()
        loadMembersIfNeeded()
        refetchOnHints()
    }

    private fun refetchOnHints() = viewModelScope.launch {
        hints.events.collect { event ->
            val forThisChat = event is RealtimeEvent.MessageCreated && event.conversationId == openConversation?.id
            if (forThisChat || event == RealtimeEvent.Resync) refresh()
        }
    }

    private fun loadMembersIfNeeded() {
        if (peerUserId != null || membersJob?.isActive == true) return
        val known = members
        val shown = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
        if (known is MemberNames.Loaded && shown.all { it.isMine || it.senderId in known.byUserId }) return
        membersJob = viewModelScope.launch {
            val result = families.members(familyId)
            if (result !is ApiResult.Success) return@launch
            members = MemberNames.Loaded(result.value.associate { it.userId to it.displayName })
            _state.update { if (it is ChatUiState.Content) it.copy(members = members) else it }
        }
    }

    fun setVisible(visible: Boolean) {
        this.visible = visible
        markReadIfNeeded()
    }

    private fun markReadIfNeeded() {
        if (!visible) return
        val conversation = openConversation ?: return
        val shown = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
        val newest = shown.lastOrNull { it.id != null && !it.isMine }?.id
        val target = conversation.id to newest
        if (readUpTo == target) return
        readUpTo = target
        viewModelScope.launch {
            if (repository.markRead(conversation.id) is ApiResult.Failure && readUpTo == target) readUpTo = null
        }
    }

    fun updateDraft(value: String) {
        hasCurrentDraft = true
        savedState["draft"] = value
        openConversation?.let { drafts.saveMessageDraft(draftEpoch, familyId, it.id, value) }
    }

    private suspend fun restoreDraft(conversation: OpenConversation) {
        if (!hasCurrentDraft) {
            val saved = drafts.messageDraft(draftEpoch, conversation.id)
            if (!hasCurrentDraft) savedState["draft"] = saved.orEmpty().take(MESSAGE_MAX_LENGTH)
        }
        hasCurrentDraft = true
        drafts.saveMessageDraft(draftEpoch, familyId, conversation.id, draft.value)
    }

    fun retry() {
        _state.value = ChatUiState.Loading
        load()
        loadMembersIfNeeded()
    }

    private fun load() = viewModelScope.launch {
        val conversation = openConversation?.takeIf { peerUserId == null } ?: run {
            val me = repository.myUserId().valueOr { return@launch fail(it) }
            val id = if (peerUserId == null) {
                repository.groupConversation(familyId).valueOr { return@launch fail(it) }.id
            } else {
                repository.directConversation(familyId, peerUserId, orCached = true).valueOr { return@launch failDirect(it) }.id
            }
            OpenConversation(id, me).also {
                openConversation = it
                restoreDraft(it)
            }
        }
        show(conversation, repository.messages(conversation.id, cursor = null).valueOr { return@launch fail(it) })
    }

    private fun show(conversation: OpenConversation, page: MessagePageDto) {
        olderCursor = page.nextCursor
        _state.value = ChatUiState.Content(
            page.items.toModels(conversation),
            page.nextCursor != null,
            members = members,
            isDirect = peerUserId != null,
        )
        watchOutbox(conversation)
        showOutbox(conversation, outboxItems)
        markReadIfNeeded()
    }

    private fun watchOutbox(conversation: OpenConversation) {
        if (watchedConversationId == conversation.id) return
        outboxJob?.cancel()
        watchedConversationId = conversation.id
        outboxItems = emptyList()
        observedOutboxIds = emptySet()
        outboxJob = viewModelScope.launch {
            outbox.messages(conversation.id).collect { items ->
                val sentIdsBefore = outboxItems.filter { it.state == OutboxState.SENT }.mapTo(HashSet()) { it.clientMessageId }
                val newlySent = items.any { it.state == OutboxState.SENT && it.clientMessageId !in sentIdsBefore }
                outboxItems = items
                showOutbox(conversation, items)
                if (newlySent) refreshMessages(conversation)
            }
        }
    }

    private fun showOutbox(conversation: OpenConversation, items: List<OutboxMessage>) {
        val ids = items.mapTo(HashSet()) { it.clientMessageId }
        _state.update { current ->
            if (current !is ChatUiState.Content) return@update current
            val retained = current.messages.filterNot {
                it.id == null && it.clientMessageId in observedOutboxIds && it.clientMessageId !in ids
            }
            val pendingIds = retained.filter { it.id == null }.mapTo(HashSet()) { it.clientMessageId }
            val newest = retained.mapNotNull { it.createdAt }.maxOrNull()
            val delivered = items.mapNotNull { it.sentMessage }.filter {
                it.clientMessageId in pendingIds || newest == null || !Instant.parse(it.createdAt).isBefore(newest)
            }
            val shownIds = retained.mapNotNullTo(HashSet()) { it.id }
            sentIds += delivered.filter { it.id !in shownIds }.map { it.id }
            current.copy(messages = mergeMessages(retained,
                items.filter { it.state != OutboxState.SENT }.map { it.toModel(conversation.myUserId) } +
                    delivered.map { it.toModel(conversation.myUserId) },
            ))
        }
        observedOutboxIds = ids
    }

    private suspend fun reopenDirect(held: OpenConversation, resending: String? = null): Reopen {
        if (peerUserId == null) return Reopen.SAME
        val current = repository.directConversation(familyId, peerUserId)
            .valueOr { return if (it.isNotFound) Reopen.CLOSED else Reopen.UNREACHABLE }
        if (current.id == held.id) return Reopen.SAME
        val moved = held.copy(id = current.id)
        val page = repository.messages(moved.id, cursor = null).valueOr { return Reopen.UNREACHABLE }
        val unsent = (_state.value as? ChatUiState.Content)?.messages.orEmpty()
            .filter { it.id == null && it.clientMessageId != resending }
            .map { it.copy(clientMessageId = UUID.randomUUID().toString(), status = MessageStatus.FAILED, failureReason = null) }
        openConversation = moved
        restoreDraft(moved)
        show(moved, page)
        mergeIntoContent(unsent)
        return Reopen.MOVED
    }

    fun refresh() {
        if ((_state.value as? ChatUiState.Error)?.canRetry == true) return retry()
        loadMembersIfNeeded()
        val conversation = openConversation ?: return
        if (peerUserId == null) return refreshMessages(conversation)
        viewModelScope.launch {
            if (reopenDirect(conversation) != Reopen.MOVED) refreshMessages(conversation)
        }
    }

    private fun refreshMessages(conversation: OpenConversation) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val page = repository.messages(conversation.id, cursor = null, refresh = true)
                .valueOr { return@launch readFailed(conversation, it, retry = ::refresh) }
            val incoming = page.items.toModels(conversation)
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val shownIds = current.messages.mapNotNullTo(HashSet()) { it.id }
                val oldest = page.items.lastOrNull()?.id
                val hasGap = page.nextCursor != null && shownIds.isNotEmpty() && oldest != null &&
                    (oldest !in shownIds || oldest in sentIds)
                if (!hasGap) return@update current.copy(messages = mergeMessages(current.messages, incoming))
                olderCursor = page.nextCursor
                val unsent = current.messages.filter { it.id == null }
                current.copy(messages = mergeMessages(unsent, incoming), canLoadMore = true)
            }
            loadMembersIfNeeded()
            if (conversation.id == openConversation?.id) markReadIfNeeded()
        }
    }

    fun loadOlder() {
        val conversation = openConversation ?: return
        val cursor = olderCursor ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.loadingOlder) return
        _state.value = content.copy(loadingOlder = true)
        viewModelScope.launch {
            val result = repository.messages(conversation.id, cursor)
            if (result is ApiResult.Success) olderCursor = result.value.nextCursor
            _state.update { current ->
                if (current !is ChatUiState.Content) return@update current
                val merged = (result as? ApiResult.Success)?.let { mergeMessages(current.messages, it.value.items.toModels(conversation)) }
                current.copy(messages = merged ?: current.messages, canLoadMore = olderCursor != null, loadingOlder = false)
            }
            if (result is ApiResult.Failure) readFailed(conversation, result.error, retry = ::loadOlder)
        }
    }

    fun send() {
        val text = draft.value.trim()
        if (text.isEmpty() || _state.value !is ChatUiState.Content) return
        if (text.length > MESSAGE_MAX_LENGTH) {
            events.trySend(ChatNotice(UiText(R.string.chat_message_too_long, MESSAGE_MAX_LENGTH)))
            return
        }
        updateDraft("")
        deliver(UUID.randomUUID().toString(), text)
    }

    fun openSnapshot(clientMessageId: String) {
        val content = _state.value as? ChatUiState.Content ?: return
        val location = content.messages.firstOrNull { it.clientMessageId == clientMessageId }?.location ?: return
        _state.value = content.copy(mapSnapshot = location)
    }

    fun sendPhoto(uri: String) {
        val conversation = openConversation ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.sendingPhoto) return
        _state.value = content.copy(sendingPhoto = true)
        viewModelScope.launch {
            try {
                val jpeg = encoder.encode(uri)
                when (val uploaded = uploads.uploadPhoto(familyId, jpeg) { }) {
                    is ApiResult.Success -> {
                        val id = UUID.randomUUID().toString()
                        mergeIntoContent(
                            listOf(
                                unsent(id, LEGACY_PHOTO_BODY, MessageStatus.PENDING, conversation.myUserId)
                                    .copy(mediaId = uploaded.value.id, placeholder = UiText(R.string.chat_photo_message))
                            )
                        )
                        when (val outcome = outbox.sendPhoto(familyId, conversation.id, id, uploaded.value.id)) {
                            is SendOutcome.Sent -> {
                                sentIds += outcome.message.id
                                mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                            }
                            SendOutcome.Queued, SendOutcome.Failed -> Unit
                            is SendOutcome.Rejected -> handlePhotoRejected(id, uploaded.value.id, LEGACY_PHOTO_BODY, outcome.error)
                        }
                    }
                    is ApiResult.Failure -> notify(uploaded.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                events.trySend(ChatNotice(UiText(R.string.chat_photo_read_error)))
            } finally {
                _state.update { if (it is ChatUiState.Content) it.copy(sendingPhoto = false) else it }
            }
        }
    }

    fun closeSnapshot() {
        val content = _state.value as? ChatUiState.Content ?: return
        _state.value = content.copy(mapSnapshot = null)
    }

    fun sendSnapshot(precise: Boolean?) {
        val conversation = openConversation ?: return
        val content = _state.value as? ChatUiState.Content ?: return
        if (content.isDirect || content.capturingSnapshot) return
        if (precise == null) {
            showLocationPermissionNotice()
            return
        }
        _state.value = content.copy(capturingSnapshot = true)
        viewModelScope.launch {
            val fix = try {
                withTimeoutOrNull(8_000) { fixes.current(precise) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                showLocationPermissionNotice()
                return@launch
            } catch (_: Exception) {
                null
            } finally {
                _state.update { if (it is ChatUiState.Content) it.copy(capturingSnapshot = false) else it }
            }
            val accuracy = fix?.accuracyMeters?.toDouble()
            val capturedAt = fix?.capturedAt
            if (fix == null || capturedAt == null || fix.latitude !in -90.0..90.0 || fix.longitude !in -180.0..180.0 ||
                accuracy == null || !accuracy.isFinite() || accuracy < 0
            ) {
                events.trySend(ChatNotice(UiText(R.string.chat_location_unavailable)))
                return@launch
            }
            val id = UUID.randomUUID().toString()
            val snapshot = LocationSnapshotDto(fix.latitude, fix.longitude, accuracy, capturedAt.toString())
            deliverSnapshot(
                conversation,
                unsent(id, "", MessageStatus.PENDING, conversation.myUserId)
                    .copy(location = snapshot, placeholder = UiText(R.string.chat_location_message)),
            )
        }
    }

    private fun showLocationPermissionNotice() {
        events.trySend(ChatNotice(UiText(R.string.chat_location_permission)))
    }

    private fun deliverSnapshot(conversation: OpenConversation, message: ChatMessage) {
        val snapshot = requireNotNull(message.location)
        mergeIntoContent(listOf(message.copy(status = MessageStatus.PENDING)))
        viewModelScope.launch {
            when (val result = repository.sendSnapshot(conversation.id, message.clientMessageId, snapshot)) {
                is ApiResult.Success -> {
                    sentIds += result.value.id
                    mergeIntoContent(listOf(result.value.toModel(conversation.myUserId)))
                }
                is ApiResult.Failure -> {
                    if (result.error.isRetryable) {
                        mergeIntoContent(listOf(message.copy(status = MessageStatus.FAILED)))
                    } else {
                        _state.update { current ->
                            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                                it.id == null && it.clientMessageId == message.clientMessageId
                            }) else current
                        }
                        notify(result.error)
                    }
                }
            }
        }
    }

    fun retrySend(clientMessageId: String) {
        val content = _state.value as? ChatUiState.Content ?: return
        val failed = content.messages.firstOrNull { it.clientMessageId == clientMessageId && it.status == MessageStatus.FAILED } ?: return
        val conversation = openConversation ?: return
        if (failed.isHelp) {
            val request = outboxItems.firstOrNull { it.clientMessageId == clientMessageId && it.isHelp } ?: return
            mergeIntoContent(listOf(failed.copy(status = MessageStatus.PENDING)))
            viewModelScope.launch {
                when (val outcome = outbox.sendHelp(familyId, conversation.id, clientMessageId, request.body, request.location)) {
                    is SendOutcome.Sent -> {
                        sentIds += outcome.message.id
                        mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                    }
                    SendOutcome.Queued, SendOutcome.Failed -> Unit
                    is SendOutcome.Rejected -> {
                        _state.update { current ->
                            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                                it.id == null && it.clientMessageId == clientMessageId
                            }) else current
                        }
                        notify(outcome.error)
                    }
                }
            }
        }
        else if (failed.location != null) deliverSnapshot(conversation, failed)
        else if (failed.mediaId != null) deliverPhoto(failed.clientMessageId, failed.mediaId, failed.text)
        else deliver(failed.clientMessageId, failed.text)
    }

    private fun deliverPhoto(clientMessageId: String, mediaId: String, body: String) {
        val conversation = openConversation ?: return
        mergeIntoContent(
            listOf(
                unsent(clientMessageId, body, MessageStatus.PENDING, conversation.myUserId)
                    .copy(mediaId = mediaId, placeholder = UiText(R.string.chat_photo_message)),
            ),
        )
        viewModelScope.launch {
            when (val outcome = outbox.sendPhoto(familyId, conversation.id, clientMessageId, mediaId)) {
                is SendOutcome.Sent -> {
                    sentIds += outcome.message.id
                    mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                }
                SendOutcome.Queued, SendOutcome.Failed -> Unit
                is SendOutcome.Rejected -> handlePhotoRejected(clientMessageId, mediaId, body, outcome.error)
            }
        }
    }

    private suspend fun handlePhotoRejected(clientMessageId: String, mediaId: String, body: String, error: ApiError) {
        val conversation = openConversation ?: return
        val reopen = if (error.isNotFound) reopenDirect(conversation, resending = clientMessageId) else Reopen.SAME
        if (reopen == Reopen.MOVED) return deliverPhoto(clientMessageId, mediaId, body)
        if (reopen == Reopen.UNREACHABLE) {
            return mergeIntoContent(listOf(unsent(clientMessageId, body, MessageStatus.FAILED, conversation.myUserId).copy(mediaId = mediaId)))
        }
        _state.update { current ->
            if (current is ChatUiState.Content) current.copy(messages = current.messages.filterNot {
                it.id == null && it.clientMessageId == clientMessageId
            }) else current
        }
        if (reopen == Reopen.CLOSED) events.trySend(ChatNotice(closedDirectMessage)) else notify(error)
    }

    private fun deliver(clientMessageId: String, text: String) {
        val conversation = openConversation ?: return
        mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.PENDING, conversation.myUserId)))
        viewModelScope.launch {
            when (val outcome = outbox.send(familyId, conversation.id, clientMessageId, text)) {
                is SendOutcome.Sent -> {
                    sentIds += outcome.message.id
                    mergeIntoContent(listOf(outcome.message.toModel(conversation.myUserId)))
                }
                SendOutcome.Queued, SendOutcome.Failed -> Unit
                is SendOutcome.Rejected -> {
                    val reopen = if (outcome.error.isNotFound) reopenDirect(conversation, resending = clientMessageId) else Reopen.SAME
                    if (reopen == Reopen.MOVED) return@launch deliver(clientMessageId, text)
                    if (reopen == Reopen.UNREACHABLE) {
                        return@launch mergeIntoContent(listOf(unsent(clientMessageId, text, MessageStatus.FAILED, conversation.myUserId)))
                    }
                    _state.update { current ->
                        if (current is ChatUiState.Content) {
                            current.copy(messages = current.messages.filterNot { it.id == null && it.clientMessageId == clientMessageId })
                        } else current
                    }
                    if (reopen == Reopen.CLOSED) events.trySend(ChatNotice(closedDirectMessage)) else notify(outcome.error)
                }
            }
        }
    }

    private fun mergeIntoContent(incoming: List<ChatMessage>) = _state.update { current ->
        if (current is ChatUiState.Content) current.copy(messages = mergeMessages(current.messages, incoming)) else current
    }

    private fun fail(error: ApiError) {
        _state.value = ChatUiState.Error(chatErrorMessage(error))
    }

    private suspend fun readFailed(conversation: OpenConversation, error: ApiError, retry: () -> Unit) {
        when (if (error.isNotFound) reopenDirect(conversation) else Reopen.SAME) {
            Reopen.MOVED -> Unit
            Reopen.CLOSED -> _state.value = ChatUiState.Error(closedDirectMessage, canRetry = false)
            Reopen.SAME, Reopen.UNREACHABLE -> notify(error, retry)
        }
    }

    private val closedDirectMessage get() = UiText(R.string.chat_closed_direct, title)

    private fun failDirect(error: ApiError) {
        _state.value = if (error.isNotFound) {
            ChatUiState.Error(closedDirectMessage, canRetry = false)
        } else {
            ChatUiState.Error(chatErrorMessage(error))
        }
    }

    private fun notify(error: ApiError, retry: (() -> Unit)? = null) {
        events.trySend(ChatNotice(chatErrorMessage(error), retry))
    }
}

private fun unsent(clientMessageId: String, text: String, status: MessageStatus, myUserId: String) =
    ChatMessage(id = null, clientMessageId = clientMessageId, text = text, isMine = true, createdAt = null, status = status, senderId = myUserId)

private fun List<MessageDto>.toModels(conversation: OpenConversation) =
    mergeMessages(emptyList(), map { it.toModel(conversation.myUserId) })

private fun MessageDto.displayText(): UiText? = when (type) {
    "TEXT", "HELP" -> null
    LOCATION -> UiText(R.string.chat_location_message)
    PHOTO -> UiText(R.string.chat_photo_message)
    else -> UiText(R.string.chat_unsupported_message)
}

private fun MessageDto.toModel(myUserId: String) = ChatMessage(
    id = id,
    clientMessageId = clientMessageId,
    text = body.orEmpty(),
    isMine = senderId == myUserId,
    createdAt = Instant.parse(createdAt),
    status = MessageStatus.SENT,
    senderId = senderId,
    location = location.takeIf { type == LOCATION || type == "HELP" },
    mediaId = mediaId.takeIf { type == PHOTO },
    isHelp = type == "HELP",
    placeholder = displayText(),
)

private fun OutboxMessage.toModel(myUserId: String) = unsent(
    clientMessageId,
    body,
    when (state) {
        OutboxState.QUEUED -> MessageStatus.QUEUED
        OutboxState.FAILED -> MessageStatus.FAILED
        else -> MessageStatus.PENDING
    },
    myUserId,
).copy(
    failureReason = failureReason,
    mediaId = mediaId,
    location = location,
    isHelp = isHelp,
    placeholder = when {
        isHelp -> null
        mediaId != null -> UiText(R.string.chat_photo_message)
        location != null -> UiText(R.string.chat_location_message)
        else -> null
    },
)

private val ApiError.isNotFound: Boolean get() = (this as? ApiError.Unexpected)?.status == 404

internal fun chatErrorMessage(error: ApiError): UiText = when {
    error == ApiError.Network -> UiText(R.string.chat_error_network)
    error == ApiError.Unauthorized -> UiText(R.string.chat_error_session)
    error is ApiError.Validation -> UiText(R.string.chat_error_validation)
    (error as? ApiError.Unexpected)?.status == 404 -> UiText(R.string.chat_error_unavailable)
    (error as? ApiError.Unexpected)?.code == "CLIENT_MESSAGE_ID_REUSED" -> UiText(R.string.chat_error_conflict)
    else -> UiText(R.string.chat_error_general)
}
