package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.ApiResult

internal interface MomentUploadRepository {
    suspend fun uploadPhoto(familyId: String, jpeg: ByteArray, onProgress: (Float) -> Unit): ApiResult<UploadedMedia>

    suspend fun createMoment(familyId: String, request: CreateMomentRequest): ApiResult<CreatedMoment>
}
