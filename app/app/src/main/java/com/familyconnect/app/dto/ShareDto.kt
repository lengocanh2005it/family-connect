package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

/**
 * `POST /v1/shares` body (`CreateShareDto`). Omit [recipients] to share with the whole family.
 * A retry must resend the same body with the same [commandId]; a changed body gets `409 COMMAND_ID_CONFLICT`.
 */
@Serializable
data class CreateShareRequest(
    val familyId: String,
    val expiry: String,
    val commandId: String,
    val recipients: List<String>? = null,
)

/** `ShareResponseDto`. `state` is `ACTIVE`, `STOPPED` or `EXPIRED`; `visibilityMode` is `FAMILY` or `RECIPIENTS`. */
@Serializable
data class ShareDto(
    val id: String,
    val familyId: String,
    val ownerUserId: String,
    val state: String,
    val visibilityMode: String,
    val startedAt: String,
    val expiresAt: String,
    val revokedAt: String? = null,
    val recipients: List<String>? = null,
)

/** `GET /v1/shares?owner=me&active=true` (`ShareListResponseDto`): the caller's running shares, newest first. */
@Serializable
data class ShareListDto(val shares: List<ShareDto>)

/** `PUT /v1/shares/{id}/location` body (`PublishLocationDto`). [seq] grows within one share. */
@Serializable
data class PublishLocationRequest(
    val sampleId: String,
    val lat: Double,
    val lon: Double,
    val accuracy: Double,
    val capturedAt: String,
    val seq: Int,
    val batteryPct: Int? = null,
)
