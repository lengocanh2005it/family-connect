package com.familyconnect.app.ui.family.invite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface JoinFamilyState {
    data object Editing : JoinFamilyState
    data object Joining : JoinFamilyState
    data class Error(val message: String, val returnToFamily: Boolean = false) : JoinFamilyState
    data class Joined(val familyId: String) : JoinFamilyState
}

@HiltViewModel
internal class JoinFamilyViewModel @Inject constructor(
    private val repository: FamilyInviteRepository,
) : ViewModel() {
    private val _token = MutableStateFlow("")
    val token = _token.asStateFlow()
    private val _state = MutableStateFlow<JoinFamilyState>(JoinFamilyState.Editing)
    val state = _state.asStateFlow()

    fun updateToken(value: String) {
        if (!canEdit()) return
        _token.value = value
        _state.value = JoinFamilyState.Editing
    }

    fun scanned(value: String?) {
        if (!canEdit()) return
        if (value != null && canonicalInviteToken.matches(value)) {
            updateToken(value)
        } else {
            _token.value = ""
            _state.value = JoinFamilyState.Error("This isn’t a Family invite QR code. You can enter the code instead.")
        }
    }

    fun scannerUnavailable() {
        if (canEdit()) _state.value = JoinFamilyState.Error("The scanner is unavailable. Enter the code instead.")
    }

    fun join() {
        if (!canEdit()) return
        val input = token.value.trim()
        val canonical = input.replace("-", "").uppercase()
            .replace('O', '0').replace('I', '1').replace('L', '1')
        if (!input.matches(Regex("[a-zA-Z0-9-]+")) || !canonicalInviteToken.matches(canonical)) {
            _state.value = JoinFamilyState.Error("Enter a valid 16-character code.")
            return
        }

        _state.value = JoinFamilyState.Joining
        viewModelScope.launch {
            _state.value = when (val result = repository.claim(canonical)) {
                is ApiResult.Success -> {
                    _token.value = ""
                    JoinFamilyState.Joined(result.value.id)
                }
                is ApiResult.Failure -> JoinFamilyState.Error(
                    result.error.joinMessage(),
                    returnToFamily = (result.error as? ApiError.Unexpected)?.code == "ALREADY_IN_FAMILY",
                )
            }
        }
    }

    private fun canEdit() = _state.value != JoinFamilyState.Joining && _state.value !is JoinFamilyState.Joined

    private fun ApiError.joinMessage(): String = when ((this as? ApiError.Unexpected)?.code) {
        "INVITE_ALREADY_USED" -> "This code was already used. Ask the Family Owner for a new one."
        "ALREADY_IN_FAMILY" -> "You already belong to a Family. Open it from your Family list."
        "ALREADY_FAMILY_MEMBER" -> "You already belong to this Family. Open it from your Family list."
        "INVITE_UNAVAILABLE" -> "This code is no longer available. Ask the Family Owner for a new one."
        "NOT_FOUND" -> "This code was not found. Check it and try again."
        else -> when (this) {
            is ApiError.Validation -> "Enter a valid 16-character code."
            else -> "Couldn’t confirm the join. Try the same code again or check your Families."
        }
    }
}
