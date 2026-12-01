package com.familyconnect.app.repository.connectedmembersrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.home.share.ShareMember
import java.io.IOException
import javax.inject.Inject

/** Loads the same family the map shows (newest joined first) and every member except the caller. */
internal class ConnectedMembersRepositoryImpl @Inject constructor(
    private val api: FamilyApi,
) : ConnectedMembersRepository {
    override suspend fun connectedFamily(): ConnectedFamily {
        val me = api.me().orThrow()
        val family = api.myFamilies().orThrow().firstOrNull() ?: return ConnectedFamily(null, emptyList())
        val members = api.members(family.id).orThrow()
            .filter { it.userId != me.id }
            .map { ShareMember(id = it.userId, name = it.displayName) }
        return ConnectedFamily(family.id, members)
    }
}

private fun <T> ApiResult<T>.orThrow(): T = when (this) {
    is ApiResult.Success -> value
    is ApiResult.Failure -> throw IOException("Family load failed: $error")
}
