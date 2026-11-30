package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.FamilyMemberDto
import com.familyconnect.app.dto.MemberLocationDto
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Thrown when the family map cannot be loaded; the screen shows its error state. */
internal class FamilyMapLoadException(val error: ApiError) : Exception("Family map load failed: $error")

/**
 * Loads the caller's family roster and the locations the server lets the caller see.
 * Visibility and freshness are decided by the server; this class only maps them to [MemberPin]s.
 */
internal class FamilyMapRepositoryImpl @Inject constructor(
    private val api: FamilyApi,
) : FamilyMapRepository {
    override suspend fun loadMembers(): List<MemberPin> {
        // GET /v1/families is newest-joined first; there is no family picker yet, so use the first one.
        val family = api.myFamilies().orThrow().firstOrNull() ?: return emptyList()
        return coroutineScope {
            val roster = async { api.members(family.id) }
            val locations = async { api.locations(family.id) }
            val rosterResult = roster.await()
            val locationsResult = locations.await()
            // 404: the caller lost membership between the calls. Show the empty family, never stale pins.
            if (rosterResult.isNotFound() || locationsResult.isNotFound()) {
                emptyList()
            } else {
                mergeFamilyMap(rosterResult.orThrow(), locationsResult.orThrow().members)
            }
        }
    }
}

/**
 * Members with a visible share get the server's freshness; members without one are [Freshness.NOT_SHARING].
 * A pin only gets coordinates when the server sent both and sharing is not off.
 */
internal fun mergeFamilyMap(roster: List<FamilyMemberDto>, locations: List<MemberLocationDto>): List<MemberPin> {
    val bestByUser = locations.groupBy { it.userId }.mapValues { (_, shares) -> shares.minBy { it.rank() } }
    val rosterIds = roster.mapTo(HashSet()) { it.userId }
    val members = roster.map { member ->
        bestByUser[member.userId]?.toPin(member.displayName)
            ?: MemberPin(member.userId, member.displayName, freshness = Freshness.NOT_SHARING)
    }
    // A sharer missing from the roster (joined between the two calls) is still shown; the server allowed it.
    val extra = bestByUser.filterKeys { it !in rosterIds }.values.map { it.toPin(UNKNOWN_MEMBER_NAME) }
    return members + extra
}

internal fun MemberLocationDto.toPin(displayName: String): MemberPin {
    val status = freshness.toFreshness()
    val visible = status != Freshness.SHARING_OFF && lat != null && lon != null
    return MemberPin(
        userId = userId,
        displayName = displayName,
        latitude = lat.takeIf { visible },
        longitude = lon.takeIf { visible },
        accuracyMeters = accuracy?.toFloat()?.takeIf { visible },
        receivedAt = receivedAt?.toInstantOrNull()?.takeIf { status != Freshness.SHARING_OFF },
        freshness = status,
        batteryPct = batteryPct?.takeIf { status != Freshness.SHARING_OFF },
    )
}

private const val UNKNOWN_MEMBER_NAME = "Family member"

private fun String.toFreshness(): Freshness = when (this) {
    "FRESH" -> Freshness.FRESH
    "STALE" -> Freshness.STALE
    "SHARING_OFF" -> Freshness.SHARING_OFF
    // UNKNOWN, and any status a newer server adds, must never be shown as live.
    else -> Freshness.UNKNOWN
}

private fun MemberLocationDto.rank(): Int = when (freshness.toFreshness()) {
    Freshness.FRESH -> 0
    Freshness.STALE -> 1
    Freshness.UNKNOWN -> 2
    Freshness.SHARING_OFF, Freshness.NOT_SHARING -> 3
}

private fun String.toInstantOrNull(): Instant? = try {
    Instant.parse(this)
} catch (_: DateTimeParseException) {
    null
}

private fun ApiResult<*>.isNotFound(): Boolean =
    this is ApiResult.Failure && error.let { it is ApiError.Unexpected && it.status == 404 }

private fun <T> ApiResult<T>.orThrow(): T = when (this) {
    is ApiResult.Success -> value
    is ApiResult.Failure -> throw FamilyMapLoadException(error)
}
