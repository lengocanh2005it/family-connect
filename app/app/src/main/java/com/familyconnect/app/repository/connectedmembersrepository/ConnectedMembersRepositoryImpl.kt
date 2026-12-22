package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.cache.isNotFound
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
    override suspend fun connectedFamily(refresh: Boolean): ConnectedFamily {
        val familyId = families.list(networkOnly = refresh).orThrow().singleOrNull()?.id ?: return ConnectedFamily(null, emptyList())
        val others = othersIn(familyId)
        return ConnectedFamily(
            familyId = familyId,
            members = others.map { it.toShareMember() },
            statuses = others.mapNotNull { member -> member.quickStatus?.let { member.userId to it } }.toMap(),
        )
    }

    override suspend fun membersOf(familyId: String): List<ShareMember> = othersIn(familyId).map { it.toShareMember() }

    private suspend fun othersIn(familyId: String): List<FamilyMember> = coroutineScope {
        val members = async { families.members(familyId).orThrow() }
        val me = async { json.apiCall { profiles.me() }.orThrow() }
        val myId = me.await().id
        members.await().filter { it.userId != myId }
    }

    private fun FamilyMember.toShareMember() = ShareMember(id = userId, name = displayName)

    private fun <T> ApiResult<T>.orThrow(): T = when (this) {
        is ApiResult.Success -> value
        is ApiResult.Failure ->
            throw if (isNotFound) FamilyGoneException() else IOException("Couldn't load family: $error")
    }
}
