package com.familyconnect.app.repository.sharesessionrepository

import com.familyconnect.app.api.family.FamilyApiImpl
import com.familyconnect.app.core.network.ApiResult
import javax.inject.Inject

/** The signed-in profile, so a saved share is only shown to the profile that started it. */
internal interface CurrentProfileSource {
    /** The `/v1/me` id, or null when it cannot be checked right now (offline, signed out). */
    suspend fun currentProfileId(): String?
}

/** Uses [FamilyApiImpl] directly: the `FamilyApi` binding lives in the view-model component. */
internal class MeProfileSource @Inject constructor(
    private val api: FamilyApiImpl,
) : CurrentProfileSource {
    override suspend fun currentProfileId(): String? = (api.me() as? ApiResult.Success)?.value?.id
}
