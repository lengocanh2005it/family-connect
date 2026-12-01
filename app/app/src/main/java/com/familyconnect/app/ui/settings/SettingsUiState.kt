package com.familyconnect.app.ui.settings

import com.familyconnect.app.dto.MyActiveShareDto
import com.familyconnect.app.dto.MyFamilyDto

/** Editing the display name. [error] is shown under the field. */
internal data class NameEdit(val draft: String, val saving: Boolean = false, val error: String? = null)

internal sealed interface DeletionState {
    data object NotRequested : DeletionState
    data object Requesting : DeletionState

    /** Stored on the server; processed by hand. [requestedAt] is the server's ISO time. */
    data class Requested(val requestedAt: String) : DeletionState
    data class Failed(val message: String) : DeletionState
}

internal data class SettingsContent(
    val displayName: String,
    val email: String,
    /** My active shares and who can see each one, from `GET /v1/me/privacy`. */
    val shares: List<MyActiveShareDto>,
    val families: List<MyFamilyDto>,
    val nameEdit: NameEdit? = null,
    val stopping: Boolean = false,
    val stopError: String? = null,
    val deletion: DeletionState = DeletionState.NotRequested,
)

internal sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Failed(val message: String) : SettingsUiState
    data class Ready(val content: SettingsContent) : SettingsUiState
}
