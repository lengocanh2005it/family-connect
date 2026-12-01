package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateFamilyRequest
import com.familyconnect.app.dto.FamilyDto
import com.familyconnect.app.dto.FamilyLocationsResponse
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MemberLocationDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.TransferOwnershipRequest
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FamilyMapRepositoryImplTest {
    private val api = FakeFamilyApi()
    private val repository = FamilyMapRepositoryImpl(api)

    @Test fun mapsServerFreshnessAndPositionForEachRosterMember() = runTest {
        api.locations = ok(
            location(ANNA, "FRESH", lat = 10.78, lon = 106.70, accuracy = 12.5, receivedAt = "2026-12-01T09:30:02Z", battery = 72),
            location(BINH, "STALE", lat = 10.76, lon = 106.68, accuracy = 150.0, receivedAt = "2026-12-01T09:10:00Z"),
        )

        val members = repository.loadMembers()

        assertEquals(listOf(ANNA, BINH, CHI), members.map { it.userId })
        assertEquals(
            MemberPin(
                ANNA, "Anna", 10.78, 106.70, 12.5f, Instant.parse("2026-12-01T09:30:02Z"), Freshness.FRESH, 72, isSelf = true,
                capturedAt = Instant.parse("2026-12-01T09:30:02Z"),
            ),
            members[0],
        )
        assertEquals(Freshness.STALE, members[1].freshness)
        assertTrue(members[1].showsOnMap)
        assertTrue(members[1].isLowAccuracy)
        assertEquals(MemberPin(CHI, "Chi", freshness = Freshness.NOT_SHARING), members[2])
        assertEquals("family-1", api.requestedFamilyId)
    }

    @Test fun sharingOffOrNoSampleNeverGetsAMarker() = runTest {
        api.locations = ok(
            // A defensive case: even if the server sent coordinates with SHARING_OFF, the app drops them.
            location(ANNA, "SHARING_OFF", lat = 10.78, lon = 106.70, accuracy = 10.0, receivedAt = "2026-12-01T09:00:00Z", battery = 50),
            location(BINH, "UNKNOWN"),
        )

        val (anna, binh) = repository.loadMembers()

        assertEquals(MemberPin(ANNA, "Anna", freshness = Freshness.SHARING_OFF, isSelf = true), anna)
        assertFalse(anna.showsOnMap)
        assertEquals(MemberPin(BINH, "Binh", freshness = Freshness.UNKNOWN), binh)
        assertFalse(binh.showsOnMap)
    }

    @Test fun lowAccuracyComesOnlyFromTheServerFlag() = runTest {
        api.locations = ok(
            location(ANNA, "FRESH", lat = 1.0, lon = 2.0, accuracy = 150.0, accuracyLow = false),
            location(BINH, "FRESH", lat = 1.0, lon = 2.0, accuracy = 50.0, accuracyLow = true),
            location(CHI, "SHARING_OFF", accuracy = 500.0, accuracyLow = true),
        )

        val (anna, binh, chi) = repository.loadMembers()

        assertFalse(anna.isLowAccuracy)
        assertTrue(binh.isLowAccuracy)
        assertFalse(chi.isLowAccuracy)
    }

    @Test fun signedInUserIsMarkedYouAndListedFirst() = runTest {
        api.me = ApiResult.Success(OwnProfileDto(CHI, "chi@example.test", "Chi"))

        val members = repository.loadMembers()

        assertEquals(listOf(CHI, ANNA, BINH), members.map { it.userId })
        assertTrue(members[0].isSelf)
        assertEquals("You", members[0].label)
        assertEquals("Chi", members[0].displayName)
        assertEquals(listOf("Anna", "Binh"), members.drop(1).map { it.label })
        assertFalse(members.drop(1).any { it.isSelf })
    }

    @Test fun profileFailureThrows() = runTest {
        api.me = ApiResult.Failure(ApiError.Network)
        try {
            repository.loadMembers()
            fail("expected FamilyMapLoadException")
        } catch (error: FamilyMapLoadException) {
            assertEquals(ApiError.Network, error.error)
        }
    }

    @Test fun unknownFreshnessFromANewerServerIsNeverLive() = runTest {
        api.locations = ok(location(ANNA, "PERMISSION_UNAVAILABLE", lat = 1.0, lon = 2.0, receivedAt = "2026-12-01T09:30:02Z"))

        assertEquals(Freshness.UNKNOWN, repository.loadMembers().first().freshness)
    }

    @Test fun prefersTheFreshestShareWhenAMemberHasSeveral() = runTest {
        api.locations = ok(location(ANNA, "SHARING_OFF"), location(ANNA, "FRESH", lat = 1.0, lon = 2.0))

        assertEquals(Freshness.FRESH, repository.loadMembers().first().freshness)
    }

    @Test fun lostMembershipShowsEmptyFamily() = runTest {
        api.locations = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        assertEquals(emptyList<MemberPin>(), repository.loadMembers())

        api.locations = ok()
        api.members = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        assertEquals(emptyList<MemberPin>(), repository.loadMembers())
    }

    @Test fun noFamilyShowsEmptyFamilyWithoutFurtherCalls() = runTest {
        api.families = ApiResult.Success(emptyList())

        assertEquals(emptyList<MemberPin>(), repository.loadMembers())
        assertNull(api.requestedFamilyId)
    }

    @Test fun otherFailuresThrowSoTheScreenShowsAnError() = runTest {
        api.locations = ApiResult.Failure(ApiError.Network)
        try {
            repository.loadMembers()
            fail("expected FamilyMapLoadException")
        } catch (error: FamilyMapLoadException) {
            assertEquals(ApiError.Network, error.error)
        }
    }

    private fun ok(vararg members: MemberLocationDto): ApiResult<FamilyLocationsResponse> =
        ApiResult.Success(FamilyLocationsResponse("family-1", members.toList()))

    private fun location(
        userId: String,
        freshness: String,
        lat: Double? = null,
        lon: Double? = null,
        accuracy: Double? = null,
        receivedAt: String? = null,
        battery: Int? = null,
        accuracyLow: Boolean = (accuracy ?: 0.0) > 100,
    ) = MemberLocationDto(
        userId = userId,
        shareId = "share-$userId",
        lat = lat,
        lon = lon,
        accuracy = accuracy,
        capturedAt = receivedAt,
        receivedAt = receivedAt,
        freshness = freshness,
        accuracyLow = accuracyLow,
        batteryPct = battery,
    )

    private class FakeFamilyApi : FamilyApi {
        var me: ApiResult<OwnProfileDto> = ApiResult.Success(OwnProfileDto(ANNA, "anna@example.test", "Anna"))
        var families: ApiResult<List<MyFamilyDto>> =
            ApiResult.Success(listOf(MyFamilyDto("family-1", "Nguyen", "MEMBER"), MyFamilyDto("family-2", "Old", "OWNER")))
        var members: ApiResult<List<FamilyMemberDto>> = ApiResult.Success(
            listOf(FamilyMemberDto(ANNA, "Anna", "OWNER"), FamilyMemberDto(BINH, "Binh", "MEMBER"), FamilyMemberDto(CHI, "Chi", "MEMBER")),
        )
        var locations: ApiResult<FamilyLocationsResponse> = ApiResult.Success(FamilyLocationsResponse("family-1", emptyList()))
        var requestedFamilyId: String? = null

        override suspend fun me() = me
        override suspend fun createFamily(request: CreateFamilyRequest): ApiResult<FamilyDto> = error("Not used here")
        override suspend fun myFamilies() = families
        override suspend fun members(familyId: String) = members.also { requestedFamilyId = familyId }
        override suspend fun locations(familyId: String) = locations.also { requestedFamilyId = familyId }
        override suspend fun leave(familyId: String): ApiResult<Unit> = error("Not used here")
        override suspend fun transferOwnership(familyId: String, request: TransferOwnershipRequest): ApiResult<Unit> = error("Not used here")
        override suspend fun removeMember(familyId: String, userId: String): ApiResult<Unit> = error("Not used here")
    }

    private companion object {
        const val ANNA = "00000000-0000-4000-8000-000000000001"
        const val BINH = "00000000-0000-4000-8000-000000000002"
        const val CHI = "00000000-0000-4000-8000-000000000003"
    }
}
