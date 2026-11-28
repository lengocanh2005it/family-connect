package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.model.ChatMessage

@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
) : ViewModel() {
    val conversation = listOf("friends", "project", "contact-1", "contact-2", "contact-3", "contact-4")
        .mapIndexed { index, id ->
            Conversation(
                id = id,
                name = "Lorem ipsum %02d".format(index + 1),
                isGroup = index < 2,
                detail = "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
            )
        }.firstOrNull { it.id == savedState.get<String>("conversationId") }
    val messages = conversation?.let { chat ->
        listOf(
            ChatMessage(chat.id, "Lorem ipsum dolor sit amet, consectetur adipiscing elit.", false),
            ChatMessage(chat.id, "Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua.", true),
            ChatMessage(chat.id, "Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat.", false),
        )
    }.orEmpty()
    val draft = savedState.getStateFlow("draft", "")

    fun updateDraft(value: String) { savedState["draft"] = value }

}
