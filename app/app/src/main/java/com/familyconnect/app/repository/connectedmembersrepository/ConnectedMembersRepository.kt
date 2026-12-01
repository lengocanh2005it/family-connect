package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.ui.home.share.ShareMember

/** The family a new share goes to ([familyId] is null when the caller has none) and its other members. */
internal data class ConnectedFamily(val familyId: String?, val members: List<ShareMember>)

internal interface ConnectedMembersRepository {
    suspend fun connectedFamily(): ConnectedFamily
}
