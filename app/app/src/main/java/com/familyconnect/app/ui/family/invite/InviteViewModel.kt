package com.familyconnect.app.ui.family.invite

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyInvite
import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal val canonicalInviteToken = Regex("[0-9ABCDEFGHJKMNPQRSTVWXYZ]{16}")

internal sealed interface InviteState {
    data object Idle : InviteState
    data class Creating(val previous: Ready?) : InviteState
    class Ready(val invite: FamilyInvite, val expiresAt: Instant) : InviteState
    data class Error(val message: UiText, val previous: Ready?) : InviteState
    data object Unavailable : InviteState
}

internal val InviteState.ready: InviteState.Ready?
    get() = when (this) {
        is InviteState.Ready -> this
        is InviteState.Creating -> previous
        is InviteState.Error -> previous
        else -> null
    }

@HiltViewModel
internal class InviteViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: FamilyInviteRepository,
) : ViewModel() {
    private val familyId = checkNotNull(savedState.get<String>("familyId"))
    private val _state = MutableStateFlow<InviteState>(InviteState.Idle)
    val state = _state.asStateFlow()

    fun create() {
        val current = _state.value
        if (current is InviteState.Creating || current == InviteState.Unavailable) return
        val previous = current.ready
        _state.value = InviteState.Creating(previous)
        viewModelScope.launch {
            _state.value = when (val result = repository.createInvite(familyId)) {
                is ApiResult.Success -> validateInvite(result.value, previous)
                is ApiResult.Failure -> when ((result.error as? ApiError.Unexpected)?.status) {
                    403, 404 -> InviteState.Unavailable
                    else -> InviteState.Error(UiText(R.string.family_invite_create_failed), previous)
                }
            }
        }
    }

    private fun validateInvite(invite: FamilyInvite, previous: InviteState.Ready?): InviteState {
        val expiresAt = try {
            Instant.parse(invite.expiresAt)
        } catch (_: DateTimeParseException) {
            return InviteState.Error(UiText(R.string.family_invite_invalid_server), previous)
        }
        if (!canonicalInviteToken.matches(invite.token)) {
            return InviteState.Error(UiText(R.string.family_invite_invalid_server), previous)
        }
        return InviteState.Ready(invite, expiresAt)
    }
}
