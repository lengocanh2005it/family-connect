package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.R
import com.familyconnect.app.api.location.FamilyLocationsResponseDto
import com.familyconnect.app.api.location.MemberLocationDto
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedFamily
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.repository.connectedmembersrepository.FamilyGoneException
import com.familyconnect.app.ui.home.familymap.markerAgeLabel
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.home.share.ShareMember
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class FamilyMapRepositoryImplTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var repository: FamilyMapRepositoryImpl
    private val deviceNow = Instant.parse("2026-12-05T10:10:00Z")
    private val old = MemberLocationDto(
        userId = "member", shareId = "old", lat = 10.0, lon = 106.0,
        receivedAt = "2026-12-05T10:00:00Z", freshness = "STALE",
    )
    private val recent = old.copy(
        shareId = "recent", lat = 11.0, receivedAt = "2026-12-05T10:05:00Z", freshness = "FRESH",
    )

    private val refreshes = mutableListOf<Boolean>()
    private var removedOnServer = false
    private var membersGone = false
    private var listedStatuses: Map<String, QuickStatus> = emptyMap()

    @Before fun setUp() {
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        val members = object : ConnectedMembersRepository {
            override suspend fun connectedFamily(refresh: Boolean): ConnectedFamily {
                refreshes += refresh
                if (!refresh && membersGone) throw FamilyGoneException()
                return if (refresh && removedOnServer) ConnectedFamily(null, emptyList())
                else ConnectedFamily("family", listOf(ShareMember("member", "Member")), listedStatuses)
            }
            override suspend fun membersOf(familyId: String) = connectedFamily().members
        }
        repository = FamilyMapRepositoryImpl(retrofit, json, members, Clock.fixed(deviceNow, ZoneOffset.UTC))
    }

    @After fun tearDown() { server.shutdown() }

    private fun enqueue(vararg locations: MemberLocationDto, serverTime: String? = null) {
        val body = json.encodeToString(
            FamilyLocationsResponseDto.serializer(),
            FamilyLocationsResponseDto("family", locations.toList(), serverTime),
        )
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    @Test fun removalFromTheFamilyShowsNoMembersInsteadOfAnError() = runTest {
        removedOnServer = true
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"NOT_FOUND"}"""))
        assertEquals(emptyList<MemberPin>(), repository.loadMembers())
        assertEquals(listOf(false, true), refreshes)
    }

    @Test fun removalSeenOnTheMemberListShowsNoMembersInsteadOfAnError() = runTest {
        removedOnServer = true
        membersGone = true
        assertEquals(emptyList<MemberPin>(), repository.loadMembers())
        assertEquals(0, server.requestCount)
    }

    @Test fun aRepeatedNotFoundIsAnErrorAndIsCheckedOnlyOnce() = runTest {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"NOT_FOUND"}""")) }
        val error = runCatching { repository.loadMembers() }.exceptionOrNull()
        assertEquals(true, error is IOException)
        assertEquals(listOf(false, true), refreshes)
    }

    @Test fun aServerErrorDoesNotRecheckTheFamily() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val error = runCatching { repository.loadMembers() }.exceptionOrNull()
        assertEquals(true, error is IOException)
        assertEquals(listOf(false), refreshes)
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

    @Test fun serverLowAccuracyFlagMarksThePinApproximate() = runTest {
        enqueue(recent.copy(accuracy = 60.0, accuracyLow = true))
        assertEquals(true, repository.loadMembers().single().isLowAccuracy)
        enqueue(recent.copy(accuracy = 60.0, accuracyLow = false))
        assertEquals(false, repository.loadMembers().single().isLowAccuracy)
    }

    @Test fun activeShareWinsOverEndedShareAndMissingSharesStayHidden() = runTest {
        enqueue(old.copy(freshness = "SHARING_OFF", lat = null, lon = null), recent)
        assertEquals(11.0, repository.loadMembers().single().latitude!!, 0.0)
        enqueue(old.copy(freshness = "SHARING_OFF", lat = null, lon = null))
        assertEquals(false, repository.loadMembers().single().showsOnMap)
        enqueue()
        assertEquals(Freshness.NOT_SHARING, repository.loadMembers().single().freshness)
    }

    @Test fun aPhoneClockAheadOfTheServerKeepsAJustReceivedPinLive() = runTest {
        val received = "2026-12-05T10:00:00Z"
        enqueue(recent.copy(receivedAt = received), serverTime = "2026-12-05T10:00:05Z")
        val pin = repository.loadMembers().single()
        assertEquals(Instant.parse("2026-12-05T10:09:55Z"), pin.receivedAt)
        assertEquals(Freshness.FRESH, pin.freshnessAt(deviceNow))
        assertEquals(UiText(R.string.time_just_now), pin.markerAgeLabel(deviceNow))
    }

    @Test fun aPhoneClockBehindTheServerStillAgesThePin() = runTest {
        enqueue(recent.copy(receivedAt = "2026-12-05T10:20:00Z"), serverTime = "2026-12-05T10:23:00Z")
        val pin = repository.loadMembers().single()
        assertEquals(Freshness.STALE, pin.freshnessAt(deviceNow))
        assertEquals(UiText(R.string.time_minutes_ago, 3L), pin.markerAgeLabel(deviceNow))
    }

    @Test fun withoutServerTimeTheReceiveTimeIsKept() = runTest {
        enqueue(recent)
        assertEquals(Instant.parse("2026-12-05T10:05:00Z"), repository.loadMembers().single().receivedAt)
    }

    @Test fun sharingMemberStatusComesFromTheLocationsReadInDeviceTime() = runTest {
        listedStatuses = mapOf("member" to QuickStatus("Old", null, Instant.parse("2026-12-05T11:00:00Z")))
        enqueue(
            recent.copy(statusText = "At school", statusEmoji = "🏫", statusExpiresAt = "2026-12-05T11:00:05Z"),
            serverTime = "2026-12-05T10:10:05Z",
        )
        val status = repository.loadMembers().single().quickStatus!!
        assertEquals("At school", status.text)
        assertEquals("🏫", status.emoji)
        assertEquals(Instant.parse("2026-12-05T11:00:00Z"), status.expiresAt)
    }

    @Test fun sharingMemberWithoutStatusShowsNoneEvenIfTheCachedListHadOne() = runTest {
        listedStatuses = mapOf("member" to QuickStatus("Old", null, Instant.parse("2026-12-05T11:00:00Z")))
        enqueue(recent)
        assertNull(repository.loadMembers().single().quickStatus)
    }

    @Test fun memberWhoIsNotSharingStillShowsTheirStatus() = runTest {
        val status = QuickStatus("On my way home", "🏠", Instant.parse("2026-12-05T11:00:00Z"))
        listedStatuses = mapOf("member" to status)
        enqueue()
        val pin = repository.loadMembers().single()
        assertEquals(Freshness.NOT_SHARING, pin.freshness)
        assertEquals(status, pin.quickStatus)
    }
}
