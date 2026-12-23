package com.familyconnect.app.ui.moments.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.moments.capture.CAPTION_MAX_LENGTH
import com.familyconnect.app.ui.moments.isGone
import com.familyconnect.app.ui.moments.momentErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface EditMomentUiState {
    data object Loading : EditMomentUiState

    data class Failed(val message: com.familyconnect.app.ui.common.model.UiText) : EditMomentUiState

    data object Missing : EditMomentUiState

    data class Editing(
        val moment: Moment,
        val caption: String,
        val removePlace: Boolean,
        val saving: Boolean,
    ) : EditMomentUiState {
        val hasChanges: Boolean get() = caption.trim() != moment.caption.orEmpty().trim() || (removePlace && moment.place != null)
        val canSave: Boolean get() = hasChanges && !saving
    }
}

internal sealed interface EditMomentEvent {
    data class Show(val message: MomentMessage) : EditMomentEvent

    data class Close(val message: MomentMessage?) : EditMomentEvent
}

@HiltViewModel
internal class EditMomentViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MomentsRepository,
) : ViewModel() {
    private val momentId: String = checkNotNull(savedState[MOMENT_ID_ARG])
    private val saving = MutableStateFlow(false)
    private val load = MutableStateFlow<EditMomentUiState>(EditMomentUiState.Loading)
    private val events = Channel<EditMomentEvent>(Channel.BUFFERED)
    private var closing = false

    val eventFlow: Flow<EditMomentEvent> = events.receiveAsFlow()

    val state: StateFlow<EditMomentUiState> = combine(
        repository.moments,
        savedState.getStateFlow<String?>(CAPTION_KEY, null),
        savedState.getStateFlow(REMOVE_PLACE_KEY, false),
        saving,
        load,
    ) { moments, caption, removePlace, saving, load ->
        val moment = moments.firstOrNull { it.id == momentId }
        if (moment == null) {
            if (!saving && load == EditMomentUiState.Missing) close(MomentMessage(MOMENT_GONE_MESSAGE))
            load
        } else {
            EditMomentUiState.Editing(moment, caption ?: moment.caption.orEmpty(), removePlace, saving)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, EditMomentUiState.Loading)

    init {
        if (repository.moments.value.any { it.id == momentId }) load.value = EditMomentUiState.Missing
        else retry()
    }

    fun retry() {
        load.value = EditMomentUiState.Loading
        viewModelScope.launch {
            val familyId = savedState.get<String>("familyId")
            if (familyId == null) {
                load.value = EditMomentUiState.Missing
                return@launch
            }
            load.value = when (val result = repository.restoreMoment(momentId, familyId)) {
                is ApiResult.Success -> EditMomentUiState.Missing
                is ApiResult.Failure -> if (result.error.isGone) EditMomentUiState.Missing
                    else EditMomentUiState.Failed(momentErrorMessage(result.error))
            }
        }
    }

    fun updateCaption(value: String) {
        savedState[CAPTION_KEY] = value.take(CAPTION_MAX_LENGTH)
    }

    fun removePlace() {
        savedState[REMOVE_PLACE_KEY] = true
    }

    fun undoRemovePlace() {
        savedState[REMOVE_PLACE_KEY] = false
    }

    fun save() {
        val current = state.value as? EditMomentUiState.Editing ?: return
        if (!current.canSave) return
        saving.value = true
        val edit = MomentEdit(
            caption = current.caption.trim().ifEmpty { null },
            clearPlace = current.removePlace && current.moment.place != null,
        )
        viewModelScope.launch {
            when (val result = repository.updateMoment(momentId, edit)) {
                is ApiResult.Success -> close(MomentMessage(com.familyconnect.app.ui.common.model.UiText(com.familyconnect.app.R.string.moments_updated), isError = false))
                is ApiResult.Failure -> if (result.error.isGone) {
                    close(MomentMessage(MOMENT_GONE_MESSAGE))
                } else {
                    saving.update { false }
                    events.trySend(EditMomentEvent.Show(MomentMessage(momentErrorMessage(result.error))))
                }
            }
        }
    }

    private fun close(message: MomentMessage?) {
        if (closing) return
        closing = true
        events.trySend(EditMomentEvent.Close(message))
    }

    companion object {
        const val MOMENT_ID_ARG = "momentId"
        private const val CAPTION_KEY = "caption"
        private const val REMOVE_PLACE_KEY = "removePlace"
    }
}
