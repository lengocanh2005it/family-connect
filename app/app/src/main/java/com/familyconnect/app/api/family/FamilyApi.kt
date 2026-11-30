package com.familyconnect.app.api.family

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MyFamilyDto

interface FamilyApi {
    suspend fun myFamilies(): ApiResult<List<MyFamilyDto>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>>
    suspend fun locations(familyId: String): ApiResult<FamilyLocationsResponse>
}
