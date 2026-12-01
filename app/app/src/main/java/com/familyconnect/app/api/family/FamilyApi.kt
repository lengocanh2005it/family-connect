package com.familyconnect.app.api.family

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto

interface FamilyApi {
    suspend fun me(): ApiResult<OwnProfileDto>
    suspend fun createFamily(request: CreateFamilyRequest): ApiResult<FamilyDto>
    suspend fun myFamilies(): ApiResult<List<MyFamilyDto>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>>
    suspend fun locations(familyId: String): ApiResult<FamilyLocationsResponse>
}
