package com.familyconnect.app.api.family

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.TransferOwnershipRequest

interface FamilyApi {
    suspend fun me(): ApiResult<OwnProfileDto>
    suspend fun createFamily(request: CreateFamilyRequest): ApiResult<FamilyDto>
    suspend fun myFamilies(): ApiResult<List<MyFamilyDto>>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>>
    suspend fun locations(familyId: String): ApiResult<FamilyLocationsResponse>

    /** `204`. An Owner with other active members gets `409 OWNER_TRANSFER_REQUIRED`. */
    suspend fun leave(familyId: String): ApiResult<Unit>

    /** `204`. Owner only (`403`); the target must be another active member (`404`). */
    suspend fun transferOwnership(familyId: String, request: TransferOwnershipRequest): ApiResult<Unit>

    /** `204`. Owner only (`403`); removing yourself is `400`. */
    suspend fun removeMember(familyId: String, userId: String): ApiResult<Unit>
}
