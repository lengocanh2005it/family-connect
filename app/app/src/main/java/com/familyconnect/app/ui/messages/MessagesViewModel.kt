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

/** Each family has one group chat, so the Groups tab lists the caller's families. DMs come with F17 (#29). */
@HiltViewModel
internal class MessagesViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val families: FamilyRepository,
) : ViewModel() {
    val groups = savedState.getStateFlow("groups", true)
    val query = savedState.getStateFlow("query", "")
    private val familyChats = MutableStateFlow<List<Conversation>>(emptyList())

    val conversations: StateFlow<List<Conversation>> = combine(familyChats, groups, query) { chats, showGroups, text ->
        if (!showGroups) emptyList() else chats.filter { it.name.contains(text, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _loadError = MutableStateFlow<String?>(null)
    /** Set when the family list could not load; the screen offers Retry. */
    val loadError: StateFlow<String?> = _loadError

    init {
        retry()
    }

    fun retry() {
        _loadError.value = null
        viewModelScope.launch {
            when (val result = families.list()) {
                // A group chat is opened by its family id: Conversation.id holds the family id here.
                is ApiResult.Success -> familyChats.value = result.value.map { family ->
                    Conversation(id = family.id, name = family.name, isGroup = true, detail = "Family group chat")
                }
                is ApiResult.Failure -> _loadError.value = chatErrorMessage(result.error)
            }
        }
    }

    fun selectGroups(value: Boolean) { savedState["groups"] = value }
    fun updateQuery(value: String) { savedState["query"] = value }
}
