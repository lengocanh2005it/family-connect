package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.StartShareResult
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
internal class ShareLocationViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ConnectedMembersRepository,
    @DeviceZoneClock private val clock: Clock,
    private val sharing: LocationSharingController,
    private val background: BackgroundSharing,
) : ViewModel() {
    private val _state = MutableStateFlow<ShareLocationUiState>(ShareLocationUiState.Loading)
    val state: StateFlow<ShareLocationUiState> = _state.asStateFlow()
    private val _started = MutableStateFlow<ShareStarted?>(null)
    val started: StateFlow<ShareStarted?> = _started.asStateFlow()
    private var loadJob: Job? = null
    private var pendingCommandId: String? = null

    init {
        load()
    }

    fun retry() {
        if (_state.value is ShareLocationUiState.Error) load()
    }

    fun selectDuration(duration: ShareDuration) = edit { it.copy(expiry = ShareExpiry.After(duration), expiryError = null) }

    fun selectExactTime() = edit { current ->
        if (current.expiry is ShareExpiry.At) return@edit current
        val minutes = (current.expiry as ShareExpiry.After).duration.minutes
        val start = LocalDateTime.now(clock).plusMinutes(minutes).truncatedTo(ChronoUnit.MINUTES)
        validated(current.copy(expiry = ShareExpiry.At(start)))
    }

    fun setExactDate(date: LocalDate) = editExact { it.with(date) }

    fun setExactTime(time: LocalTime) = editExact { it.with(time.truncatedTo(ChronoUnit.SECONDS)) }

    fun toggleMember(id: String) = edit { current ->
        if (current.members.none { it.id == id }) return@edit current
        val selected = if (id in current.selectedIds) current.selectedIds - id else current.selectedIds + id
        current.copy(selectedIds = selected)
    }

    fun toggleEveryone() = edit { current ->
        current.copy(selectedIds = if (current.everyone) emptySet() else current.members.mapTo(mutableSetOf()) { it.id })
    }

    fun setKeepInBackground(keep: Boolean) = updateBackground(keep, error = null)

    fun notificationsUnavailable() = updateBackground(keep = false, error = UiText(R.string.share_notifications_needed))

    private fun updateBackground(keep: Boolean, error: UiText?) {
        val current = _state.value as? ShareLocationUiState.Editing ?: return
        if (current.isStarting) return
        savedState[KEY_BACKGROUND] = keep
        _state.value = current.copy(keepInBackground = keep, startError = error)
    }

    fun confirm(): ShareRequest? {
        val current = _state.value as? ShareLocationUiState.Editing ?: return null
        val checked = validated(current)
        if (checked != current) save(checked)
        if (!checked.canStart) return null
        return ShareRequest(
            familyId = checked.familyId ?: return null,
            expiresAt = expiresAt(checked.expiry),
            recipientIds = if (checked.everyone) emptyList() else checked.members.map { it.id }.filter { it in checked.selectedIds },
            everyone = checked.everyone,
        )
    }

    fun start(hasPermission: Boolean, precise: Boolean) {
        val request = confirm() ?: return
        val keepInBackground = (_state.value as? ShareLocationUiState.Editing)?.keepInBackground == true
        val commandId = pendingCommandId ?: UUID.randomUUID().toString().also { pendingCommandId = it }
        _state.update { (it as? ShareLocationUiState.Editing)?.copy(isStarting = true, startError = null) ?: it }
        viewModelScope.launch {
            val result = sharing.startSharing(request, commandId, hasPermission, precise)
            if (result == StartShareResult.Started || result == StartShareResult.StartedWithPublishError || result == StartShareResult.ShareEnded) {
                pendingCommandId = null
            }
            if (keepInBackground && (result == StartShareResult.Started || result == StartShareResult.StartedWithPublishError)) {
                background.requestForActiveShare()
            }
            val error = when (result) {
                StartShareResult.Started -> null.also { _started.value = ShareStarted(UiText(R.string.share_started_toast)) }
                StartShareResult.StartedWithPublishError -> null.also { _started.value = ShareStarted(toast = null) }
                StartShareResult.PermissionDenied -> UiText(R.string.share_error_location_permission)
                StartShareResult.Timeout -> UiText(R.string.share_error_location_timeout)
                is StartShareResult.LocationUnavailable -> UiText(R.string.share_error_location_unavailable)
                StartShareResult.ShareEnded -> UiText(R.string.share_error_ended)
                StartShareResult.AlreadyInProgress -> UiText(R.string.share_error_already_active)
                is StartShareResult.Failed -> startErrorMessage(result.error)
            }
            _state.update { (it as? ShareLocationUiState.Editing)?.copy(isStarting = false, startError = error) ?: it }
        }
    }

    private fun startErrorMessage(error: ApiError): UiText = when (error) {
        ApiError.Network -> UiText(R.string.share_error_network)
        is ApiError.Validation -> UiText(R.string.share_error_validation)
        ApiError.Unauthorized -> UiText(R.string.share_error_unauthorized)
        ApiError.AppUpdateRequired -> UiText(R.string.share_error_update)
        is ApiError.Unexpected -> if (error.status == 404) {
            UiText(R.string.share_error_family_or_member_gone)
        } else {
            UiText(R.string.share_error_start)
        }
        else -> UiText(R.string.share_error_start)
    }

    private fun expiresAt(expiry: ShareExpiry): Instant = when (expiry) {
        is ShareExpiry.After -> clock.instant().plus(expiry.duration.minutes, ChronoUnit.MINUTES)
        is ShareExpiry.At -> expiry.dateTime.atZone(clock.zone).toInstant()
    }

    private fun validated(state: ShareLocationUiState.Editing): ShareLocationUiState.Editing {
        val expiry = state.expiry as? ShareExpiry.At ?: return state.copy(expiryError = null)
        val tooSoon = expiresAt(expiry) < clock.instant().plus(MIN_LEAD_MINUTES, ChronoUnit.MINUTES)
        return state.copy(expiryError = if (tooSoon) UiText(R.string.share_error_pick_time) else null)
    }

    private fun editExact(transform: (LocalDateTime) -> LocalDateTime) = edit { current ->
        val at = current.expiry as? ShareExpiry.At ?: return@edit current
        validated(current.copy(expiry = ShareExpiry.At(transform(at.dateTime))))
    }

    private fun load() {
        loadJob?.cancel()
        _state.value = ShareLocationUiState.Loading
        loadJob = viewModelScope.launch {
            try {
                val family = repository.connectedFamily()
                if (family.familyId == null) {
                    _state.value = ShareLocationUiState.Error(UiText(R.string.share_no_family))
                    return@launch
                }
                val members = family.members
                val ids = members.map { it.id }.toSet()
                val restored = savedState.get<ArrayList<String>>(KEY_SELECTED)
                save(
                    validated(
                        ShareLocationUiState.Editing(
                            members = members,
                            selectedIds = restored?.filterTo(mutableSetOf()) { it in ids } ?: ids,
                            expiry = restoredExpiry(),
                            familyId = family.familyId,
                            keepInBackground = savedState.get<Boolean>(KEY_BACKGROUND) == true,
                        ),
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = ShareLocationUiState.Error(UiText(R.string.share_error_load_family))
            }
        }
    }

    private fun restoredExpiry(): ShareExpiry {
        savedState.get<String>(KEY_EXACT)?.let { text ->
            runCatching { LocalDateTime.parse(text) }.getOrNull()?.let { return ShareExpiry.At(it) }
        }
        val duration = savedState.get<String>(KEY_DURATION)
            ?.let { name -> ShareDuration.entries.firstOrNull { it.name == name } }
            ?: ShareDuration.Default
        return ShareExpiry.After(duration)
    }

    private fun edit(transform: (ShareLocationUiState.Editing) -> ShareLocationUiState.Editing) {
        val current = _state.value as? ShareLocationUiState.Editing ?: return
        if (current.isStarting) return
        val next = transform(current)
        if (next == current) return
        pendingCommandId = null
        save(next.copy(startError = null))
    }

    private fun save(state: ShareLocationUiState.Editing) {
        _state.value = state
        savedState[KEY_SELECTED] = ArrayList(state.selectedIds)
        when (val expiry = state.expiry) {
            is ShareExpiry.After -> {
                savedState[KEY_DURATION] = expiry.duration.name
                savedState.remove<String>(KEY_EXACT)
            }
            is ShareExpiry.At -> savedState[KEY_EXACT] = expiry.dateTime.toString()
        }
    }

    private companion object {
        const val KEY_SELECTED = "share_selected"
        const val KEY_DURATION = "share_duration"
        const val KEY_EXACT = "share_exact"
        const val KEY_BACKGROUND = "share_background"
        const val MIN_LEAD_MINUTES = 1L
    }
}
