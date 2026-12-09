package com.familyconnect.app.core.location

import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
internal data class PendingStopAll(val commandId: String, val signOutAfter: Boolean)

internal interface ProfileSharingControls {
    val pendingStopAll: StateFlow<PendingStopAll?>
    suspend fun restorePrivacyControl()
    suspend fun stopAllSharing(signOutAfter: Boolean): ApiResult<Unit>
}
