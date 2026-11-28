package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.familyconnect.app.model.Conversation

@HiltViewModel
internal class CreateGroupViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
) : ViewModel() {
    val name = savedState.getStateFlow("name", "")
    val description = savedState.getStateFlow("description", "")
    val selected = savedState.getStateFlow("selected", listOf<String>())
    val contacts = (3..6).map { index ->
        Conversation(
            id = "contact-${index - 2}",
            name = "Lorem ipsum %02d".format(index),
            isGroup = false,
            detail = "Lorem ipsum dolor sit amet.",
        )
    }

    fun updateName(value: String) { savedState["name"] = value.take(60) }
    fun updateDescription(value: String) { savedState["description"] = value.take(200) }

    fun toggleMember(id: String) {
        val members = selected.value
        savedState["selected"] = if (id in members) members - id else members + id
    }

}
