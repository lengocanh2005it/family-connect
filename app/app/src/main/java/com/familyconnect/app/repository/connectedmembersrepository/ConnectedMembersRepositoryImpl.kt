package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.ui.home.share.ShareMember
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json

internal class ConnectedMembersRepositoryImpl @Inject constructor(
    private val families: FamilyRepository,
    private val profiles: ProfileService,
    private val json: Json,
) : ConnectedMembersRepository {
<<<<<<< HEAD
    override suspend fun connectedFamily(): ConnectedFamily = coroutineScope {
        val familyId = families.list().orThrow().singleOrNull()?.id ?: return@coroutineScope ConnectedFamily(null, emptyList())
=======
    override suspend fun connectedFamily(): ConnectedFamily {
        val familyId = families.list().orThrow().singleOrNull()?.id ?: return ConnectedFamily(null, emptyList())
        return ConnectedFamily(familyId = familyId, members = membersOf(familyId))
    }

    override suspend fun membersOf(familyId: String): List<ShareMember> = coroutineScope {
>>>>>>> origin/main
        val members = async { families.members(familyId).orThrow() }
        val me = async { json.apiCall { profiles.me() }.orThrow() }
        val myId = me.await().id
        members.await().filter { it.userId != myId }.map { ShareMember(id = it.userId, name = it.displayName) }
    }

    private fun <T> ApiResult<T>.orThrow(): T = when (this) {
        is ApiResult.Success -> value
        is ApiResult.Failure -> throw IOException("Couldn't load family: $error")
    }
}
