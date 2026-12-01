package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.repository.familyrepository.FamilyRepository

internal class FakeFamilyRepository : FamilyRepository {
    /** Every `(name, requestId)` the view model sent, in order. */
    val createCalls = mutableListOf<Pair<String, String>>()
    var createResult: suspend (name: String, requestId: String) -> ApiResult<FamilyDto> =
        { name, requestId -> ApiResult.Success(FamilyDto("family-$requestId", name)) }
    val memberCalls = mutableListOf<String>()
    var membersResult: ApiResult<List<FamilyMemberDto>> = ApiResult.Success(emptyList())

    override suspend fun createFamily(name: String, requestId: String): ApiResult<FamilyDto> {
        createCalls += name to requestId
        return createResult(name, requestId)
    }

    override suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>> {
        memberCalls += familyId
        return membersResult
    }
}
