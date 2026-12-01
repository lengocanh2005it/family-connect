package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import com.familyconnect.app.repository.sharesessionrepository.StartShareCommand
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
import kotlinx.coroutines.launch

@HiltViewModel
internal class ShareLocationViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: ConnectedMembersRepository,
    @DeviceZoneClock private val clock: Clock,
    private val sessions: ShareSessionRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<ShareLocationUiState>(ShareLocationUiState.Loading)
    val state: StateFlow<ShareLocationUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var familyId: String? = null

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

    fun confirm(): ShareRequest? {
        val current = _state.value as? ShareLocationUiState.Editing ?: return null
        val checked = validated(current)
        if (checked != current) save(checked)
        if (!checked.canStart) return null
        return ShareRequest(
            expiresAt = expiresAt(checked.expiry),
            recipientIds = if (checked.everyone) emptyList() else checked.members.map { it.id }.filter { it in checked.selectedIds },
            everyone = checked.everyone,
        )
    }

    /**
     * F06: take one fix, create the share, send the fix. A retry after a failure resends the saved
     * command (same `commandId`, expiry and recipients) so a lost response never creates a second share.
     * Any edit drops the saved command; the next tap is a new share.
     */
    fun start() {
        val current = _state.value as? ShareLocationUiState.Editing ?: return
        if (current.starting) return
        val command = pendingCommand() ?: newCommand() ?: return
        _state.value = current.copy(starting = true, startError = null)
        viewModelScope.launch {
            val fix = try {
                sessions.currentFix()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return@launch failStart("Couldn't get your location. Check that location is on and try again.")
            }
            when (val result = sessions.start(command)) {
                is ApiResult.Success -> {
                    clearPending()
                    sessions.publish(fix)
                    _state.value = ShareLocationUiState.Started
                }
                is ApiResult.Failure -> failStart(startFailure(result.error))
            }
        }
    }

    // TODO(#23): changing recipients of an active share needs PATCH /v1/shares/:id. On main it is still a stub
    // (the handler throws "Not implemented"), so recipients can only be chosen when the share is created.
    // Once W2-T1 lands, open this screen for the active share and send the new recipients with PATCH.
    private fun newCommand(): StartShareCommand? {
        val family = familyId ?: return null
        val request = confirm() ?: return null
        // Everyone → omit recipients (visibilityMode FAMILY), so members who join later also see the share.
        val recipients = request.recipientIds.takeUnless { request.everyone }
        val command = StartShareCommand(family, request.expiresAt, UUID.randomUUID().toString(), recipients)
        savedState[KEY_PENDING_COMMAND] = command.commandId
        savedState[KEY_PENDING_FAMILY] = command.familyId
        savedState[KEY_PENDING_EXPIRY] = command.expiresAt.toString()
        savedState[KEY_PENDING_RECIPIENTS] = recipients?.let(::ArrayList)
        return command
    }

    private fun pendingCommand(): StartShareCommand? {
        val commandId = savedState.get<String>(KEY_PENDING_COMMAND) ?: return null
        val family = savedState.get<String>(KEY_PENDING_FAMILY) ?: return null
        val expiry = savedState.get<String>(KEY_PENDING_EXPIRY)?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
        return StartShareCommand(family, expiry, commandId, savedState.get<ArrayList<String>>(KEY_PENDING_RECIPIENTS)?.toList())
    }

    private fun clearPending() {
        savedState.remove<String>(KEY_PENDING_COMMAND)
        savedState.remove<String>(KEY_PENDING_FAMILY)
        savedState.remove<String>(KEY_PENDING_EXPIRY)
        savedState.remove<ArrayList<String>>(KEY_PENDING_RECIPIENTS)
    }

    private fun startFailure(error: ApiError): String {
        val status = (error as? ApiError.Unexpected)?.status
        // Only a network error or a server error can succeed when retried with the same command.
        if (error !is ApiError.Network && (status == null || status < 500)) clearPending()
        return when {
            error is ApiError.Network -> "Couldn't reach the server. Tap Share again to retry."
            error is ApiError.Validation -> "That end time has passed. Pick a new one."
            status == 404 -> "You are no longer in this family."
            else -> "Couldn't start sharing. Please try again."
        }
    }

    private fun failStart(message: String) {
        val current = _state.value as? ShareLocationUiState.Editing ?: return
        _state.value = current.copy(starting = false, startError = message)
    }

    private fun expiresAt(expiry: ShareExpiry): Instant = when (expiry) {
        is ShareExpiry.After -> clock.instant().plus(expiry.duration.minutes, ChronoUnit.MINUTES)
        is ShareExpiry.At -> expiry.dateTime.atZone(clock.zone).toInstant()
    }

    private fun validated(state: ShareLocationUiState.Editing): ShareLocationUiState.Editing {
        val expiry = state.expiry as? ShareExpiry.At ?: return state.copy(expiryError = null)
        val tooSoon = expiresAt(expiry) < clock.instant().plus(MIN_LEAD_MINUTES, ChronoUnit.MINUTES)
        return state.copy(expiryError = if (tooSoon) "Pick a time at least 1 minute from now." else null)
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
                familyId = family.familyId
                val members = family.members
                val ids = members.map { it.id }.toSet()
                val restored = savedState.get<ArrayList<String>>(KEY_SELECTED)
                save(
                    validated(
                        ShareLocationUiState.Editing(
                            members = members,
                            selectedIds = restored?.filterTo(mutableSetOf()) { it in ids } ?: ids,
                            expiry = restoredExpiry(),
                        ),
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = ShareLocationUiState.Error("Couldn't load your family. Check your connection and try again.")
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
        if (current.starting) return
        clearPending()
        save(transform(current.copy(startError = null)))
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
        const val KEY_PENDING_COMMAND = "share_pending_command"
        const val KEY_PENDING_FAMILY = "share_pending_family"
        const val KEY_PENDING_EXPIRY = "share_pending_expiry"
        const val KEY_PENDING_RECIPIENTS = "share_pending_recipients"
        const val MIN_LEAD_MINUTES = 1L
    }
}
