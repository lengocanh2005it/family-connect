package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

/**
 * `GET /v1/me` (`OwnProfileDto`). The map only needs `id` to mark the signed-in user.
 * PR #130 adds the same shape as `OwnProfileResponse` for chat; merge the two once both land.
 */
@Serializable
data class OwnProfileDto(val id: String, val email: String, val displayName: String)

/** `GET /v1/families` item (`MyFamilyDto`). `role` is `OWNER` or `MEMBER`. */
@Serializable
data class MyFamilyDto(val id: String, val name: String, val role: String)

/** `GET /v1/families/{id}/members` item (`FamilyMemberDto`). */
@Serializable
data class FamilyMemberDto(val userId: String, val displayName: String, val role: String)

/** `GET /v1/families/{id}/locations` (`FamilyLocationsResponseDto`). */
@Serializable
data class FamilyLocationsResponse(val familyId: String, val members: List<MemberLocationDto>)

/**
 * `MemberLocationDto`. Location fields are null when no sample was received yet or sharing is off.
 * `freshness` is `FRESH`, `STALE`, `UNKNOWN` or `SHARING_OFF`, computed by the server.
 */
@Serializable
data class MemberLocationDto(
    val userId: String,
    val shareId: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracy: Double? = null,
    val capturedAt: String? = null,
    val receivedAt: String? = null,
    val freshness: String,
    val accuracyLow: Boolean,
    val batteryPct: Int? = null,
)
