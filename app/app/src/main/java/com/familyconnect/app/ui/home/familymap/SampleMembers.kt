package com.familyconnect.app.ui.home.familymap

import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Instant

private const val USER_ID_PREFIX = "00000000-0000-4000-8000-00000000000"

/** Synthetic members for `@Preview` only. The app loads real members from the API. */
internal val PreviewMembers: List<MemberPin> = listOf(
    MemberPin(
        userId = USER_ID_PREFIX + "1",
        displayName = "Bao",
        latitude = 10.776,
        longitude = 106.700,
        accuracyMeters = 8f,
        receivedAt = Instant.parse("2026-11-30T09:30:10Z"),
        freshness = Freshness.FRESH,
        isSelf = true,
    ),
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
        isLowAccuracy = true,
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
        userId = USER_ID_PREFIX + "7",
        displayName = "Mia",
        freshness = Freshness.UNKNOWN,
    ),
    MemberPin(
        userId = USER_ID_PREFIX + "8",
        displayName = "Grandma Rose",
        freshness = Freshness.SHARING_OFF,
    ),
    MemberPin(
        userId = USER_ID_PREFIX + "9",
        displayName = "Uncle Sam",
        freshness = Freshness.NOT_SHARING,
    ),
)
