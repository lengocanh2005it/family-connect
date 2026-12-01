package com.familyconnect.app.ui.home.share

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionTimeTextTest {
    private val now = Instant.parse("2026-11-28T10:00:00Z")

    @Test fun roundsTheTimeLeftUpToWholeMinutes() {
        assertEquals("15 min left", timeLeftText(now.plusSeconds(15 * 60), now))
        assertEquals("15 min left", timeLeftText(now.plusSeconds(14 * 60 + 1), now))
        assertEquals("1 h left", timeLeftText(now.plusSeconds(60 * 60), now))
        assertEquals("1 min left", timeLeftText(now.plusSeconds(60), now))
    }

    @Test fun theLastMinuteAndExpiryAreSpelledOut() {
        assertEquals("Less than a minute left", timeLeftText(now.plusSeconds(59), now))
        assertEquals("Ending now", timeLeftText(now, now))
        assertEquals("Ending now", timeLeftText(now.minusSeconds(5), now))
    }

    @Test fun pausedTextNamesTheGapAndNeverPromisesBackgroundUpdates() {
        assertEquals(
            "Location updates paused for 4 min while FamilyConnect was in the background. Sending again now.",
            pausedText(Duration.ofMinutes(4).plusSeconds(40)),
        )
        assertEquals("under a minute", durationText(Duration.ofSeconds(45)))
        assertEquals("1 h 5 min", durationText(Duration.ofMinutes(65)))
    }
}
