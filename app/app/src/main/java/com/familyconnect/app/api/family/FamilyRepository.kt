package com.familyconnect.app.api.family

import com.familyconnect.app.core.cache.CacheDao
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.CachedFamilyEntity
import com.familyconnect.app.core.cache.CachedFamilyMemberEntity
import com.familyconnect.app.core.cache.SyncMetadataEntity
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.model.QuickStatus
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
internal enum class FamilyRole { OWNER, MEMBER }

@Serializable
internal data class Family(val id: String, val name: String)

@Serializable
internal data class MyFamily(val id: String, val name: String, val role: FamilyRole)

@Serializable
internal data class FamilyMember(
    val userId: String,
    val displayName: String,
    val role: FamilyRole,
    val statusText: String? = null,
    val statusEmoji: String? = null,
    val statusExpiresAt: String? = null,
    val avatarVersion: String? = null,
) {
    val quickStatus: QuickStatus? get() = QuickStatus.from(statusText, statusEmoji, statusExpiresAt)
}

@Serializable
internal data class CreateFamilyRequest(val name: String, val requestId: String)

@Serializable
internal data class LeaveFamilyRequest(val requestId: String, val transferToUserId: String? = null)

@Serializable
internal data class DissolveFamilyRequest(val requestId: String)

@Serializable
internal data class RemoveFamilyMemberRequest(val requestId: String)

internal interface FamilyRepository {
    suspend fun create(name: String, requestId: String): ApiResult<Family>
    suspend fun list(networkOnly: Boolean = false): ApiResult<List<MyFamily>>
    suspend fun members(familyId: String, refresh: Boolean = false): ApiResult<List<FamilyMember>>
    suspend fun leave(familyId: String, requestId: String, transferToUserId: String? = null): ApiResult<Unit>
    suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit>
    suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit>
}

internal interface FamilyService {
    @POST("v1/families")
    suspend fun create(@Body request: CreateFamilyRequest): Response<Family>

    @GET("v1/families")
    suspend fun list(): Response<List<MyFamily>>

    @GET("v1/families/{id}/members")
    suspend fun members(@Path("id") familyId: String): Response<List<FamilyMember>>

    @POST("v1/families/{id}/leave")
    suspend fun leave(@Path("id") familyId: String, @Body request: LeaveFamilyRequest): Response<Unit>

    @POST("v1/families/{id}/dissolve")
    suspend fun dissolve(@Path("id") familyId: String, @Body request: DissolveFamilyRequest): Response<Unit>

    @HTTP(method = "DELETE", path = "v1/families/{id}/members/{userId}", hasBody = true)
    suspend fun removeMember(
        @Path("id") familyId: String,
        @Path("userId") userId: String,
        @Body request: RemoveFamilyMemberRequest,
    ): Response<Unit>
}

internal class RetrofitFamilyRepository(
    private val service: FamilyService,
    private val json: Json,
    private val dao: CacheDao,
    private val policy: CachePolicy,
    private val purger: CachePurger,
    private val realtime: RealtimeHints,
) : FamilyRepository {
    @Inject constructor(
        @AuthenticatedApi retrofit: Retrofit,
        json: Json,
        dao: CacheDao,
        policy: CachePolicy,
        purger: CachePurger,
        realtime: RealtimeHints,
    ) : this(retrofit.create(FamilyService::class.java), json, dao, policy, purger, realtime)

    override suspend fun create(name: String, requestId: String): ApiResult<Family> {
        val result = json.apiCall { service.create(CreateFamilyRequest(name, requestId)) }
        if (result is ApiResult.Success) {
            dao.invalidateFamilies()
            realtime.reconnect()
        }
        return result
    }

    override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> {
        var removed = emptyList<String>()
        val result = policy.cacheFirst(
            metadata = dao.metadata(CacheKeys.FAMILIES),
            ttlMs = CachePolicy.FAMILIES_TTL_MS,
            refresh = networkOnly,
            fallbackToCache = !networkOnly,
            cached = { dao.families().map { MyFamily(it.id, it.name, FamilyRole.valueOf(it.role)) } },
            fetch = { json.apiCall { service.list() } },
            save = { families ->
                val current = families.mapTo(HashSet()) { it.id }
                removed = dao.cachedFamilyIds().filterNot { it in current }
                dao.replaceFamilies(
                    families.map { CachedFamilyEntity(it.id, it.name, it.role.name) },
                    SyncMetadataEntity(CacheKeys.FAMILIES, familyId = null, lastFetchedAtEpochMs = policy.now()),
                )
            },
            purge = {},
        )
        removed.forEach { purger.purgeFamily(it) }
        return result
    }

    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
        val key = CacheKeys.members(familyId)
        return policy.cacheFirst(
            metadata = dao.metadata(key),
            ttlMs = CachePolicy.MEMBERS_TTL_MS,
            refresh = refresh,
            cached = {
                dao.members(familyId).map {
                    FamilyMember(
                        it.userId,
                        it.displayName,
                        FamilyRole.valueOf(it.role),
                        it.statusText,
                        it.statusEmoji,
                        it.statusExpiresAt,
                        it.avatarVersion,
                    )
                }
            },
            fetch = { json.apiCall { service.members(familyId) } },
            save = { members ->
                dao.replaceMembers(
                    familyId,
                    members.mapIndexed { index, it ->
                        CachedFamilyMemberEntity(
                            familyId,
                            it.userId,
                            it.displayName,
                            it.role.name,
                            index,
                            it.statusText,
                            it.statusEmoji,
                            it.statusExpiresAt,
                            it.avatarVersion,
                        )
                    },
                    SyncMetadataEntity(key, familyId, policy.now()),
                )
            },
            purge = { purger.purgeFamily(familyId) },
        )
    }

    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> {
        val result = json.apiCall(Unit) { service.leave(familyId, LeaveFamilyRequest(requestId, transferToUserId)) }
        if (result is ApiResult.Success) purger.purgeFamily(familyId)
        return result
    }

    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> {
        val result = json.apiCall(Unit) { service.dissolve(familyId, DissolveFamilyRequest(requestId)) }
        if (result is ApiResult.Success) purger.purgeFamily(familyId)
        return result
    }

    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> {
        val result = json.apiCall(Unit) { service.removeMember(familyId, userId, RemoveFamilyMemberRequest(requestId)) }
        if (result is ApiResult.Success) policy.purge {
            dao.deleteMetadata(CacheKeys.members(familyId))
            dao.directConversation(familyId, userId)?.let { dao.deleteConversation(it.id) }
        }
        return result
    }
}
