package com.familyconnect.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.repository.authrepository.AuthRepository
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val repository: AuthRepository,
    private val shares: ShareSessionRepository,
) : ViewModel() {
    val title = "Settings"
    val privacyTitle = "Privacy"
    val privacyDescription = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua."
    val sharingTitle = "Sharing controls"
    val sharingDescription = "Lorem ipsum dolor sit amet, consectetur adipiscing elit."

    private val _signingOut = MutableStateFlow(false)
    val signingOut = _signingOut.asStateFlow()

    fun signOut() {
        if (_signingOut.value) return
        _signingOut.value = true
        viewModelScope.launch {
            // Stop the share while the token is still valid, so it never outlives the session (F06).
            shares.stopForSignOut()
            repository.signOut()
        }
    }
}
