package com.familyconnect.app.ui.moments

import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiResult

internal class FakeFamilies(
    var result: ApiResult<List<MyFamily>> = ApiResult.Success(
        listOf(MyFamily("family-1", "Home", FamilyRole.OWNER)),
    ),
) : FamilyRepository {
    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    override suspend fun list(networkOnly: Boolean) = result
    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
}
