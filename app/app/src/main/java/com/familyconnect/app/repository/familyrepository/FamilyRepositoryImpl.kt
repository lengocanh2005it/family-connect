package com.familyconnect.app.repository.familyrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.dto.CreateFamilyRequest
import javax.inject.Inject

internal class FamilyRepositoryImpl @Inject constructor(
    private val api: FamilyApi,
) : FamilyRepository {
    override suspend fun createFamily(name: String, requestId: String) =
        api.createFamily(CreateFamilyRequest(name = name, requestId = requestId))

    override suspend fun members(familyId: String) = api.members(familyId)
}
