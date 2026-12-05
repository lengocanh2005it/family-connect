package com.familyconnect.app.ui.home.familymap

import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Instant

internal val PreviewMembers: List<MemberPin> = listOf(
    MemberPin(
        userId = "preview-2",
        displayName = "Mom",
        latitude = 10.788,
        longitude = 106.705,
        accuracyMeters = 12.5f,
        receivedAt = Instant.parse("2026-11-30T09:30:02Z"),
        freshness = Freshness.FRESH,
        batteryPct = 72,
    ),
    MemberPin(
        userId = "preview-3",
        displayName = "Dad",
        latitude = 10.7625,
        longitude = 106.682,
        accuracyMeters = 150f,
        receivedAt = Instant.parse("2026-11-30T09:29:40Z"),
        freshness = Freshness.FRESH,
    ),
    MemberPin(
        userId = "preview-4",
        displayName = "Ethan",
        latitude = 10.801,
        longitude = 106.714,
        accuracyMeters = 30f,
        receivedAt = Instant.parse("2026-11-30T09:12:00Z"),
        freshness = Freshness.STALE,
        batteryPct = 15,
    ),
    MemberPin(userId = "preview-7", displayName = "Mia", freshness = Freshness.UNKNOWN),
    MemberPin(userId = "preview-8", displayName = "Grandma Rose", freshness = Freshness.SHARING_OFF),
    MemberPin(userId = "preview-9", displayName = "Uncle Sam", freshness = Freshness.NOT_SHARING),
)
