package com.familyconnect.app.ui.family.join

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.repository.inviterepository.InviteRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface JoinFamilyUiState {
    data object Idle : JoinFamilyUiState
    data object Submitting : JoinFamilyUiState
    data class Joined(val family: ClaimedFamily) : JoinFamilyUiState
    data class Failed(val error: ApiError) : JoinFamilyUiState
    /** A scanned QR code that is not a FamilyConnect invite. Nothing is sent to the server. */
    data object NotAnInviteQr : JoinFamilyUiState
}

private val canonicalCode = Regex("^[0-9A-HJKMNP-TV-Z]{16}$")

/** Same rule as the API: ignore case, spaces and hyphens; read O as 0 and I or L as 1. */
internal fun canonicalInviteCode(typed: String): String? = typed.uppercase()
    .filterNot { it.isWhitespace() || it == '-' }
    .replace('O', '0')
    .replace('I', '1')
    .replace('L', '1')
    .takeIf(canonicalCode::matches)

@HiltViewModel
internal class JoinFamilyViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: InviteRepository,
    private val qrPayload: InviteQrPayload,
) : ViewModel() {
    val code = savedState.getStateFlow("code", "")
    private val _state = MutableStateFlow<JoinFamilyUiState>(JoinFamilyUiState.Idle)
    val state = _state.asStateFlow()

    fun updateCode(value: String) { savedState["code"] = value.take(MAX_TYPED_LENGTH) }

    fun join() {
        if (isBusy()) return
        val token = canonicalInviteCode(code.value)
        if (token == null) {
            _state.value = JoinFamilyUiState.Failed(ApiError.Validation(null))
            return
        }
        claim(token)
    }

    /** A QR scan result takes the same claim path as a typed code, but only for FamilyConnect invites. */
    fun onScanned(rawValue: String?) {
        if (isBusy()) return
        val token = qrPayload.decode(rawValue)
        if (token == null) {
            _state.value = JoinFamilyUiState.NotAnInviteQr
            return
        }
        claim(token)
    }

    private fun isBusy() = _state.value == JoinFamilyUiState.Submitting || _state.value is JoinFamilyUiState.Joined

    private fun claim(token: String) {
        _state.value = JoinFamilyUiState.Submitting
        viewModelScope.launch {
            _state.value = when (val result = repository.claim(token)) {
                is ApiResult.Success -> JoinFamilyUiState.Joined(result.value)
                is ApiResult.Failure -> JoinFamilyUiState.Failed(result.error)
            }
        }
    }

    fun errorShown() {
        val current = _state.value
        if (current is JoinFamilyUiState.Failed || current == JoinFamilyUiState.NotAnInviteQr) {
            _state.value = JoinFamilyUiState.Idle
        }
    }

    private companion object {
        // 16 characters plus room for group separators and stray spaces.
        const val MAX_TYPED_LENGTH = 24
    }
}
