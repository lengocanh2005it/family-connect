package com.familyconnect.app.ui.moments.capture

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.familyconnect.app.model.Conversation

@HiltViewModel
internal class CaptureViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
) : ViewModel() {
    val caption = savedState.getStateFlow("caption", "")
    val attachPlace = savedState.getStateFlow("attachPlace", false)
    val audienceId = savedState.getStateFlow("audienceId", "")
    val cameraError = savedState.getStateFlow<String?>("cameraError", null)
    val conversations = listOf("friends", "project", "contact-1", "contact-2", "contact-3", "contact-4")
        .mapIndexed { index, id ->
            Conversation(
                id = id,
                name = "Lorem ipsum %02d".format(index + 1),
                isGroup = index < 2,
                detail = "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
            )
        }
    var capturedPhoto by mutableStateOf<Bitmap?>(null)
        private set

    fun updateCaption(value: String) { savedState["caption"] = value.take(1000) }
    fun setAttachPlace(value: Boolean) { savedState["attachPlace"] = value }
    fun selectAudience(id: String) { savedState["audienceId"] = id }
    fun setCameraError(message: String?) { savedState["cameraError"] = message }

    fun capture(photo: Bitmap?) {
        if (photo != null) capturedPhoto = photo
        if (photo == null && capturedPhoto == null) {
            setCameraError("No photo was captured. Try again when you are ready.")
        }
    }

    fun discardPhoto() { capturedPhoto = null }

}
