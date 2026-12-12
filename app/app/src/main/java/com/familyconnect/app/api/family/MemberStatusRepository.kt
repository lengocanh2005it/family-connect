package com.familyconnect.app.api.family

import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.model.QuickStatus
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.PUT
import retrofit2.http.Path

@Serializable
internal data class SetMemberStatusRequest(val text: String, val emoji: String? = null, val ttlSeconds: Int)

@Serializable
internal data class MemberStatusResponse(
    val statusText: String? = null,
    val statusEmoji: String? = null,
    val statusExpiresAt: String? = null,
)

internal data class MyFamilyStatus(val familyId: String, val status: QuickStatus?)

internal interface MemberStatusRepository {
    suspend fun mine(refresh: Boolean = false): ApiResult<MyFamilyStatus?>

    suspend fun set(familyId: String, text: String, emoji: String?, ttlSeconds: Int): ApiResult<QuickStatus?>

    suspend fun clear(familyId: String): ApiResult<Unit>
}

internal interface MemberStatusService {
    @PUT("v1/families/{id}/members/me/status")
    suspend fun set(@Path("id") familyId: String, @Body request: SetMemberStatusRequest): Response<MemberStatusResponse>

    @DELETE("v1/families/{id}/members/me/status")
    suspend fun clear(@Path("id") familyId: String): Response<Unit>
}

internal class RetrofitMemberStatusRepository(
    private val service: MemberStatusService,
    private val families: FamilyRepository,
    private val tokens: AccessTokenProvider,
    private val json: Json,
    private val dao: CacheDao,
    private val policy: CachePolicy,
) : MemberStatusRepository {
    @Inject constructor(
        @AuthenticatedApi retrofit: Retrofit,
        families: FamilyRepository,
        tokens: AccessTokenProvider,
        json: Json,
        dao: CacheDao,
        policy: CachePolicy,
    ) : this(retrofit.create(MemberStatusService::class.java), families, tokens, json, dao, policy)

    override suspend fun mine(refresh: Boolean): ApiResult<MyFamilyStatus?> {
        val family = when (val result = families.list()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value.singleOrNull() ?: return ApiResult.Success(null)
        }
        val myId = tokens.current()?.userId() ?: return ApiResult.Failure(ApiError.Unauthorized)
        return when (val result = families.members(family.id, refresh)) {
            is ApiResult.Failure -> result
            is ApiResult.Success ->
                ApiResult.Success(MyFamilyStatus(family.id, result.value.firstOrNull { it.userId == myId }?.quickStatus))
        }
    }

    override suspend fun set(familyId: String, text: String, emoji: String?, ttlSeconds: Int): ApiResult<QuickStatus?> {
        val result = json.apiCall { service.set(familyId, SetMemberStatusRequest(text, emoji, ttlSeconds)) }
        if (result is ApiResult.Success) invalidateMembers(familyId)
        return when (result) {
            is ApiResult.Success -> with(result.value) {
                ApiResult.Success(QuickStatus.from(statusText, statusEmoji, statusExpiresAt))
            }
            is ApiResult.Failure -> result
        }
    }

    override suspend fun clear(familyId: String): ApiResult<Unit> {
        val result = json.apiCall(Unit) { service.clear(familyId) }
        if (result is ApiResult.Success) invalidateMembers(familyId)
        return result
    }

    private suspend fun invalidateMembers(familyId: String) {
        policy.purge { dao.deleteMetadata(CacheKeys.members(familyId)) }
    }
}
