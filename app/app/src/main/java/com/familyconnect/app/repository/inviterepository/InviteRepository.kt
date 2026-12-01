package com.familyconnect.app.repository.inviterepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ClaimedFamily

internal interface InviteRepository {
    /** Joins the Family of a canonical Family Invite Token. Membership exists only after the server says so. */
    suspend fun claim(token: String): ApiResult<ClaimedFamily>
}
