package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.chat.chatErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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
    data class Error(val message: String) : MessagesLoad
}

/**
 * A Profile has at most one active Family (ADR 0007), so the list starts with that Family's group
 * chat. Direct messages with each member are listed under it once F17 lands (#29).
 */
@HiltViewModel
internal class MessagesViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val families: FamilyRepository,
) : ViewModel() {
    val query = savedState.getStateFlow("query", "")
    private val familyChats = MutableStateFlow<List<Conversation>>(emptyList())

    val conversations: StateFlow<List<Conversation>> = combine(familyChats, query) { chats, text ->
        chats.filter { it.name.contains(text, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _load = MutableStateFlow<MessagesLoad>(MessagesLoad.Loading)
    /** The family request; the chats from the last success stay listed while it runs or fails. */
    val load: StateFlow<MessagesLoad> = _load

    init {
        retry()
    }

    fun retry() {
        _load.value = MessagesLoad.Loading
        viewModelScope.launch {
            when (val result = families.list()) {
                // A group chat is opened by its family id: Conversation.id holds the family id here.
                // The server is authoritative; the list holds zero or one Family.
                is ApiResult.Success -> {
                    val family = result.value.firstOrNull()
                    familyChats.value = listOfNotNull(
                        family?.let { Conversation(id = it.id, name = it.name, isGroup = true, detail = "Family group chat") },
                    )
                    _load.value = if (family == null) MessagesLoad.NoFamily else MessagesLoad.Loaded
                }
                is ApiResult.Failure -> _load.value = MessagesLoad.Error(chatErrorMessage(result.error))
            }
        }
    }

    fun updateQuery(value: String) { savedState["query"] = value }
}
