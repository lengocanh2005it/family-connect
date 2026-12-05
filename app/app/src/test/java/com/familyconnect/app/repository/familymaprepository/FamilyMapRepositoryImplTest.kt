package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.api.location.FamilyLocationsResponseDto
import com.familyconnect.app.api.location.MemberLocationDto
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedFamily
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.ui.home.share.ShareMember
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

class FamilyMapRepositoryImplTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var repository: FamilyMapRepositoryImpl
    private val old = MemberLocationDto(
        userId = "member", shareId = "old", lat = 10.0, lon = 106.0,
        receivedAt = "2026-12-05T10:00:00Z", freshness = "STALE",
    )
    private val recent = old.copy(
        shareId = "recent", lat = 11.0, receivedAt = "2026-12-05T10:05:00Z", freshness = "FRESH",
    )

    @Before fun setUp() {
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        val members = object : ConnectedMembersRepository {
            override suspend fun connectedFamily() = ConnectedFamily("family", listOf(ShareMember("member", "Member")))
            override suspend fun membersOf(familyId: String) = connectedFamily().members
        }
        repository = FamilyMapRepositoryImpl(retrofit, json, members)
    }

    @After fun tearDown() { server.shutdown() }

    private fun enqueue(vararg locations: MemberLocationDto) {
        val body = json.encodeToString(FamilyLocationsResponseDto.serializer(), FamilyLocationsResponseDto("family", locations.toList()))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    @Test fun newestUsableSampleWinsRegardlessOfResponseOrder() = runTest {
        for (entries in listOf(listOf(old, recent), listOf(recent, old))) {
            enqueue(*entries.toTypedArray())
            val pin = repository.loadMembers().single()
            assertEquals(11.0, pin.latitude!!, 0.0)
            assertEquals(Freshness.FRESH, pin.freshness)
        }
    }

    @Test fun shareWithoutSampleDoesNotHideAUsableLocation() = runTest {
        enqueue(recent.copy(shareId = "empty", lat = null, lon = null, receivedAt = null, freshness = "UNKNOWN"), recent)
        assertEquals(11.0, repository.loadMembers().single().latitude!!, 0.0)
    }

    @Test fun unusableNewerSampleDoesNotHideAUsableLocation() = runTest {
        enqueue(recent.copy(shareId = "unknown", freshness = "UNKNOWN"), old)
        val pin = repository.loadMembers().single()
        assertEquals(10.0, pin.latitude!!, 0.0)
        assertEquals(Freshness.STALE, pin.freshness)
    }

    @Test fun activeShareWinsOverEndedShareAndMissingSharesStayHidden() = runTest {
        enqueue(old.copy(freshness = "SHARING_OFF", lat = null, lon = null), recent)
        assertEquals(11.0, repository.loadMembers().single().latitude!!, 0.0)
        enqueue(old.copy(freshness = "SHARING_OFF", lat = null, lon = null))
        assertEquals(false, repository.loadMembers().single().showsOnMap)
        enqueue()
        assertEquals(Freshness.NOT_SHARING, repository.loadMembers().single().freshness)
    }
}
