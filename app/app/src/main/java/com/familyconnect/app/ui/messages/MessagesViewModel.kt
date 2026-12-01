package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.RealtimeDispatcher
import com.familyconnect.app.core.realtime.Refetch
import com.familyconnect.app.repository.chatrepository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class FamilyOption(val id: String, val name: String)
internal data class DirectRow(val conversationId: String, val name: String)
internal data class MemberRow(val userId: String, val name: String)

/** A conversation to open, with the title the thread shows. */
internal data class OpenChat(val conversationId: String, val title: String)

internal sealed interface MessagesUiState {
    data object Loading : MessagesUiState
    data class Failed(val error: ApiError) : MessagesUiState
    data object NoFamily : MessagesUiState
    data class Ready(
        val families: List<FamilyOption>,
        val family: FamilyOption,
        val groupConversationId: String,
        /** The caller's DMs, newest first. */
        val directs: List<DirectRow>,
        /** Other members the caller has no DM with yet. */
        val members: List<MemberRow>,
        val opening: Boolean = false,
        val openFailed: Boolean = false,
    ) : MessagesUiState
}

/** The Messages tab: the family group chat first, then DMs, then members to start a DM with. */
@HiltViewModel
internal class MessagesViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ChatRepository,
    private val realtime: RealtimeDispatcher,
) : ViewModel() {
    private val _state = MutableStateFlow<MessagesUiState>(MessagesUiState.Loading)
    val state = _state.asStateFlow()
    private val openChannel = Channel<OpenChat>(Channel.BUFFERED)
    val openChat = openChannel.receiveAsFlow()

    /** Bumped by [selectFamily], so a reload that started before a switch never shows the old family. */
    private var selection = 0

    /** Called each time the tab opens, so a DM started last time shows up. Keeps the list while it reloads. */
    fun load() {
        if (_state.value !is MessagesUiState.Ready) _state.value = MessagesUiState.Loading
        viewModelScope.launch { fetchSelected()?.let { _state.value = it.orFailed() } }
    }

    /**
     * Reloads the list on a message in the shown family (a new DM shows up) and after a reconnect
     * or resume. Keeps the list when a reload fails. The tab calls this only while it is visible.
     */
    suspend fun followRealtime() {
        realtime.messages
            .filter { it !is Refetch.Changed || it.hint.familyId == (_state.value as? MessagesUiState.Ready)?.family?.id }
            .conflate()
            .collect {
                if (_state.value == MessagesUiState.Loading) return@collect
                val result = fetchSelected() ?: return@collect
                _state.update { current ->
                    val fresh = result.orFailed()
                    when {
                        current !is MessagesUiState.Ready -> fresh
                        fresh is MessagesUiState.Ready -> fresh.copy(opening = current.opening, openFailed = current.openFailed)
                        fresh is MessagesUiState.Failed -> current
                        else -> fresh
                    }
                }
            }
    }

    fun selectFamily(familyId: String) {
        if ((_state.value as? MessagesUiState.Ready)?.family?.id == familyId) return
        savedState[FAMILY_ID] = familyId
        selection++
        _state.value = MessagesUiState.Loading
        viewModelScope.launch { fetchSelected()?.let { _state.value = it.orFailed() } }
    }

    fun openGroup() {
        val ready = _state.value as? MessagesUiState.Ready ?: return
        openChannel.trySend(OpenChat(ready.groupConversationId, ready.family.name))
    }

    fun openDirect(row: DirectRow) {
        openChannel.trySend(OpenChat(row.conversationId, row.name))
    }

    /** Get-or-create the DM on the server, then open it. The server keeps one DM per pair. */
    fun startDirect(member: MemberRow) {
        val ready = _state.value as? MessagesUiState.Ready ?: return
        if (ready.opening) return
        update { it.copy(opening = true, openFailed = false) }
        viewModelScope.launch {
            when (val result = repository.openDirectConversation(ready.family.id, member.userId)) {
                is ApiResult.Success -> {
                    update { it.copy(opening = false) }
                    openChannel.send(OpenChat(result.value, member.name))
                }
                is ApiResult.Failure -> update { it.copy(opening = false, openFailed = true) }
            }
        }
    }

    /** [fetch], or null when the user picked another family while it ran. Main thread only. */
    private suspend fun fetchSelected(): ApiResult<MessagesUiState>? {
        val started = selection
        val result = fetch()
        return result.takeIf { started == selection }
    }

    private suspend fun fetch(): ApiResult<MessagesUiState> = coroutineScope {
        val me = when (val result = repository.myUserId()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value
        }
        val families = when (val result = repository.families()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value.map { FamilyOption(it.id, it.name) }
        }
        val family = families.firstOrNull { it.id == savedState.get<String>(FAMILY_ID) } ?: families.firstOrNull()
            ?: return@coroutineScope ApiResult.Success(MessagesUiState.NoFamily)
        val group = async { repository.groupConversationId(family.id) }
        val directs = async { repository.directConversations(family.id) }
        val members = async { repository.members(family.id) }
        val groupId = when (val result = group.await()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value
        }
        val dms = when (val result = directs.await()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value
        }
        val others = when (val result = members.await()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value.filter { it.userId != me }
        }
        val names = others.associate { it.userId to it.displayName }
        val peers = dms.mapTo(HashSet()) { it.peerUserId }
        ApiResult.Success(
            MessagesUiState.Ready(
                families = families,
                family = family,
                groupConversationId = groupId,
                // A peer who left the family keeps the thread but is no longer in the roster.
                directs = dms.map { DirectRow(it.id, names[it.peerUserId] ?: "Former member") },
                members = others.filter { it.userId !in peers }.map { MemberRow(it.userId, it.displayName) },
            ),
        )
    }

    private fun ApiResult<MessagesUiState>.orFailed() = when (this) {
        is ApiResult.Success -> value
        is ApiResult.Failure -> MessagesUiState.Failed(error)
    }

    private fun update(transform: (MessagesUiState.Ready) -> MessagesUiState.Ready) {
        _state.update { if (it is MessagesUiState.Ready) transform(it) else it }
    }

    private companion object {
        const val FAMILY_ID = "familyId"
    }
}
