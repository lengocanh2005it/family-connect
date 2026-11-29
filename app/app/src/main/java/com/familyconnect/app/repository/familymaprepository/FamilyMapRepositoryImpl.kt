package com.familyconnect.app.repository.familymaprepository

import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.delay

internal class FamilyMapRepositoryImpl @Inject constructor() : FamilyMapRepository {
    override suspend fun loadMembers(): List<MemberPin> {
        delay(400)
        return SAMPLE_MEMBERS
    }

    companion object {
        private const val USER_ID_PREFIX = "00000000-0000-4000-8000-00000000000"

        val SAMPLE_MEMBERS: List<MemberPin> = listOf(
            MemberPin(
                userId = USER_ID_PREFIX + "2",
                displayName = "Mom",
                latitude = 10.788,
                longitude = 106.705,
                accuracyMeters = 12.5f,
                receivedAt = Instant.parse("2026-11-30T09:30:02Z"),
                freshness = Freshness.FRESH,
                batteryPct = 72,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "3",
                displayName = "Dad",
                latitude = 10.7625,
                longitude = 106.682,
                accuracyMeters = 150f,
                receivedAt = Instant.parse("2026-11-30T09:29:40Z"),
                freshness = Freshness.FRESH,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "4",
                displayName = "Ethan",
                latitude = 10.801,
                longitude = 106.714,
                accuracyMeters = 30f,
                receivedAt = Instant.parse("2026-11-30T09:12:00Z"),
                freshness = Freshness.STALE,
                batteryPct = 15,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "5",
                displayName = "Lily",
                latitude = 10.77,
                longitude = 106.722,
                accuracyMeters = 18f,
                receivedAt = Instant.parse("2026-11-30T09:28:15Z"),
                freshness = Freshness.FRESH,
                batteryPct = 88,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "6",
                displayName = "Grandpa Joe",
                latitude = 10.755,
                longitude = 106.701,
                accuracyMeters = 25f,
                receivedAt = Instant.parse("2026-11-30T09:27:30Z"),
                freshness = Freshness.FRESH,
                batteryPct = 54,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "7",
                displayName = "Mia",
                freshness = Freshness.UNKNOWN,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "8",
                displayName = "Grandma Rose",
                latitude = 10.775,
                longitude = 106.704,
                accuracyMeters = 20f,
                receivedAt = Instant.parse("2026-11-30T08:50:00Z"),
                freshness = Freshness.SHARING_OFF,
                batteryPct = 40,
            ),
            MemberPin(
                userId = USER_ID_PREFIX + "9",
                displayName = "Uncle Sam",
                freshness = Freshness.NOT_SHARING,
            ),
        )
    }
}
