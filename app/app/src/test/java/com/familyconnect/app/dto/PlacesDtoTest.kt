package com.familyconnect.app.dto

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The places and check-in DTOs against sample responses of #173–#175 and the request bodies they validate. */
class PlacesDtoTest {
    private val json = Fixtures.json

    @Test fun `the places list decodes shared and private places`() {
        val places = Fixtures.decode("places-list", ListSerializer(SavedPlaceResponse.serializer()))
        assertEquals(listOf(PlaceVisibility.SHARED, PlaceVisibility.PRIVATE), places.map { it.visibility })
    }

    @Test fun `a check-in decodes with the labels the server decided`() {
        val checkin = Fixtures.decode("checkin-create", CheckinResponse.serializer())
        assertEquals("MANUAL", checkin.source)
        assertEquals("UNVERIFIED", checkin.verification)
    }

    @Test fun `a timeline page decodes with its cursor`() {
        val page = Fixtures.decode("checkins-page", CheckinPage.serializer())
        assertEquals(CheckinType.OUT, page.items.single().type)
        assertEquals("eyJjIjoiMjAyNi0xMi0wMVQxMDowMDowMC4wMDBaIiwiaSI6IjlmMGEifQ", page.nextCursor)
    }

    @Test fun `a check-in without a fix sends no fix, source or verification`() {
        val body = json.encodeToJsonElement(CreateCheckinRequest.serializer(), CreateCheckinRequest("r1", "p1", CheckinType.IN)).jsonObject
        assertEquals(setOf("requestId", "placeId", "type"), body.keys)
    }

    @Test fun `a check-in with a fix sends the four fix fields`() {
        val fix = CheckinFixDto(10.76, 106.66, 12.0, "2026-12-01T09:00:00Z")
        assertEquals(
            """{"requestId":"r1","placeId":"p1","type":"IN","fix":{"lat":10.76,"lon":106.66,"accuracy":12.0,"capturedAt":"2026-12-01T09:00:00Z"}}""",
            json.encodeToString(CreateCheckinRequest.serializer(), CreateCheckinRequest("r1", "p1", CheckinType.IN, fix)),
        )
    }

    @Test fun `place requests carry only the contract fields`() {
        assertEquals(
            """{"requestId":"r1","name":"Home","lat":10.5,"lon":106.7,"visibility":"PRIVATE"}""",
            json.encodeToString(CreateSavedPlaceRequest.serializer(), CreateSavedPlaceRequest("r1", "Home", 10.5, 106.7, PlaceVisibility.PRIVATE)),
        )
        assertEquals("""{"name":"Gym"}""", json.encodeToString(UpdateSavedPlaceRequest.serializer(), UpdateSavedPlaceRequest(name = "Gym")))
    }
}
