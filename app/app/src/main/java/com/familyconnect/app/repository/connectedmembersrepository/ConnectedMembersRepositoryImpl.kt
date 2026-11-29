package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.ui.home.share.ShareMember
import javax.inject.Inject

internal class ConnectedMembersRepositoryImpl @Inject constructor() : ConnectedMembersRepository {
    override suspend fun connectedMembers(): List<ShareMember> = listOf(
        ShareMember(id = "member-1", name = "Mom"),
        ShareMember(id = "member-2", name = "Dad"),
        ShareMember(id = "member-3", name = "Emily Johnson"),
        ShareMember(id = "member-4", name = "Grandma"),
        ShareMember(id = "member-5", name = "Grandpa"),
        ShareMember(id = "member-6", name = "Uncle Ben"),
        ShareMember(id = "member-7", name = "Aunt Mary"),
        ShareMember(id = "member-8", name = "Cousin Tom"),
        ShareMember(id = "member-9", name = "Michael Brown"),
        ShareMember(id = "member-10", name = "Sarah Wilson"),
        ShareMember(id = "member-11", name = "Christopher Alexander Montgomery"),
    )
}
