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
    var currentUserResult: ApiResult<String> = ApiResult.Success("u1")

    val leaveCalls = mutableListOf<String>()
    var leaveResult: ApiResult<Unit> = ApiResult.Success(Unit)
    /** `(familyId, newOwnerId)` per call. */
    val transferCalls = mutableListOf<Pair<String, String>>()
    var transferResult: ApiResult<Unit> = ApiResult.Success(Unit)
    /** `(familyId, userId)` per call. */
    val removeCalls = mutableListOf<Pair<String, String>>()
    var removeResult: ApiResult<Unit> = ApiResult.Success(Unit)
    /** Families whose local data was dropped, including by a successful [leave]. */
    val forgotten = mutableListOf<String>()

    override suspend fun createFamily(name: String, requestId: String): ApiResult<FamilyDto> {
        createCalls += name to requestId
        return createResult(name, requestId)
    }

    override suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>> {
        memberCalls += familyId
        return membersResult
    }

    override suspend fun currentUserId() = currentUserResult

    override suspend fun leave(familyId: String): ApiResult<Unit> {
        leaveCalls += familyId
        return leaveResult.also { if (it is ApiResult.Success) forgotten += familyId }
    }

    override suspend fun transferOwnership(familyId: String, newOwnerId: String): ApiResult<Unit> {
        transferCalls += familyId to newOwnerId
        return transferResult
    }

    override suspend fun removeMember(familyId: String, userId: String): ApiResult<Unit> {
        removeCalls += familyId to userId
        return removeResult
    }

    override suspend fun forgetFamily(familyId: String) {
        forgotten += familyId
    }
}
