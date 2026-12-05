package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.api.location.FamilyLocationsService
import com.familyconnect.app.api.location.MemberLocationDto
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import kotlinx.serialization.json.Json
import retrofit2.Retrofit

internal class FamilyMapRepositoryImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
    private val connectedMembers: ConnectedMembersRepository,
) : FamilyMapRepository {
    private val service = retrofit.create(FamilyLocationsService::class.java)

    override suspend fun loadMembers(): List<MemberPin> {
        val family = connectedMembers.connectedFamily()
        val familyId = family.familyId ?: return emptyList()
        val locations = when (val result = json.apiCall { service.locations(familyId) }) {
            is ApiResult.Success -> result.value.members
            is ApiResult.Failure -> throw IOException("Couldn't load family locations: ${result.error}")
        }
        val byUser = locations.groupBy { it.userId }
        return family.members.map { member ->
            byUser[member.id]?.let { entries -> pickPin(entries.map { it.toPin(member.name) }) }
                ?: MemberPin(userId = member.id, displayName = member.name, freshness = Freshness.NOT_SHARING)
        }
    }

    private fun pickPin(pins: List<MemberPin>): MemberPin =
        pins.filter { it.showsOnMap }.maxByOrNull { it.receivedAt ?: Instant.MIN }
            ?: pins.firstOrNull { it.freshness != Freshness.SHARING_OFF }
            ?: pins.first()

    private fun MemberLocationDto.toPin(displayName: String) = MemberPin(
        userId = userId,
        displayName = displayName,
        latitude = lat,
        longitude = lon,
        accuracyMeters = accuracy?.toFloat(),
        receivedAt = receivedAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
        freshness = Freshness.entries.firstOrNull { it.name == freshness } ?: Freshness.UNKNOWN,
        batteryPct = batteryPct,
    )
}
