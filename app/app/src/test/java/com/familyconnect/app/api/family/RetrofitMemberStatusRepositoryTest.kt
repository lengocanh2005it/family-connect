package com.familyconnect.app.api.family

import com.familyconnect.app.core.cache.CacheKeys
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.MutableClock
import com.familyconnect.app.core.cache.SyncMetadataEntity
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.QuickStatus
import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class RetrofitMemberStatusRepositoryTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private val dao = FakeCacheDao()
    private val policy = CachePolicy(MutableClock())
    private val families = FakeFamilies()
    private var token: AccessToken? = tokenFor(ME)
    private lateinit var repository: RetrofitMemberStatusRepository

    @Before fun setUp() {
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        val tokens = object : AccessTokenProvider {
            override fun current() = token
            override suspend fun refresh(expired: AccessToken): AccessToken? = null
        }
        repository = RetrofitMemberStatusRepository(retrofit, families, tokens, json, dao, policy)
        dao.metadataRows[CacheKeys.members(FAMILY)] = SyncMetadataEntity(CacheKeys.members(FAMILY), FAMILY, 0)
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun setSendsOnlyTheStatusFieldsAndReturnsTheServerExpiry() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"statusText":"At school","statusEmoji":"🏫","statusExpiresAt":"2026-12-12T11:00:00.000Z"}""",
            ),
        )

        val result = repository.set(FAMILY, "At school", "🏫", 3600)

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/families/$FAMILY/members/me/status", request.path)
        assertEquals("""{"text":"At school","emoji":"🏫","ttlSeconds":3600}""", request.body.readUtf8())
        assertEquals(
            ApiResult.Success(QuickStatus("At school", "🏫", Instant.parse("2026-12-12T11:00:00Z"))),
            result,
        )
        assertNull("the cached member list must refetch", dao.metadata(CacheKeys.members(FAMILY)))
    }

    @Test fun setWithoutEmojiOmitsIt() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"statusText":"Busy","statusEmoji":null,"statusExpiresAt":"2026-12-12T11:00:00Z"}""",
            ),
        )
        repository.set(FAMILY, "Busy", null, 60)
        assertEquals("""{"text":"Busy","ttlSeconds":60}""", server.takeRequest().body.readUtf8())
    }

    @Test fun clearCallsDeleteAndInvalidatesTheMemberCache() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(ApiResult.Success(Unit), repository.clear(FAMILY))

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/v1/families/$FAMILY/members/me/status", request.path)
        assertNull(dao.metadata(CacheKeys.members(FAMILY)))
    }

    @Test fun outsiderNotFoundIsReportedAndKeepsTheCache() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(404).setHeader("Content-Type", "application/json")
                .setBody("""{"code":"NOT_FOUND","message":"Not found"}"""),
        )

        val result = repository.clear(FAMILY)

        assertEquals(404, ((result as ApiResult.Failure).error as ApiError.Unexpected).status)
        assertNotNull(dao.metadata(CacheKeys.members(FAMILY)))
    }

    @Test fun mineFindsTheCallersOwnRowOnly() = runTest {
        families.members = listOf(
            FamilyMember("other", "Other", FamilyRole.OWNER, "Not mine", null, "2026-12-12T11:00:00Z"),
            FamilyMember(ME, "Me", FamilyRole.MEMBER, "At school", "🏫", "2026-12-12T11:00:00Z"),
        )
        val mine = (repository.mine() as ApiResult.Success).value!!
        assertEquals(FAMILY, mine.familyId)
        assertEquals("At school", mine.status?.text)
    }

    @Test fun mineWithoutAFamilyIsEmpty() = runTest {
        families.families = emptyList()
        assertEquals(ApiResult.Success(null), repository.mine())
    }

    @Test fun mineWithoutASessionIsUnauthorized() = runTest {
        token = null
        assertEquals(ApiResult.Failure(ApiError.Unauthorized), repository.mine())
    }

    private class FakeFamilies : FamilyRepository {
        var families = listOf(MyFamily(FAMILY, "Family", FamilyRole.MEMBER))
        var members = emptyList<FamilyMember>()

        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean) = ApiResult.Success(families)
        override suspend fun members(familyId: String, refresh: Boolean) = ApiResult.Success(members)
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }

    private companion object {
        const val FAMILY = "family-1"
        const val ME = "me"

        fun tokenFor(userId: String): AccessToken {
            val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"$userId"}""".toByteArray())
            return AccessToken("header.$payload.signature", sessionId = 1, generation = 1)
        }
    }
}
