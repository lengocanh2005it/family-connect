package com.familyconnect.app.api.location

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class OwnShareStatusTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var repository: RetrofitLocationShareRepository

    private val mine = MemberLocationDto(
        userId = "me", shareId = "share-1", freshness = "SHARING_OFF",
        status = "STOPPED", expiresAt = "2026-12-05T10:30:00Z",
    )
    private val other = MemberLocationDto(
        userId = "other", shareId = "share-9", freshness = "FRESH",
        status = "ACTIVE", expiresAt = "2026-12-05T11:00:00Z",
    )

    @Before fun setUp() {
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        repository = RetrofitLocationShareRepository(retrofit, json)
    }

    @After fun tearDown() { server.shutdown() }

    private fun enqueue(vararg members: MemberLocationDto) {
        val body = json.encodeToString(
            FamilyLocationsResponseDto.serializer(),
            FamilyLocationsResponseDto("family-1", members.toList(), "2026-12-05T10:10:00Z"),
        )
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    @Test fun picksTheCallersOwnEntry() = runTest {
        enqueue(other, mine)
        val result = repository.ownShareStatus("family-1", "me", "share-1")
        assertEquals(
            ApiResult.Success(
                OwnShareStatus("share-1", "STOPPED", Instant.parse("2026-12-05T10:30:00Z"), Instant.parse("2026-12-05T10:10:00Z")),
            ),
            result,
        )
        assertEquals("/v1/families/family-1/locations", server.takeRequest().path)
    }

    @Test fun picksTheRestoredShareWhenAnotherDeviceHasANewerShare() = runTest {
        val restored = mine.copy(status = "ACTIVE")
        enqueue(restored.copy(shareId = "newer-share"), restored)
        val result = repository.ownShareStatus("family-1", "me", "share-1") as ApiResult.Success
        assertEquals("share-1", result.value?.shareId)
        assertEquals("ACTIVE", result.value?.status)
    }

    @Test fun anotherOwnedShareDoesNotReplaceAMissingRestoredShare() = runTest {
        enqueue(mine.copy(shareId = "another-device", status = "ACTIVE"))
        assertEquals(ApiResult.Success(null), repository.ownShareStatus("family-1", "me", "share-1"))
    }

    @Test fun matchingShareIdFromAnotherOwnerIsIgnored() = runTest {
        enqueue(other.copy(shareId = "share-1"))
        assertEquals(ApiResult.Success(null), repository.ownShareStatus("family-1", "me", "share-1"))
    }

    @Test fun noOwnEntryMeansTheServerHasNoShare() = runTest {
        enqueue(other)
        assertEquals(ApiResult.Success(null), repository.ownShareStatus("family-1", "me", "share-1"))
    }

    @Test fun anEntryWithoutStatusIsUnexpected() = runTest {
        enqueue(mine.copy(status = null))
        assertEquals(ApiResult.Failure(ApiError.Unexpected(null, null)), repository.ownShareStatus("family-1", "me", "share-1"))
    }

    @Test fun outsiderGetsNotFound() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"NOT_FOUND"}"""))
        val result = repository.ownShareStatus("family-1", "me", "share-1")
        assertEquals(404, ((result as ApiResult.Failure).error as ApiError.Unexpected).status)
    }
}
