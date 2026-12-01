package com.familyconnect.app.repository.inviterepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.dto.CreatedInvite

internal interface InviteRepository {
    /** Joins the Family of a canonical Family Invite Token. Membership exists only after the server says so. */
    suspend fun claim(token: String): ApiResult<ClaimedFamily>

    /** The caller's active Family memberships, newest joined first. */
    suspend fun myFamilies(): ApiResult<List<ClaimedFamily>>

    /** Creates a new single-use Family Invite. Only the active Owner may do this. */
    suspend fun createInvite(familyId: String): ApiResult<CreatedInvite>
}
