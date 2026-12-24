package com.familyconnect.app.ui.home.familymap

import com.familyconnect.app.R
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.ui.common.model.UiText
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MemberFreshnessTest {
    private val received = Instant.parse("2026-12-11T08:00:00Z")
    private val fresh = MemberPin(
        userId = "u1",
        displayName = "Mai",
        latitude = 10.0,
        longitude = 106.0,
        receivedAt = received,
        freshness = Freshness.FRESH,
    )

    @Test fun aFreshPinStaysLiveInsideTheServerWindow() {
        assertEquals(Freshness.FRESH, fresh.freshnessAt(received.plus(MemberPin.FRESH_WINDOW)))
    }

    @Test fun aFreshPinTurnsStaleOnceOlderThanTheWindow() {
        val later = received.plus(MemberPin.FRESH_WINDOW).plusSeconds(1)
        assertEquals(Freshness.STALE, fresh.freshnessAt(later))
        assertEquals(Freshness.STALE, fresh.at(later).freshness)
    }

    @Test fun anOfflinePinKeptForFiveMinutesIsNeverLive() {
        val pin = fresh.at(received.plus(Duration.ofMinutes(5)))
        assertEquals(Freshness.STALE, pin.freshness)
        val now = received.plus(Duration.ofMinutes(5))
        assertEquals(
            UiText(R.string.updated_with_age, UiText(R.string.time_minutes_ago, 5L)),
            pin.statusLine(now),
        )
    }

    @Test fun aPhoneClockBehindTheServerNeverUpgradesAStalePin() {
        val stale = fresh.copy(freshness = Freshness.STALE)
        assertEquals(Freshness.STALE, stale.freshnessAt(received.minus(Duration.ofHours(1))))
    }

    @Test fun otherStatesAreLeftAsTheServerSaid() {
        val later = received.plus(Duration.ofDays(2))
        listOf(Freshness.UNKNOWN, Freshness.SHARING_OFF, Freshness.NOT_SHARING).forEach {
            assertEquals(it, fresh.copy(freshness = it).freshnessAt(later))
        }
    }

    @Test fun aFreshPinWithoutReceiveTimeIsLeftAsIs() {
        val pin = fresh.copy(receivedAt = null)
        assertEquals(Freshness.FRESH, pin.freshnessAt(received.plus(Duration.ofHours(3))))
    }

    @Test fun reEvaluatingAnUnchangedPinKeepsTheSameInstance() {
        assertSame(fresh, fresh.at(received.plusSeconds(30)))
    }

    @Test fun markerAgeLabelCountsFromTheLastUpdate() {
        assertEquals(UiText(R.string.time_just_now), fresh.markerAgeLabel(received.plusSeconds(20)))
        assertEquals(UiText(R.string.time_minutes_ago, 3L), fresh.markerAgeLabel(received.plus(Duration.ofMinutes(3))))
        assertEquals(UiText(R.string.time_hours_ago, 2L), fresh.markerAgeLabel(received.plus(Duration.ofMinutes(150))))
        assertNull(fresh.copy(receivedAt = null).markerAgeLabel(received))
    }

    @Test fun batteryIsLabelledAsOfTheLastUpdate() {
        assertEquals(UiText(R.string.battery_at_update, 72), fresh.copy(batteryPct = 72).batteryLabel())
        assertNull(fresh.batteryLabel())
    }

    @Test fun onlyABatteryBelowFifteenPercentShowsTheHint() {
        assertEquals(UiText(R.string.battery_at_update, 15), fresh.copy(batteryPct = 15).batteryLabel())
        assertEquals(
            UiText(R.string.battery_low_at_update, 14),
            fresh.copy(batteryPct = 14).batteryLabel(),
        )
        assertEquals(
            UiText(R.string.battery_low_at_update, 0),
            fresh.copy(batteryPct = 0).batteryLabel(),
        )
    }

    @Test fun statusLineUsesTheAgeForEveryState() {
        val now = received.plus(Duration.ofMinutes(10))
        assertEquals(
            UiText(R.string.updated_with_age, UiText(R.string.time_minutes_ago, 10L)),
            fresh.statusLine(now),
        )
        assertEquals(
            UiText(R.string.stopped_sharing_with_update, UiText(R.string.time_minutes_ago, 10L)),
            fresh.copy(freshness = Freshness.SHARING_OFF).statusLine(now),
        )
        assertEquals(
            UiText(R.string.not_sharing_location),
            MemberPin("u2", "Lan", freshness = Freshness.NOT_SHARING).statusLine(now),
        )
    }
}
