package com.familyconnect.app.ui.common.formatting

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeAgeTest {
    private val then = Instant.parse("2026-12-11T08:00:00Z")

    private fun ageAfter(duration: Duration) = formatAge(then, then.plus(duration))

    @Test fun underAMinuteIsJustNow() {
        assertEquals("just now", ageAfter(Duration.ZERO))
        assertEquals("just now", ageAfter(Duration.ofSeconds(59)))
    }

    @Test fun minutesHoursAndDaysRoundDown() {
        assertEquals("1 min ago", ageAfter(Duration.ofSeconds(60)))
        assertEquals("59 min ago", ageAfter(Duration.ofMinutes(59).plusSeconds(59)))
        assertEquals("1 h ago", ageAfter(Duration.ofMinutes(60)))
        assertEquals("23 h ago", ageAfter(Duration.ofHours(23).plusMinutes(59)))
        assertEquals("1 d ago", ageAfter(Duration.ofDays(1)))
        assertEquals("12 d ago", ageAfter(Duration.ofDays(12)))
    }

    @Test fun aTimeInTheFutureNeverShowsANegativeAge() {
        assertEquals("just now", formatAge(then, then.minus(Duration.ofMinutes(5))))
    }
}
