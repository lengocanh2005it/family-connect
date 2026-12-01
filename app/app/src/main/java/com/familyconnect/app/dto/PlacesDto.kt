package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/places/presentation/dto (draft PRs #173, #174, #175). Times are ISO-8601 strings.
// Enum-like fields stay Strings: clients must tolerate new values.

object PlaceVisibility {
    /** Only the creator sees it. */
    const val PRIVATE = "PRIVATE"

    /** Every member of the family sees it. */
    const val SHARED = "SHARED"
}

object CheckinType {
    const val IN = "IN"
    const val OUT = "OUT"
}

/** `POST /v1/families/{id}/places`: a point picked or typed, no GPS needed (F08). */
@Serializable
data class CreateSavedPlaceRequest(
    /** Reused on retry: a retry returns the stored place. */
    val requestId: String,
    /** 1–60 characters, unique per creator in the family ignoring case. */
    val name: String,
    val lat: Double,
    val lon: Double,
    val visibility: String,
)

/** `PATCH /v1/families/{id}/places/{placeId}`: send only the fields to change. */
@Serializable
data class UpdateSavedPlaceRequest(
    val name: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val visibility: String? = null,
)

@Serializable
data class SavedPlaceResponse(
    val id: String,
    val familyId: String,
    /** The member who saved it; only they can edit or delete it. */
    val createdBy: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val visibility: String,
    val createdAt: String,
    val updatedAt: String,
)

/** The phone's current fix. The server uses it only to decide VERIFIED and does not store it. */
@Serializable
data class CheckinFixDto(
    val lat: Double,
    val lon: Double,
    /** Horizontal accuracy in metres. */
    val accuracy: Double,
    val capturedAt: String,
)

/** `POST /v1/families/{id}/checkins`. There is no `source` or `verification`: the server sets both (F09). */
@Serializable
data class CreateCheckinRequest(
    val requestId: String,
    val placeId: String,
    /** [CheckinType.IN] or [CheckinType.OUT]. */
    val type: String,
    /** Only when the user allowed location; left out otherwise. */
    val fix: CheckinFixDto? = null,
)

@Serializable
data class CheckinResponse(
    val id: String,
    val familyId: String,
    val userId: String,
    val placeId: String,
    val placeName: String,
    val requestId: String,
    val type: String,
    /** Always MANUAL today: never an OS-confirmed geofence event. */
    val source: String,
    /** VERIFIED or UNVERIFIED, decided by the server. */
    val verification: String,
    val createdAt: String,
)

/** `GET /v1/families/{id}/checkins`: newest first. */
@Serializable
data class CheckinPage(val items: List<CheckinResponse>, val nextCursor: String?)
