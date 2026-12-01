package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// Mirrors api/src/modules/privacy/presentation/dto/privacy.dto.ts (draft PR for W3-N1). Times are ISO-8601 strings.

/** `GET /v1/me/privacy` (`MyPrivacyDto`): my active shares, newest first. */
@Serializable
data class MyPrivacyDto(val shares: List<MyActiveShareDto>)

/** `MyActiveShareDto`. `visibilityMode` is `FAMILY` or `RECIPIENTS`. */
@Serializable
data class MyActiveShareDto(
    val shareId: String,
    val familyId: String,
    val familyName: String,
    val visibilityMode: String,
    val startedAt: String,
    val expiresAt: String,
    /** Active members who can see this share now. */
    val viewers: List<PrivacyViewerDto>,
)

@Serializable
data class PrivacyViewerDto(val userId: String, val displayName: String)

/** `POST /v1/me/deletion-requests` body (`CreateDeletionRequestDto`). */
@Serializable
data class CreateDeletionRequest(val reason: String? = null)

/** `DeletionRequestDto`. `status` is `PENDING` until the team processes it by hand. */
@Serializable
data class DeletionRequestDto(val id: String, val status: String, val createdAt: String)

/** `PATCH /v1/me` body (`UpdateOwnProfileDto`). */
@Serializable
data class UpdateOwnProfileRequest(val displayName: String)
