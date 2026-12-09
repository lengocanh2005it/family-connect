package com.familyconnect.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.profile.DeletionReceiptDto
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.PrivacyOverviewDto
import com.familyconnect.app.api.profile.SettingsRepository
import com.familyconnect.app.core.location.ProfileSharingControls
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.authrepository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Content(
        val profile: OwnProfileDto? = null,
        val families: List<MyFamily> = emptyList(),
        val familiesVerified: Boolean = false,
        val privacy: PrivacyOverviewDto? = null,
        val verified: Boolean = false,
        val pendingRevoke: Boolean = false,
        val pendingDeletion: Boolean = false,
        val receipt: DeletionReceiptDto? = null,
        val busy: Boolean = false,
        val message: String? = null,
    ) : SettingsUiState
}

@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val repository: SettingsRepository,
    private val sharing: ProfileSharingControls,
    private val store: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow<SettingsUiState>(SettingsUiState.Loading)
    val state = _state.asStateFlow()
    private val _signingOut = MutableStateFlow(false)
    val signingOut = _signingOut.asStateFlow()
    private var networkConnected = true
    private var working = false
    private var saved = SavedSettings()
    private val profileId = store.currentProfileId()
    private val content get() = _state.value as? SettingsUiState.Content ?: SettingsUiState.Content()

    init { refresh() }

    fun refresh() {
        if (working) return
        working = true
        viewModelScope.launch {
            try {
                sharing.restorePrivacyControl()
                saved = if (profileId == null) SavedSettings() else store.read(profileId)
                _state.value = content.copy(
                    privacy = saved.privacy, verified = false, busy = true,
                    pendingRevoke = sharing.pendingStopAll.value != null,
                    pendingDeletion = saved.pendingDeletionId != null, receipt = saved.receipt,
                )
                val profile = repository.profile()
                val families = repository.families()
                val privacy = repository.privacy()
                if (privacy is ApiResult.Success) {
                    saved = saved.copy(privacy = privacy.value)
                    persist()
                }
                _state.value = content.copy(
                    profile = (profile as? ApiResult.Success)?.value ?: content.profile,
                    families = (families as? ApiResult.Success)?.value ?: content.families,
                    familiesVerified = families is ApiResult.Success && networkConnected,
                    privacy = saved.privacy,
                    verified = privacy is ApiResult.Success && networkConnected,
                    busy = false,
                    message = if (privacy is ApiResult.Failure) "Access is unverified. Connect and refresh to check current permissions." else null,
                )
            } catch (_: IOException) {
                _state.value = content.copy(verified = false, busy = false, message = "Settings storage is unavailable. Privacy actions are unconfirmed.")
            } finally {
                working = false
            }
        }
    }

    fun networkChanged(connected: Boolean) {
        networkConnected = connected
        if (!connected) _state.value = content.copy(verified = false, familiesVerified = false)
    }

    fun updateName(name: String) = action {
        when (val result = repository.updateName(name.trim())) {
            is ApiResult.Success -> _state.value = content.copy(profile = result.value, message = "Display name saved.")
            is ApiResult.Failure -> _state.value = content.copy(message = "Couldn't save display name. Try again.")
        }
    }

    fun stopAll(signOutAfter: Boolean) = action {
        val shouldSignOut = signOutAfter || sharing.pendingStopAll.value?.signOutAfter == true
        _state.value = content.copy(pendingRevoke = true, verified = false)
        when (sharing.stopAllSharing(signOutAfter)) {
            is ApiResult.Success -> {
                saved = saved.copy(privacy = null)
                persist()
                _state.value = content.copy(privacy = null, pendingRevoke = false, message = "All sharing stopped. Refresh to check current permissions.")
                if (shouldSignOut) signOut()
            }
            is ApiResult.Failure -> _state.value = content.copy(
                pendingRevoke = true,
                message = "Stopping is unconfirmed. Local capture and uploads have stopped; server-side shares may remain active. Retry or choose Sign Out Only.",
            )
        }
    }

    fun requestDeletion() = action {
        val requestId = saved.pendingDeletionId ?: UUID.randomUUID().toString()
        saved = saved.copy(pendingDeletionId = requestId)
        persist()
        _state.value = content.copy(pendingDeletion = true)
        when (val result = repository.requestDeletion(requestId)) {
            is ApiResult.Success -> {
                saved = saved.copy(pendingDeletionId = null, receipt = result.value)
                persist()
                _state.value = content.copy(pendingDeletion = false, receipt = result.value, message = "Request received for manual processing. You can continue using the app.")
            }
            is ApiResult.Failure -> _state.value = content.copy(message = "Deletion request is unconfirmed. Retry when connected.")
        }
    }

    fun signOut() {
        if (_signingOut.value) return
        _signingOut.value = true
        auth.signOut()
    }

    private suspend fun persist() {
        val profileId = profileId?.takeIf { it == store.currentProfileId() } ?: throw IOException("Auth Session unavailable")
        store.write(profileId, saved)
    }

    private fun action(block: suspend () -> Unit) {
        if (working || _signingOut.value) return
        working = true
        _state.value = content.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                block()
            } catch (_: IOException) {
                _state.value = content.copy(verified = false, message = "Settings storage is unavailable. The action is unconfirmed; retry before signing out.")
            } finally {
                working = false
                _state.value = content.copy(busy = false)
            }
        }
    }
}
