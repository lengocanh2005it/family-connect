package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.ui.home.share.ShareMember
import java.io.IOException

internal data class ConnectedFamily(
    val familyId: String?,
    val members: List<ShareMember>,
    val statuses: Map<String, QuickStatus> = emptyMap(),
)

internal class FamilyGoneException : IOException("This family is no longer available")

internal interface ConnectedMembersRepository {
    suspend fun connectedFamily(refresh: Boolean = false): ConnectedFamily
    suspend fun membersOf(familyId: String): List<ShareMember>
}
