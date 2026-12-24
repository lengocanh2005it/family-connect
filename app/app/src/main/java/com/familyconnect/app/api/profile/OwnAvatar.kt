package com.familyconnect.app.api.profile

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * [version] is null when the Profile has no picture. Not a data class: every saved value counts as a
 * new one, so a removal is noticed also when no picture was known before.
 */
internal class OwnPicture(val userId: String, val version: String?)

/** These picture versions with the own one replaced by [own], which is asked from the server more often. */
internal fun Map<String, String>.withOwnPicture(own: OwnPicture?, myUserId: String?): Map<String, String> = when {
    own == null || own.userId != myUserId -> this
    own.version == null -> this - own.userId
    else -> this + (own.userId to own.version)
}

/** The own picture version. The member cache has none for a Profile that is in no Family. */
@Singleton
internal class OwnAvatar @Inject constructor(private val profiles: ProfileService, private val json: Json) {
    private val _current = MutableStateFlow<OwnPicture?>(null)
    val current = _current.asStateFlow()

    fun set(userId: String, version: String?) {
        _current.value = OwnPicture(userId, version)
    }

    suspend fun refresh() {
        val before = _current.value
        val profile = (json.apiCall { profiles.me() } as? ApiResult.Success)?.value ?: return
        // A picture saved or removed in the meantime is newer than this answer.
        _current.compareAndSet(before, OwnPicture(profile.id, profile.avatarVersion))
    }
}
