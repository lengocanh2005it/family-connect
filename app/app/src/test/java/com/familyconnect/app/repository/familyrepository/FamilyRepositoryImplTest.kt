package com.familyconnect.app.repository.familyrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.TransferOwnershipRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyRepositoryImplTest {
    private val api = LeaveApi()
    private val cleared = mutableListOf<String>()
    private val repository = FamilyRepositoryImpl(api, setOf(FamilyLocalData { cleared += "share:$it" }, FamilyLocalData { cleared += "chat:$it" }))

    @Test fun successfulLeaveClearsEveryLocalStoreForThatFamily() = runTest {
        assertEquals(ApiResult.Success(Unit), repository.leave("family-1"))
        assertEquals(listOf("share:family-1", "chat:family-1"), cleared)
    }

    @Test fun failedLeaveKeepsLocalData() = runTest {
        api.leaveResult = ApiResult.Failure(ApiError.Unexpected(409, "OWNER_TRANSFER_REQUIRED"))
        repository.leave("family-1")
        assertTrue(cleared.isEmpty())
    }

    @Test fun transferSendsTheNewOwnerInTheBody() = runTest {
        repository.transferOwnership("family-1", "u2")
        assertEquals("family-1" to TransferOwnershipRequest("u2"), api.transfer)
    }

    private class LeaveApi : FamilyApi {
        var leaveResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var transfer: Pair<String, TransferOwnershipRequest>? = null

        override suspend fun me(): ApiResult<OwnProfileDto> = error("Not used here")
        override suspend fun createFamily(request: CreateFamilyRequest): ApiResult<FamilyDto> = error("Not used here")
        override suspend fun myFamilies(): ApiResult<List<MyFamilyDto>> = error("Not used here")
        override suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>> = error("Not used here")
        override suspend fun locations(familyId: String): ApiResult<FamilyLocationsResponse> = error("Not used here")
        override suspend fun leave(familyId: String) = leaveResult
        override suspend fun transferOwnership(familyId: String, request: TransferOwnershipRequest): ApiResult<Unit> {
            transfer = familyId to request
            return ApiResult.Success(Unit)
        }
        override suspend fun removeMember(familyId: String, userId: String): ApiResult<Unit> = error("Not used here")
    }
}
