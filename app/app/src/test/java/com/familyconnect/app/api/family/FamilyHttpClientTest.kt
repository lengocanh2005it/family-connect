package com.familyconnect.app.api.family

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.FakeCachePurger
import com.familyconnect.app.core.cache.MutableClock
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class FamilyHttpClientTest {
    @Test fun lifecycleRequestsSendTheirContractBodyAndAccept204() = runTest {
        MockWebServer().use { server ->
            server.start()
            val retrofit = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                .build()
            val dao = FakeCacheDao()
            val policy = CachePolicy(MutableClock())
            val repository = RetrofitFamilyRepository(retrofit, Json, dao, policy, FakeCachePurger(dao, policy), FakeRealtimeHints())
            repeat(3) { server.enqueue(MockResponse().setResponseCode(204)) }

            assertEquals(ApiResult.Success(Unit), repository.leave("family", "leave-id", "member"))
            server.takeRequest().let {
                assertEquals("POST" to "/v1/families/family/leave", it.method to it.path)
                assertEquals("""{"requestId":"leave-id","transferToUserId":"member"}""", it.body.readUtf8())
            }
            assertEquals(ApiResult.Success(Unit), repository.dissolve("family", "dissolve-id"))
            server.takeRequest().let {
                assertEquals("POST" to "/v1/families/family/dissolve", it.method to it.path)
                assertEquals("""{"requestId":"dissolve-id"}""", it.body.readUtf8())
            }
            assertEquals(ApiResult.Success(Unit), repository.removeMember("family", "member", "remove-id"))
            server.takeRequest().let {
                assertEquals("DELETE" to "/v1/families/family/members/member", it.method to it.path)
                assertEquals("""{"requestId":"remove-id"}""", it.body.readUtf8())
            }
        }
    }
}
