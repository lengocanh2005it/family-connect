package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.familyconnect.app.model.Conversation

@HiltViewModel
internal class MessagesViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
) : ViewModel() {
    val groups = savedState.getStateFlow("groups", true)
    val query = savedState.getStateFlow("query", "")
    private val mockConversations = listOf("friends", "project", "contact-1", "contact-2", "contact-3", "contact-4")
        .mapIndexed { index, id ->
            Conversation(
                id = id,
                name = "Lorem ipsum %02d".format(index + 1),
                isGroup = index < 2,
                detail = "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
            )
        }
    val conversations get() = mockConversations.filter {
        it.isGroup == groups.value && it.name.contains(query.value, ignoreCase = true)
    }

    fun selectGroups(value: Boolean) { savedState["groups"] = value }
    fun updateQuery(value: String) { savedState["query"] = value }
}
