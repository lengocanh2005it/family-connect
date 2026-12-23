package com.familyconnect.app.ui.home.familymap

import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
        assertTrue(pin.statusLine(now).startsWith("Updated 5 min ago"))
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
        assertEquals("just now", fresh.markerAgeLabel(received.plusSeconds(20)))
        assertEquals("3 min ago", fresh.markerAgeLabel(received.plus(Duration.ofMinutes(3))))
        assertEquals("2 h ago", fresh.markerAgeLabel(received.plus(Duration.ofMinutes(150))))
        assertNull(fresh.copy(receivedAt = null).markerAgeLabel(received))
    }

    @Test fun batteryIsLabelledAsOfTheLastUpdate() {
        assertEquals("72% at last update", fresh.copy(batteryPct = 72).batteryLabel())
        assertNull(fresh.batteryLabel())
    }

    @Test fun onlyABatteryBelowFifteenPercentShowsTheHint() {
        assertEquals("15% at last update", fresh.copy(batteryPct = 15).batteryLabel())
        assertEquals("14% at last update · Battery was low", fresh.copy(batteryPct = 14).batteryLabel())
        assertEquals("0% at last update · Battery was low", fresh.copy(batteryPct = 0).batteryLabel())
    }

    @Test fun statusLineUsesTheAgeForEveryState() {
        val now = received.plus(Duration.ofMinutes(10))
        assertEquals("Updated 10 min ago", fresh.statusLine(now))
        assertEquals(
            "Stopped sharing · last update 10 min ago",
            fresh.copy(freshness = Freshness.SHARING_OFF).statusLine(now),
        )
        assertEquals(
            "Not sharing their location with you",
            MemberPin("u2", "Lan", freshness = Freshness.NOT_SHARING).statusLine(now),
        )
    }
}
