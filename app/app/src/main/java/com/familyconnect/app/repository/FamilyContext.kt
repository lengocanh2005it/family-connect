package com.familyconnect.app.repository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.chatrepository.ChatRepository

/** Who is looking at which family: the caller's id and the member names to show for author ids. */
data class FamilyContext(val familyId: String, val myUserId: String, val names: Map<String, String>)

/**
 * The context of [familyId], or of the caller's first family when null. Success(null) when the caller
 * is in no family. Uses the chat repository's profile and member calls (and its member cache).
 */
suspend fun ChatRepository.familyContext(familyId: String?): ApiResult<FamilyContext?> {
    val me = when (val result = myUserId()) {
        is ApiResult.Failure -> return result
        is ApiResult.Success -> result.value
    }
    val family = familyId ?: when (val result = families()) {
        is ApiResult.Failure -> return result
        is ApiResult.Success -> result.value.firstOrNull()?.id ?: return ApiResult.Success(null)
    }
    return when (val members = members(family)) {
        is ApiResult.Failure -> members
        is ApiResult.Success -> ApiResult.Success(FamilyContext(family, me, members.value.associate { it.userId to it.displayName }))
    }
}
