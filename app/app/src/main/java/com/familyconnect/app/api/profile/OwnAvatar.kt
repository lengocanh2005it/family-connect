package com.familyconnect.app.api.profile

import com.familyconnect.app.core.cache.MemberAvatar
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** The own picture version. The member cache has none for a Profile that is in no Family. */
@Singleton
internal class OwnAvatar @Inject constructor(private val profiles: ProfileService, private val json: Json) {
    private val _current = MutableStateFlow<MemberAvatar?>(null)
    val current = _current.asStateFlow()

    fun set(userId: String, version: String?) {
        _current.value = version?.let { MemberAvatar(userId, it) }
    }

    suspend fun refresh() {
        val before = _current.value
        val profile = (json.apiCall { profiles.me() } as? ApiResult.Success)?.value ?: return
        // A picture saved in the meantime is newer than this answer.
        _current.compareAndSet(before, profile.avatarVersion?.let { MemberAvatar(profile.id, it) })
    }
}
