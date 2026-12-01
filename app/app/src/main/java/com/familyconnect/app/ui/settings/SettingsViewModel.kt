package com.familyconnect.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.repository.authrepository.AuthRepository
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.privacyrepository.PrivacyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Settings and privacy (F22, W3-N2): edit my name, see who can see my location, stop all sharing,
 * open a family to leave it (the owner flow lives on the members screen), request data deletion, sign out.
 */
@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val repository: AuthRepository,
    private val shares: ShareSessionRepository,
    private val privacy: PrivacyRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<SettingsUiState>(SettingsUiState.Loading)
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _signingOut = MutableStateFlow(false)
    val signingOut = _signingOut.asStateFlow()

    init {
        load()
    }

    /** Loads again, keeping a deletion request this screen already made. Call on resume after leaving a family. */
    fun load() {
        val current = (_state.value as? SettingsUiState.Ready)?.content
        if (current == null) _state.value = SettingsUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = privacy.overview()) {
                is ApiResult.Failure -> current?.let { SettingsUiState.Ready(it) } ?: SettingsUiState.Failed(result.error.loadMessage())
                is ApiResult.Success -> SettingsUiState.Ready(
                    SettingsContent(
                        displayName = result.value.profile.displayName,
                        email = result.value.profile.email,
                        shares = result.value.shares,
                        families = result.value.families,
                        nameEdit = current?.nameEdit,
                        stopError = current?.stopError,
                        deletion = current?.deletion ?: DeletionState.NotRequested,
                    ),
                )
            }
        }
    }

    /** On return to the screen (for example after leaving a family): reload what is already shown. */
    fun refresh() {
        if (_state.value is SettingsUiState.Ready) load()
    }

    fun startEditingName() = edit { it.copy(nameEdit = NameEdit(it.displayName)) }

    fun updateNameDraft(value: String) = edit { content -> content.copy(nameEdit = content.nameEdit?.copy(draft = value, error = null)) }

    fun cancelEditingName() = edit { it.copy(nameEdit = null) }

    /** `PATCH /v1/me`. The server trims and accepts 1–60 characters; the same rule is checked here first. */
    fun saveName() {
        val content = ready() ?: return
        val editing = content.nameEdit ?: return
        if (editing.saving) return
        val name = editing.draft.trim()
        if (name.isEmpty() || name.length > MAX_NAME) {
            return edit { it.copy(nameEdit = editing.copy(error = "Use 1 to $MAX_NAME characters.")) }
        }
        edit { it.copy(nameEdit = editing.copy(saving = true, error = null)) }
        viewModelScope.launch {
            when (val result = privacy.rename(name)) {
                is ApiResult.Success -> edit { it.copy(displayName = result.value.displayName, nameEdit = null) }
                is ApiResult.Failure -> edit {
                    it.copy(nameEdit = it.nameEdit?.copy(saving = false, error = result.error.saveMessage("Name not saved")))
                }
            }
        }
    }

    /** Stops every share listed, then reloads so the list shows what the server still has. */
    fun stopAllSharing() {
        val content = ready() ?: return
        if (content.stopping || content.shares.isEmpty()) return
        edit { it.copy(stopping = true, stopError = null) }
        viewModelScope.launch {
            val result = privacy.stopAll(content.shares.map { it.shareId })
            edit {
                it.copy(
                    stopping = false,
                    shares = if (result is ApiResult.Success) emptyList() else it.shares,
                    stopError = (result as? ApiResult.Failure)?.error?.saveMessage("Sharing not stopped"),
                )
            }
            load()
        }
    }

    /** Only stores the request; the screen says it is processed by hand. A repeat returns the same request. */
    fun requestDeletion() {
        val content = ready() ?: return
        if (content.deletion == DeletionState.Requesting || content.deletion is DeletionState.Requested) return
        edit { it.copy(deletion = DeletionState.Requesting) }
        viewModelScope.launch {
            val deletion = when (val result = privacy.requestDeletion()) {
                is ApiResult.Success -> DeletionState.Requested(result.value.createdAt)
                is ApiResult.Failure -> DeletionState.Failed(result.error.saveMessage("Request not sent"))
            }
            edit { it.copy(deletion = deletion) }
        }
    }

    fun signOut() {
        if (_signingOut.value) return
        _signingOut.value = true
        viewModelScope.launch {
            // Stop the share while the token is still valid, so it never outlives the session (F06).
            shares.stopForSignOut()
            repository.signOut()
        }
    }

    private fun ready() = (_state.value as? SettingsUiState.Ready)?.content

    private fun edit(transform: (SettingsContent) -> SettingsContent) {
        val content = ready() ?: return
        _state.value = SettingsUiState.Ready(transform(content))
    }

    private companion object {
        const val MAX_NAME = 60
    }
}

private fun ApiError.loadMessage() =
    if (this == ApiError.Network) "No connection. Check your network and try again." else "Couldn't load your settings. Try again."

private fun ApiError.saveMessage(what: String) = when (this) {
    ApiError.Network -> "$what: no connection. Try again."
    is ApiError.Validation -> "$what: check what you typed."
    else -> "$what. Try again."
}
