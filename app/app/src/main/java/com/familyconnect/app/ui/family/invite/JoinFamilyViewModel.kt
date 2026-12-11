package com.familyconnect.app.ui.family.invite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface JoinFamilyState {
    data object Editing : JoinFamilyState
    data class Previewing(val previous: JoinFamilyState) : JoinFamilyState
    data class PreviewReady(
        val token: String,
        val familyName: String,
        val inviterName: String,
        val expiresAt: Instant,
    ) : JoinFamilyState
    data class Joining(val ready: PreviewReady) : JoinFamilyState
    data class Error(
        val message: String,
        val returnToFamily: Boolean = false,
        val previous: JoinFamilyState? = null,
    ) : JoinFamilyState
    data class Joined(val familyId: String) : JoinFamilyState
}

internal val JoinFamilyState.previewReady: JoinFamilyState.PreviewReady?
    get() = when (val current = this) {
        is JoinFamilyState.PreviewReady -> current
        is JoinFamilyState.Joining -> current.ready
        is JoinFamilyState.Previewing -> current.previous as? JoinFamilyState.PreviewReady
        is JoinFamilyState.Error -> current.previous as? JoinFamilyState.PreviewReady
        else -> null
    }

@HiltViewModel
internal class JoinFamilyViewModel @Inject constructor(
    private val repository: FamilyInviteRepository,
    private val pendingInvites: PendingInviteStore,
) : ViewModel() {
    private val _token = MutableStateFlow("")
    val token = _token.asStateFlow()
    private val _state = MutableStateFlow<JoinFamilyState>(JoinFamilyState.Editing)
    val state = _state.asStateFlow()

    init {
        // Consume a pending link token exactly once: take-and-clear, then preview (never auto-claim).
        viewModelScope.launch {
            pendingInvites.token.collect { raw ->
                if (raw == null) return@collect
                // A link opened mid-preview/claim waits for the current step to settle.
                while (_state.value is JoinFamilyState.Previewing || _state.value is JoinFamilyState.Joining) {
                    delay(PENDING_POLL_MS)
                }
                if (_state.value is JoinFamilyState.Joined) return@collect
                val taken = pendingInvites.take() ?: return@collect
                val canonical = parseInviteToken(taken)
                if (canonical == null) {
                    pendingInvites.clear()
                    return@collect
                }
                _token.value = canonical
                beginPreview(canonical)
            }
        }
    }

    fun updateToken(value: String) {
        if (!canEdit()) return
        _token.value = value
        _state.value = JoinFamilyState.Editing
    }

    fun scanned(value: String?) {
        if (!canEdit()) return
        val canonical = parseInviteToken(value)
        if (canonical != null) {
            _token.value = canonical
            beginPreview(canonical)
        } else {
            _token.value = ""
            _state.value = JoinFamilyState.Error(
                "This isn’t a Family invite QR code. You can enter the code instead.",
                previous = JoinFamilyState.Editing,
            )
        }
    }

    fun scannerUnavailable() {
        if (canEdit()) _state.value = JoinFamilyState.Error(
            "The scanner is unavailable. Enter the code instead.",
            previous = JoinFamilyState.Editing,
        )
    }

    fun preview() {
        if (!canEdit()) return
        val canonical = parseInviteToken(token.value)
        if (canonical == null) {
            _state.value = JoinFamilyState.Error(
                "Enter a valid 16-character code.",
                previous = JoinFamilyState.Editing,
            )
            return
        }
        beginPreview(canonical)
    }

    fun join() {
        val ready = _state.value.previewReady ?: return
        if (_state.value is JoinFamilyState.Joining) return
        _state.value = JoinFamilyState.Joining(ready)
        viewModelScope.launch {
            _state.value = when (val result = repository.claim(ready.token)) {
                is ApiResult.Success -> {
                    _token.value = ""
                    pendingInvites.clear()
                    JoinFamilyState.Joined(result.value.id)
                }
                is ApiResult.Failure -> {
                    if (result.error.isTerminalInviteError()) {
                        pendingInvites.clear()
                        _token.value = ""
                    }
                    JoinFamilyState.Error(
                        result.error.inviteMessage(),
                        returnToFamily = (result.error as? ApiError.Unexpected)?.code == "ALREADY_IN_FAMILY",
                        previous = ready,
                    )
                }
            }
        }
    }

    private fun beginPreview(canonical: String) {
        val previous = _state.value
        _state.value = JoinFamilyState.Previewing(previous)
        viewModelScope.launch {
            _state.value = when (val result = repository.preview(canonical)) {
                is ApiResult.Success -> {
                    val expiresAt = try {
                        Instant.parse(result.value.expiresAt)
                    } catch (_: DateTimeParseException) {
                        null
                    }
                    if (expiresAt == null) {
                        JoinFamilyState.Error("The server returned an invalid invite.", previous = previous)
                    } else {
                        JoinFamilyState.PreviewReady(
                            token = canonical,
                            familyName = result.value.familyName,
                            inviterName = result.value.inviterName,
                            expiresAt = expiresAt,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    if (result.error.isTerminalInviteError()) {
                        pendingInvites.clear()
                        _token.value = ""
                    }
                    JoinFamilyState.Error(
                        result.error.inviteMessage("Couldn’t check this code. Try again."),
                        previous = previous,
                    )
                }
            }
        }
    }

    private fun canEdit() = _state.value !is JoinFamilyState.Previewing &&
        _state.value !is JoinFamilyState.Joining &&
        _state.value !is JoinFamilyState.Joined

    private fun ApiError.isTerminalInviteError(): Boolean {
        val unexpected = this as? ApiError.Unexpected ?: return false
        return unexpected.status == 404 || unexpected.status == 410 || unexpected.code in TERMINAL_CODES
    }

    private fun ApiError.inviteMessage(
        fallback: String = "Couldn’t confirm the join. Try the same code again or check your Families.",
    ): String {
        val unexpected = this as? ApiError.Unexpected
        return when {
            unexpected?.code == "INVITE_ALREADY_USED" ->
                "This code was already used. Ask the Family Owner for a new one."
            unexpected?.code == "ALREADY_IN_FAMILY" ->
                "You already belong to a Family. Open it from your Family list."
            unexpected?.code == "ALREADY_FAMILY_MEMBER" ->
                "You already belong to this Family. Open it from your Family list."
            unexpected?.code == "INVITE_UNAVAILABLE" || unexpected?.status == 410 ->
                "This code is no longer available. Ask the Family Owner for a new one."
            unexpected?.code == "NOT_FOUND" || unexpected?.status == 404 ->
                "This code was not found. Check it and try again."
            this is ApiError.Validation -> "Enter a valid 16-character code."
            else -> fallback
        }
    }

    private companion object {
        const val PENDING_POLL_MS = 300L
        val TERMINAL_CODES = setOf("INVITE_UNAVAILABLE", "INVITE_ALREADY_USED", "NOT_FOUND", "ALREADY_IN_FAMILY")
    }
}
