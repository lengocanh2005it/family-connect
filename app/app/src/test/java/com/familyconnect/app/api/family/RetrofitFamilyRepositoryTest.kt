package com.familyconnect.app.api.family

import com.familyconnect.app.api.profile.OwnAvatar
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.api.profile.RetrofitSettingsRepository
import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachedConversationEntity
import com.familyconnect.app.core.cache.CachedMessageEntity
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.MemberAvatar
import com.familyconnect.app.core.cache.FakeCachePurger
import com.familyconnect.app.core.cache.MutableClock
import com.familyconnect.app.core.cache.successValue
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.Response

class RetrofitFamilyRepositoryTest {
    private val clock = MutableClock()
    private val policy = CachePolicy(clock)
    private val dao = FakeCacheDao()
    private val purger = FakeCachePurger(dao, policy)
    private val service = FakeFamilyService()
    private val hints = FakeRealtimeHints()
    private val repository = RetrofitFamilyRepository(service, Json, dao, policy, purger, hints)
    private val ownAvatar = OwnAvatar(
        object : ProfileService { override suspend fun me() = Response.success(OwnProfileDto("me")) },
        Json,
    )

    @Test fun onlyACreatedFamilyOpensANewSocket() = runTest {
        repository.list()
        assertEquals(0, hints.reconnects)

        assertEquals(Family("family-2", "Home"), repository.create("Home", "create-id").successValue())
        assertEquals(1, hints.reconnects)
    }

    @Test fun freshMembersComeFromCacheWithoutTheServer() = runTest {
        assertEquals(listOf(OWNER_A, MEMBER_B), repository.members(FAMILY).successValue())
        clock.nowMs += CachePolicy.MEMBERS_TTL_MS - 1
        service.members = listOf(OWNER_A)

        assertEquals(listOf(OWNER_A, MEMBER_B), repository.members(FAMILY).successValue())
        assertEquals(1, service.memberCalls)
    }

    @Test fun cachedMembersKeepTheirQuickStatusAndPicture() = runTest {
        val withStatus = MEMBER_B.copy(avatarVersion = "version-1", statusText = "At school", statusEmoji = "🏫", statusExpiresAt = "2026-12-12T11:00:00Z")
        service.members = listOf(OWNER_A, withStatus)
        repository.members(FAMILY)

        assertEquals(listOf(OWNER_A, withStatus), repository.members(FAMILY).successValue())
        assertEquals(1, service.memberCalls)
    }

    @Test fun explicitRefreshSkipsTheFreshCache() = runTest {
        repository.members(FAMILY)
        service.members = listOf(OWNER_A)

        assertEquals(listOf(OWNER_A), repository.members(FAMILY, refresh = true).successValue())
        assertEquals(2, service.memberCalls)
    }

    @Test fun staleMembersRefreshAndRestampMetadata() = runTest {
        repository.members(FAMILY)
        clock.nowMs += CachePolicy.MEMBERS_TTL_MS
        service.members = listOf(OWNER_A)

        assertEquals(listOf(OWNER_A), repository.members(FAMILY).successValue())
        assertEquals(2, service.memberCalls)
        assertEquals(clock.nowMs, dao.metadata(CacheKeys.members(FAMILY))?.lastFetchedAtEpochMs)
        assertEquals(1, dao.members(FAMILY).size)
    }

    @Test fun offlineKeepsShowingCachedMembers() = runTest {
        repository.members(FAMILY)
        clock.nowMs += CachePolicy.MEMBERS_TTL_MS
        service.offline = true

        assertEquals(listOf(OWNER_A, MEMBER_B), repository.members(FAMILY).successValue())
        assertTrue(purger.purgedFamilies.isEmpty())
    }

    @Test fun offlineWithNothingCachedReportsNetworkError() = runTest {
        service.offline = true
        assertEquals(ApiResult.Failure(ApiError.Network), repository.members(FAMILY))
    }

    @Test fun notFoundOnMembersPurgesThatFamily() = runTest {
        repository.list()
        repository.members(FAMILY)
        dao.insertMessages(listOf(CachedMessageEntity("conv", "c-1", FAMILY, "m-1", "u", "TEXT", "hi", "2026-12-01T00:00:00Z")))
        clock.nowMs += CachePolicy.MEMBERS_TTL_MS
        service.memberStatus = 404

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), repository.members(FAMILY))
        assertEquals(listOf(FAMILY), purger.purgedFamilies)
        assertTrue(dao.members(FAMILY).isEmpty())
        assertTrue(dao.messageRows.isEmpty())
        assertTrue(dao.families().isEmpty())
        assertNull(dao.metadata(CacheKeys.members(FAMILY)))
    }

    @Test fun serverErrorOrUnauthorizedNeverPurges() = runTest {
        repository.members(FAMILY)
        for (status in listOf(500, 401, 403)) {
            clock.nowMs += CachePolicy.MEMBERS_TTL_MS
            service.memberStatus = status
            repository.members(FAMILY)
        }
        assertTrue(purger.purgedFamilies.isEmpty())
        assertEquals(2, dao.members(FAMILY).size)
    }

    @Test fun familyMissingFromListIsPurged() = runTest {
        repository.list()
        repository.members(FAMILY)
        clock.nowMs += CachePolicy.FAMILIES_TTL_MS
        service.families = emptyList()

        assertEquals(emptyList<MyFamily>(), repository.list().successValue())
        assertEquals(listOf(FAMILY), purger.purgedFamilies)
        assertTrue(dao.members(FAMILY).isEmpty())
    }

    @Test fun familyKnownOnlyFromTheListIsStillPurgedWhenItDisappears() = runTest {
        repository.list()
        clock.nowMs += CachePolicy.FAMILIES_TTL_MS
        service.families = emptyList()

        repository.list()
        assertEquals(listOf(FAMILY), purger.purgedFamilies)
    }

    @Test fun freshFamiliesComeFromCacheAndCreateInvalidatesThem() = runTest {
        repository.list()
        assertEquals(listOf(MyFamily(FAMILY, "Nguyen", FamilyRole.OWNER)), repository.list().successValue())
        assertEquals(1, service.listCalls)

        repository.create("Second", "req-1")
        repository.list()
        assertEquals(2, service.listCalls)
    }

    @Test fun remainingFamiliesAreAvailableOfflineAfterReconciliation() = runTest {
        val retained = MyFamily("family-2", "Tran", FamilyRole.MEMBER)
        service.families = service.families + retained
        repository.list()
        clock.nowMs += CachePolicy.FAMILIES_TTL_MS
        service.families = listOf(retained)
        repository.list()
        service.offline = true

        assertEquals(listOf(retained), repository.list().successValue())
        assertEquals(listOf(FAMILY), purger.purgedFamilies)
    }

    @Test fun emptyListRemainsAvailableOfflineAfterLastFamilyIsRemoved() = runTest {
        repository.list()
        clock.nowMs += CachePolicy.FAMILIES_TTL_MS
        service.families = emptyList()
        repository.list()
        service.offline = true

        assertEquals(emptyList<MyFamily>(), repository.list().successValue())
    }

    @Test fun notFoundInvalidatesTheListButPreservesOtherFamiliesOffline() = runTest {
        val retained = MyFamily("family-2", "Tran", FamilyRole.MEMBER)
        service.families = service.families + retained
        repository.list()
        service.memberStatus = 404
        repository.members(FAMILY)
        service.offline = true

        assertEquals(listOf(retained), repository.list().successValue())
    }

    @Test fun createInvalidationPreservesOfflineFallback() = runTest {
        val cached = repository.list().successValue()
        repository.create("Second", "req-1")
        service.offline = true

        assertEquals(cached, repository.list().successValue())
    }

    @Test fun networkOnlyBypassesFreshCacheAndDoesNotHideServerFailures() = runTest {
        repository.list()
        service.families = listOf(MyFamily(FAMILY, "Nguyen", FamilyRole.MEMBER))
        assertEquals(service.families, repository.list(networkOnly = true).successValue())
        assertEquals(2, service.listCalls)
        for (status in listOf(500, 401, 403)) {
            service.listStatus = status
            assertTrue(repository.list(networkOnly = true) is ApiResult.Failure)
        }
        service.offline = true
        assertEquals(ApiResult.Failure(ApiError.Network), repository.list(networkOnly = true))
    }

    @Test fun settingsAlwaysVerifiesMembershipAgainstTheServer() = runTest {
        val retrofit = Retrofit.Builder()
            .baseUrl("https://example.invalid/")
            .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
            .build()
        val settings = RetrofitSettingsRepository(retrofit, Json, repository, dao, ownAvatar)
        repository.list()
        service.families = listOf(MyFamily(FAMILY, "Nguyen", FamilyRole.MEMBER))

        assertEquals(service.families, settings.families().successValue())
        assertEquals(2, service.listCalls)
        service.offline = true
        assertEquals(ApiResult.Failure(ApiError.Network), settings.families())
    }

    @Test fun aNewOrRemovedPhotoShowsInTheCachedMembersAtOnce() = runTest {
        var status = 200
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = if (chain.request().method == "PUT") """{"avatarVersion":"version-1"}""" else ""
            okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val retrofit = Retrofit.Builder().baseUrl("https://example.invalid/").client(client)
            .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
            .build()
        val settings = RetrofitSettingsRepository(retrofit, Json, repository, dao, ownAvatar)
        suspend fun versions() = repository.members(FAMILY).successValue().map { it.avatarVersion }
        versions()

        settings.setAvatar(MEMBER_B.userId, byteArrayOf(1))
        assertEquals(listOf(null, "version-1"), versions())
        assertEquals("version-1", ownAvatar.current.value?.version)
        status = 500
        settings.removeAvatar(MEMBER_B.userId)
        assertEquals(listOf(null, "version-1"), versions())
        status = 200
        settings.removeAvatar(MEMBER_B.userId)
        assertEquals(listOf(null, null), versions())
        assertNull(ownAvatar.current.value?.version)
    }

    @Test fun aRefreshedPictureReplacesTheOldVersionInEveryCachedFamily() = runTest {
        service.members = listOf(OWNER_A, MEMBER_B.copy(avatarVersion = "version-1"))
        repository.members("other-family")
        repository.members(FAMILY)
        assertEquals(listOf(MemberAvatar(MEMBER_B.userId, "version-1")), dao.memberAvatars().first())

        service.members = listOf(OWNER_A, MEMBER_B)
        repository.members(FAMILY, refresh = true)

        assertEquals(emptyList<MemberAvatar>(), dao.memberAvatars().first())
    }

    @Test fun confirmedLeaveAndDissolvePurgeTheFamiliesOfflineData() = runTest {
        val actions: List<suspend () -> ApiResult<Unit>> = listOf(
            { repository.leave(FAMILY, "leave-id") },
            { repository.dissolve(FAMILY, "dissolve-id") },
        )
        for (action in actions) {
            repository.list(networkOnly = true)
            repository.members(FAMILY, refresh = true)
            dao.insertMessages(listOf(CachedMessageEntity("conv", "c-1", FAMILY, "m-1", "u", "TEXT", "hi", "2026-12-01T00:00:00Z")))

            assertEquals(ApiResult.Success(Unit), action())

            assertTrue(dao.families().isEmpty())
            assertTrue(dao.members(FAMILY).isEmpty())
            assertTrue(dao.messageRows.isEmpty())
            assertNull(dao.metadata(CacheKeys.members(FAMILY)))
        }
        assertEquals(listOf(FAMILY, FAMILY), purger.purgedFamilies)
    }

    @Test fun confirmedRemoveInvalidatesTheRosterAndFetchesTheNewMembers() = runTest {
        repository.list()
        repository.members(FAMILY)
        service.members = listOf(OWNER_A)

        assertEquals(ApiResult.Success(Unit), repository.removeMember(FAMILY, MEMBER_B.userId, "remove-id"))

        assertNull(dao.metadata(CacheKeys.members(FAMILY)))
        assertEquals(listOf(OWNER_A), repository.members(FAMILY).successValue())
        assertEquals(2, service.memberCalls)
        assertEquals(1, dao.families().size)
        assertTrue(purger.purgedFamilies.isEmpty())
    }

    @Test fun confirmedRemoveDropsOnlyTheRemovedMembersDirectChat() = runTest {
        dao.saveDirectConversation(CachedConversationEntity("dm-b", FAMILY, "DIRECT", "2026-12-01T00:00:00Z", MEMBER_B.userId))
        dao.saveDirectConversation(CachedConversationEntity("dm-c", FAMILY, "DIRECT", "2026-12-01T00:00:00Z", "user-c"))

        repository.removeMember(FAMILY, MEMBER_B.userId, "remove-id")

        assertEquals(setOf("dm-c"), dao.conversationRows.keys)
    }

    @Test fun failedFamilyActionsKeepTheOfflineCache() = runTest {
        repository.list()
        repository.members(FAMILY)
        service.lifecycleStatus = 500

        assertTrue(repository.leave(FAMILY, "leave-id") is ApiResult.Failure)
        assertTrue(repository.dissolve(FAMILY, "dissolve-id") is ApiResult.Failure)
        assertTrue(repository.removeMember(FAMILY, MEMBER_B.userId, "remove-id") is ApiResult.Failure)

        assertEquals(1, dao.families().size)
        assertEquals(2, dao.members(FAMILY).size)
        assertEquals(clock.nowMs, dao.metadata(CacheKeys.members(FAMILY))?.lastFetchedAtEpochMs)
        assertTrue(purger.purgedFamilies.isEmpty())
    }

    private class FakeFamilyService : FamilyService {
        var families = listOf(MyFamily(FAMILY, "Nguyen", FamilyRole.OWNER))
        var members = listOf(OWNER_A, MEMBER_B)
        var memberStatus = 200
        var offline = false
        var listCalls = 0
        var listStatus = 200
        var memberCalls = 0
        var lifecycleStatus = 204

        override suspend fun create(request: CreateFamilyRequest) = Response.success(Family("family-2", request.name))

        override suspend fun list(): Response<List<MyFamily>> {
            listCalls++
            if (offline) throw IOException("Synthetic offline")
            if (listStatus != 200) return Response.error(listStatus, (if (listStatus == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
            return Response.success(families)
        }

        override suspend fun members(familyId: String): Response<List<FamilyMember>> {
            memberCalls++
            if (offline) throw IOException("Synthetic offline")
            if (memberStatus != 200) return Response.error(memberStatus, (if (memberStatus == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
            return Response.success(members)
        }

        override suspend fun leave(familyId: String, request: LeaveFamilyRequest) = lifecycleResponse()
        override suspend fun dissolve(familyId: String, request: DissolveFamilyRequest) = lifecycleResponse()
        override suspend fun removeMember(familyId: String, userId: String, request: RemoveFamilyMemberRequest) = lifecycleResponse()

        private fun lifecycleResponse(): Response<Unit> = if (lifecycleStatus == 204) {
            Response.success(204, Unit)
        } else {
            Response.error(lifecycleStatus, (if (lifecycleStatus == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
        }
    }

    private companion object {
        const val FAMILY = "family-1"
        val OWNER_A = FamilyMember("user-a", "An", FamilyRole.OWNER)
        val MEMBER_B = FamilyMember("user-b", "Binh", FamilyRole.MEMBER)
    }
}
