package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.ui.home.share.ShareMember

internal interface ConnectedMembersRepository {
    suspend fun connectedMembers(): List<ShareMember>
}
