package com.familyconnect.app.ui.family.invite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.repository.inviterepository.InviteRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface InviteUiState {
    data object Loading : InviteUiState
    /** The caller owns no Family, so the server would refuse to create an invite. */
    data object NotOwner : InviteUiState
    data class Ready(val familyName: String, val token: String, val qrPayload: String, val secondsLeft: Long) : InviteUiState {
        val displayCode: String get() = token.chunked(4).joinToString("-")
    }
    /** The last invite expired and automatic renewal stopped; the Owner taps to make a new one. */
    data object Expired : InviteUiState
    /** The invite was already expired by this phone's clock, so a countdown would be wrong. */
    data object ClockWrong : InviteUiState
    data class Failed(val error: ApiError) : InviteUiState
}

@HiltViewModel
internal class InviteViewModel @Inject constructor(
    private val repository: InviteRepository,
    private val clock: Clock,
    private val payload: InviteQrPayload,
) : ViewModel() {
    private val _state = MutableStateFlow<InviteUiState>(InviteUiState.Loading)
    val state = _state.asStateFlow()
    private var family: ClaimedFamily? = null
    private var job: Job? = null

    init { generate() }

    /** Creates a fresh invite, then renews it on expiry up to [MAX_AUTO_RENEWALS] times. */
    fun generate() {
        job?.cancel()
        _state.value = InviteUiState.Loading
        job = viewModelScope.launch {
            repeat(MAX_AUTO_RENEWALS + 1) {
                val next = when (val created = createInvite()) {
                    is Created.Invite -> created
                    is Created.Stop -> {
                        _state.value = created.state
                        return@launch
                    }
                }
                if (!countDown(next.family, next.token, next.expiresAt)) {
                    _state.value = InviteUiState.ClockWrong
                    return@launch
                }
                _state.value = InviteUiState.Loading
            }
            _state.value = InviteUiState.Expired
        }
    }

    private sealed interface Created {
        data class Invite(val family: ClaimedFamily, val token: String, val expiresAt: Instant) : Created
        data class Stop(val state: InviteUiState) : Created
    }

    private suspend fun createInvite(): Created {
        val owned = family ?: when (val result = repository.myFamilies()) {
            is ApiResult.Success -> result.value.firstOrNull { it.role == OWNER }
                ?: return Created.Stop(InviteUiState.NotOwner)
            is ApiResult.Failure -> return Created.Stop(InviteUiState.Failed(result.error))
        }
        family = owned
        return when (val result = repository.createInvite(owned.id)) {
            is ApiResult.Success -> try {
                Created.Invite(owned, result.value.token, Instant.parse(result.value.expiresAt))
            } catch (_: DateTimeParseException) {
                Created.Stop(InviteUiState.Failed(ApiError.Unexpected(null, null)))
            }
            // 403 or 404 here means the caller is no longer the active Owner.
            is ApiResult.Failure -> Created.Stop(InviteUiState.Failed(result.error))
        }
    }

    /** Ticks once per second until expiry. Returns false when the invite was expired on arrival. */
    private suspend fun countDown(owned: ClaimedFamily, token: String, expiresAt: Instant): Boolean {
        var ticked = false
        while (true) {
            val millisLeft = expiresAt.toEpochMilli() - clock.millis()
            if (millisLeft <= 0) return ticked
            ticked = true
            _state.value = InviteUiState.Ready(owned.name, token, payload.encode(token), (millisLeft + 999) / 1000)
            // Wake on the next whole second so the shown number changes exactly once per second.
            delay((millisLeft - 1) % 1000 + 1)
        }
    }

    private companion object {
        const val OWNER = "OWNER"
        // Four invites of the default 15 minutes: an hour on screen before the Owner must tap again.
        const val MAX_AUTO_RENEWALS = 3
    }
}
