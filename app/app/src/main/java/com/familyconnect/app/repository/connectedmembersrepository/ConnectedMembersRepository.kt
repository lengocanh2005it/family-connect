package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.ui.home.share.ShareMember

internal data class ConnectedFamily(val familyId: String?, val members: List<ShareMember>)

internal interface ConnectedMembersRepository {
    suspend fun connectedFamily(): ConnectedFamily
    suspend fun membersOf(familyId: String): List<ShareMember>
}
