package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.StopShareResult
import com.familyconnect.app.core.location.UpdateRecipientsResult
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface ShareRecipientsUiState {
    data object Loading : ShareRecipientsUiState
    data class Error(val message: UiText) : ShareRecipientsUiState

    data class Editing(
        val members: List<ShareMember>,
        val initialIds: Set<String>,
        val selectedIds: Set<String>,
        val expiresAt: Instant,
        val isSaving: Boolean = false,
        val isStopping: Boolean = false,
        val error: UiText? = null,
        val audienceUncertain: Boolean = false,
        val stopPending: Boolean = false,
        val shareId: String = "",
        val everyone: Boolean = members.isNotEmpty() && members.all { it.id in selectedIds },
        val initialEveryone: Boolean = everyone,
    ) : ShareRecipientsUiState {
        val losingAccess: Set<String> get() = initialIds - selectedIds
        val hasChanges: Boolean get() = selectedIds != initialIds || everyone != initialEveryone
        val isBusy: Boolean get() = isSaving || isStopping
        val canSave: Boolean get() = !stopPending && (hasChanges || audienceUncertain) && selectedIds.isNotEmpty() && !isBusy
    }
}

internal data class ShareRecipientsClosed(val toast: UiText)

private val SAVED_MESSAGE = UiText(R.string.recipients_updated)
private val ENDED_MESSAGE = UiText(R.string.recipients_share_ended)
private val STOPPED_MESSAGE = UiText(R.string.recipients_share_stopped)
private val STOP_ERROR_MESSAGE = UiText(R.string.recipients_stop_error)
private val DEFAULT_SAVE_ERROR = UiText(R.string.recipients_save_error)

@HiltViewModel
internal class ShareRecipientsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ConnectedMembersRepository,
    private val sharing: LocationSharingController,
) : ViewModel() {
    private val _state = MutableStateFlow<ShareRecipientsUiState>(ShareRecipientsUiState.Loading)
    val state: StateFlow<ShareRecipientsUiState> = _state.asStateFlow()
    private val _closed = MutableStateFlow<ShareRecipientsClosed?>(null)
    val closed: StateFlow<ShareRecipientsClosed?> = _closed.asStateFlow()
    private var loadJob: Job? = null
    private var observeJob: Job? = null

    init {
        load()
    }

    fun retry() {
        if (_state.value is ShareRecipientsUiState.Error) load()
    }

    fun toggleMember(id: String) = edit { current ->
        if (current.members.none { it.id == id }) return@edit current
        current.copy(
            selectedIds = if (id in current.selectedIds) current.selectedIds - id else current.selectedIds + id,
            everyone = false,
        )
    }

    fun toggleEveryone() = edit { current ->
        current.copy(
            selectedIds = if (current.everyone) emptySet() else current.members.mapTo(mutableSetOf()) { it.id },
            everyone = !current.everyone,
        )
    }

    fun save() {
        val current = _state.value as? ShareRecipientsUiState.Editing ?: return
        if (!current.canSave) return
        _state.value = current.copy(isSaving = true, error = null)
        val recipients = current.members.map { it.id }.filter { it in current.selectedIds }
        viewModelScope.launch {
            when (val result = sharing.updateRecipients(everyone = current.everyone, recipientIds = recipients, expectedShareId = current.shareId)) {
                UpdateRecipientsResult.Updated -> close(SAVED_MESSAGE)
                UpdateRecipientsResult.ShareEnded -> {
                    val stopPending = (sharing.state.value as? LocationSharingState.Active)?.stopPending == true
                    if (stopPending) {
                        _state.update {
                            (it as? ShareRecipientsUiState.Editing)?.copy(
                                isSaving = false,
                                stopPending = true,
                                error = STOP_ERROR_MESSAGE,
                            ) ?: it
                        }
                    } else {
                        close(ENDED_MESSAGE)
                    }
                }
                is UpdateRecipientsResult.Failed -> {
                    val uncertain = (sharing.state.value as? LocationSharingState.Active)?.recipientsUncertain == true
                    _state.update {
                        (it as? ShareRecipientsUiState.Editing)?.copy(
                            isSaving = false,
                            audienceUncertain = uncertain,
                            error = saveErrorMessage(result.error),
                        ) ?: it
                    }
                }
            }
        }
    }

    fun stopSharing() {
        val current = _state.value as? ShareRecipientsUiState.Editing ?: return
        if (current.isBusy) return
        _state.value = current.copy(isStopping = true, error = null)
        viewModelScope.launch {
            when (sharing.stopSharing()) {
                StopShareResult.Stopped -> close(STOPPED_MESSAGE)
                StopShareResult.Busy, is StopShareResult.Failed -> _state.update {
                    (it as? ShareRecipientsUiState.Editing)?.copy(isStopping = false, error = STOP_ERROR_MESSAGE) ?: it
                }
            }
        }
    }

    private fun close(toast: UiText) {
        if (_closed.value == null) _closed.value = ShareRecipientsClosed(toast)
    }

    private fun observeSharing() {
        if (observeJob != null) return
        observeJob = viewModelScope.launch {
            sharing.state.collect { current ->
                when (current) {
                    is LocationSharingState.Active -> {
                        val editing = _state.value as? ShareRecipientsUiState.Editing
                        if (editing != null && editing.shareId != current.shareId) {
                            close(ENDED_MESSAGE)
                        } else if (current.stopPending) {
                            _state.update { state ->
                                val currentEditing = state as? ShareRecipientsUiState.Editing ?: return@update state
                                currentEditing.copy(
                                    stopPending = true,
                                    error = if (currentEditing.isStopping) currentEditing.error else (currentEditing.error ?: STOP_ERROR_MESSAGE),
                                )
                            }
                        } else {
                            _state.update { state ->
                                val currentEditing = state as? ShareRecipientsUiState.Editing ?: return@update state
                                val ids = currentEditing.members.mapTo(linkedSetOf()) { it.id }
                                val newInitial = initialRecipients(current, ids)
                                val nextSelected = if (!savedState.contains(KEY_SELECTED)) {
                                    newInitial
                                } else {
                                    currentEditing.selectedIds
                                }
                                currentEditing.copy(
                                    initialIds = newInitial,
                                    initialEveryone = current.visibleToEveryone,
                                    everyone = if (savedState.contains(KEY_SELECTED)) currentEditing.everyone else current.visibleToEveryone,
                                    selectedIds = nextSelected,
                                    expiresAt = current.expiresAt,
                                    audienceUncertain = current.recipientsUncertain,
                                )
                            }
                        }
                    }
                    LocationSharingState.Inactive -> {
                        val stopping = (_state.value as? ShareRecipientsUiState.Editing)?.isStopping == true
                        close(if (stopping) STOPPED_MESSAGE else ENDED_MESSAGE)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun load() {
        loadJob?.cancel()
        _state.value = ShareRecipientsUiState.Loading
        loadJob = viewModelScope.launch {
            try {
                when (val current = sharing.restoredState()) {
                    LocationSharingState.RestoreFailed -> {
                        _state.value = ShareRecipientsUiState.Error(UiText(R.string.recipients_check_status_error))
                        return@launch
                    }
                    is LocationSharingState.Active -> {
                        if (sharing.hasExpired(current)) {
                            close(ENDED_MESSAGE)
                            return@launch
                        }
                        if (current.stopPending) {
                            close(STOP_ERROR_MESSAGE)
                            return@launch
                        }
                        observeSharing()
                        val members = repository.membersOf(current.familyId)
                        val latest = sharing.state.value as? LocationSharingState.Active
                        if (latest == null || latest.shareId != current.shareId || sharing.hasExpired(latest)) {
                            close(ENDED_MESSAGE)
                            return@launch
                        }
                        if (latest.stopPending) {
                            close(STOP_ERROR_MESSAGE)
                            return@launch
                        }
                        val ids = members.mapTo(linkedSetOf()) { it.id }
                        val initial = initialRecipients(latest, ids)
                        val restored = savedState.get<ArrayList<String>>(KEY_SELECTED)?.filterTo(mutableSetOf()) { it in ids }
                        _state.value = ShareRecipientsUiState.Editing(
                            shareId = latest.shareId,
                            members = members,
                            initialIds = initial,
                            selectedIds = restored ?: initial,
                            initialEveryone = latest.visibleToEveryone,
                            everyone = if (restored != null) savedState[KEY_EVERYONE] ?: false else latest.visibleToEveryone,
                            expiresAt = latest.expiresAt,
                            audienceUncertain = latest.recipientsUncertain,
                        )
                    }
                    else -> {
                        close(ENDED_MESSAGE)
                        return@launch
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = ShareRecipientsUiState.Error(UiText(R.string.share_error_load_family))
            }
        }
    }

    private fun initialRecipients(active: LocationSharingState.Active, memberIds: Set<String>): Set<String> =
        if (active.visibleToEveryone) memberIds else active.recipientIds.filterTo(mutableSetOf()) { it in memberIds }

    private fun edit(transform: (ShareRecipientsUiState.Editing) -> ShareRecipientsUiState.Editing) {
        val current = _state.value as? ShareRecipientsUiState.Editing ?: return
        if (current.isBusy || current.stopPending) return
        val next = transform(current)
        if (next == current) return
        _state.value = next.copy(error = null)
        savedState[KEY_SELECTED] = ArrayList(next.selectedIds)
        savedState[KEY_EVERYONE] = next.everyone
    }

    private fun saveErrorMessage(error: ApiError): UiText = when (error) {
        ApiError.Network -> UiText(R.string.share_error_network)
        ApiError.Unauthorized -> UiText(R.string.share_error_unauthorized)
        ApiError.AppUpdateRequired -> UiText(R.string.recipients_error_update)
        is ApiError.Validation -> UiText(R.string.recipients_error_validation)
        is ApiError.Unexpected -> if (error.status == 404) {
            UiText(R.string.recipients_error_member_gone)
        } else {
            DEFAULT_SAVE_ERROR
        }
        else -> DEFAULT_SAVE_ERROR
    }

    private companion object {
        const val KEY_SELECTED = "recipients_selected"
        const val KEY_EVERYONE = "recipients_everyone"
    }
}
