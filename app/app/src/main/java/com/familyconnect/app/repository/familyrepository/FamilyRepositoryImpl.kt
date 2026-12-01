package com.familyconnect.app.repository.familyrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.TransferOwnershipRequest
import javax.inject.Inject

internal class FamilyRepositoryImpl @Inject constructor(
    private val api: FamilyApi,
    private val localData: Set<@JvmSuppressWildcards FamilyLocalData>,
) : FamilyRepository {
    override suspend fun createFamily(name: String, requestId: String) =
        api.createFamily(CreateFamilyRequest(name = name, requestId = requestId))

    override suspend fun members(familyId: String) = api.members(familyId)

    override suspend fun currentUserId(): ApiResult<String> = when (val result = api.me()) {
        is ApiResult.Success -> ApiResult.Success(result.value.id)
        is ApiResult.Failure -> result
    }

    override suspend fun leave(familyId: String): ApiResult<Unit> =
        api.leave(familyId).also { if (it is ApiResult.Success) forgetFamily(familyId) }

    override suspend fun transferOwnership(familyId: String, newOwnerId: String) =
        api.transferOwnership(familyId, TransferOwnershipRequest(newOwnerId))

    override suspend fun removeMember(familyId: String, userId: String) = api.removeMember(familyId, userId)

    override suspend fun forgetFamily(familyId: String) {
        localData.forEach { it.clear(familyId) }
    }
}
