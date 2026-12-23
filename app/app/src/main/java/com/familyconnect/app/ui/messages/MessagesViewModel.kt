package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.valueOr
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.chat.chatErrorMessage
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Collator
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface MessagesLoad {
    data object Loading : MessagesLoad
    data object Loaded : MessagesLoad
    /** The caller has no active Family, so there is no chat to list (ADR 0007: zero or one Family). */
    data object NoFamily : MessagesLoad
    data class Error(val message: UiText) : MessagesLoad
}

/**
 * A Profile has at most one active Family (ADR 0007), so the list is that Family's group chat
 * followed by a direct conversation with each other Family Member, by name (F17: choose a member,
 * then the server gets or creates the conversation when it is opened).
 */
@HiltViewModel
internal class MessagesViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val families: FamilyRepository,
    private val chat: ChatRepository,
) : ViewModel() {
    val query = savedState.getStateFlow("query", "")
    private val chats = MutableStateFlow<List<Conversation>>(emptyList())

    val conversations: StateFlow<List<Conversation>> = combine(chats, query) { all, text ->
        all.filter { it.name.contains(text, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _load = MutableStateFlow<MessagesLoad>(MessagesLoad.Loading)
    /** The family request. After a failed member list only the group chat stays listed. */
    val load: StateFlow<MessagesLoad> = _load

    private var shownBefore = false
    private var loadJob: Job? = null

    init {
        retry()
    }

    /**
     * Called each time the sheet opens. This ViewModel outlives the sheet, so later openings
     * reload: someone may have left or joined meanwhile. The first opening uses the initial load.
     */
    fun onSheetShown() {
        if (shownBefore) retry() else shownBefore = true
    }

    fun retry() {
        _load.value = MessagesLoad.Loading
        // A newer load supersedes one still running, so two never write the list at once.
        loadJob?.cancel()
        loadJob = viewModelScope.launch { _load.value = loadConversations() }
    }

    private suspend fun loadConversations(): MessagesLoad {
        // The server is authoritative; the list holds zero or one Family.
        val family = families.list().valueOr { return it.toLoadError() }.firstOrNull()
        if (family == null) {
            chats.value = emptyList()
            return MessagesLoad.NoFamily
        }
        // The group chat is listed at once. The member list is asked from the server, not the
        // offline cache, so nobody who has left the Family stays listed while it can be reached.
        val group = Conversation(familyId = family.id, name = family.name, detail = "")
        chats.value = listOf(group)
        val me = chat.myUserId().valueOr { return it.toLoadError() }
        val members = families.members(family.id, refresh = true).valueOr { return it.toLoadError() }
        // A Collator puts Vietnamese letters such as "Á" in alphabetical place, not after "Z".
        val byName = Collator.getInstance(Locale.ROOT)
        chats.value = listOf(group) + members
            .filter { it.userId != me }
            .sortedWith(compareBy(byName) { it.displayName })
            .map { Conversation(familyId = family.id, name = it.displayName, detail = "", peerUserId = it.userId) }
        return MessagesLoad.Loaded
    }

    fun updateQuery(value: String) { savedState["query"] = value }
}

private fun ApiError.toLoadError() = MessagesLoad.Error(chatErrorMessage(this))
