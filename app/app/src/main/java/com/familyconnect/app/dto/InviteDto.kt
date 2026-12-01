package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// POST /v1/invites/claim (OpenAPI: ClaimFamilyInviteDto -> MyFamilyDto)
@Serializable
data class ClaimInviteRequest(val token: String)

// Also the item of GET /v1/families (OpenAPI: MyFamilyDto).
@Serializable
data class ClaimedFamily(val id: String, val name: String, val role: String)

// POST /v1/families/{id}/invites (OpenAPI: FamilyInviteDto). expiresAt is UTC ISO 8601.
@Serializable
data class CreatedInvite(val token: String, val expiresAt: String)
