package com.familyconnect.app.repository.familyrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyMemberDto

internal interface FamilyRepository {
    /** The same [requestId] on a retry returns the family the first call created (F02). */
    suspend fun createFamily(name: String, requestId: String): ApiResult<FamilyDto>
    suspend fun members(familyId: String): ApiResult<List<FamilyMemberDto>>

    /** The signed-in user's profile id, to tell "me" apart in the member list. */
    suspend fun currentUserId(): ApiResult<String>

    /** Leaves the family. On success this device's data for that family is already gone. */
    suspend fun leave(familyId: String): ApiResult<Unit>
    suspend fun transferOwnership(familyId: String, newOwnerId: String): ApiResult<Unit>
    suspend fun removeMember(familyId: String, userId: String): ApiResult<Unit>

    /** Drops this device's data for a family the user can no longer see (removed, or the family is gone). */
    suspend fun forgetFamily(familyId: String)
}
