package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.api.location.FamilyLocationsService
import com.familyconnect.app.api.location.MemberLocationDto
import com.familyconnect.app.core.cache.isNotFound
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import com.familyconnect.app.repository.connectedmembersrepository.FamilyGoneException
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Retrofit

internal class FamilyMapRepositoryImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
    private val connectedMembers: ConnectedMembersRepository,
    private val clock: Clock,
) : FamilyMapRepository {
    private val service = retrofit.create(FamilyLocationsService::class.java)

    override suspend fun loadMembers(): List<MemberPin> = try {
        loadMembers(refreshFamily = false)
    } catch (_: FamilyGoneException) {
        loadMembers(refreshFamily = true)
    }

    private suspend fun loadMembers(refreshFamily: Boolean): List<MemberPin> {
        val family = connectedMembers.connectedFamily(refreshFamily)
        val familyId = family.familyId ?: return emptyList()
        val response = when (val result = json.apiCall { service.locations(familyId) }) {
            is ApiResult.Success -> result.value
            is ApiResult.Failure ->
                throw if (result.isNotFound) FamilyGoneException() else IOException("Couldn't load family locations: ${result.error}")
        }
        val skew = response.serverTime?.parseInstant()?.let { Duration.between(it, clock.instant()) } ?: Duration.ZERO
        val byUser = response.members.groupBy { it.userId }
        return family.members.map { member ->
            byUser[member.id]?.let { entries -> pickPin(entries.map { it.toPin(member.name, skew) }) }
                ?: MemberPin(
                    userId = member.id,
                    displayName = member.name,
                    freshness = Freshness.NOT_SHARING,
                    quickStatus = family.statuses[member.id],
                )
        }
    }

    private fun pickPin(pins: List<MemberPin>): MemberPin =
        pins.filter { it.showsOnMap }.maxByOrNull { it.receivedAt ?: Instant.MIN }
            ?: pins.firstOrNull { it.freshness != Freshness.SHARING_OFF }
            ?: pins.first()

    private fun MemberLocationDto.toPin(displayName: String, skew: Duration) = MemberPin(
        userId = userId,
        displayName = displayName,
        latitude = lat,
        longitude = lon,
        accuracyMeters = accuracy?.toFloat(),
        receivedAt = receivedAt?.parseInstant()?.plus(skew),
        freshness = Freshness.entries.firstOrNull { it.name == freshness } ?: Freshness.UNKNOWN,
        batteryPct = batteryPct,
        accuracyLowFlag = accuracyLow,
        quickStatus = QuickStatus.from(statusText, statusEmoji, statusExpiresAt)
            ?.let { it.copy(expiresAt = it.expiresAt.plus(skew)) },
    )

    private fun String.parseInstant(): Instant? = runCatching { Instant.parse(this) }.getOrNull()
}
