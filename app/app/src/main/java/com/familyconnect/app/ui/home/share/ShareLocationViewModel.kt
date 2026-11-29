package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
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
) : ViewModel() {
    private val _state = MutableStateFlow<ShareLocationUiState>(ShareLocationUiState.Loading)
    val state: StateFlow<ShareLocationUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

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
                val members = repository.connectedMembers()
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
        save(transform(current))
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
        const val MIN_LEAD_MINUTES = 1L
    }
}
