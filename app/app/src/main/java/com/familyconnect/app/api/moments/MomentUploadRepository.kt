package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiResult

internal interface MomentUploadRepository {
    suspend fun uploadPhoto(
        familyId: String,
        jpeg: ByteArray,
        session: AccessToken? = null,
        onProgress: (Float) -> Unit,
    ): ApiResult<UploadedMedia>

    suspend fun createMoment(familyId: String, request: CreateMomentRequest, session: AccessToken? = null): ApiResult<CreatedMoment>
}
