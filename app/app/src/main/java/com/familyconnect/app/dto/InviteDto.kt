package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

// POST /v1/invites/claim (OpenAPI: ClaimFamilyInviteDto -> MyFamilyDto)
@Serializable
data class ClaimInviteRequest(val token: String)

@Serializable
data class ClaimedFamily(val id: String, val name: String, val role: String)
