package com.familyconnect.app.repository.familyrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyMemberDto

internal interface FamilyRepository {
    /** The same [requestId] on a retry returns the family the first call created (F02). */
    suspend fun createFamily(name: String, requestId: String): ApiResult<FamilyDto>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>>
}
