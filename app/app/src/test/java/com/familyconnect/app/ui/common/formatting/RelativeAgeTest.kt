package com.familyconnect.app.ui.common.formatting

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeAgeTest {
    private val then = Instant.parse("2026-12-11T08:00:00Z")

    private fun ageAfter(duration: Duration) = formatAge(then, then.plus(duration))

    @Test fun underAMinuteIsJustNow() {
        assertEquals(UiText(R.string.time_just_now), ageAfter(Duration.ZERO))
        assertEquals(UiText(R.string.time_just_now), ageAfter(Duration.ofSeconds(59)))
    }

    @Test fun minutesHoursAndDaysRoundDown() {
        assertEquals(UiText(R.string.time_minutes_ago, 1L), ageAfter(Duration.ofSeconds(60)))
        assertEquals(UiText(R.string.time_minutes_ago, 59L), ageAfter(Duration.ofMinutes(59).plusSeconds(59)))
        assertEquals(UiText(R.string.time_hours_ago, 1L), ageAfter(Duration.ofMinutes(60)))
        assertEquals(UiText(R.string.time_hours_ago, 23L), ageAfter(Duration.ofHours(23).plusMinutes(59)))
        assertEquals(UiText(R.string.time_days_ago, 1L), ageAfter(Duration.ofDays(1)))
        assertEquals(UiText(R.string.time_days_ago, 12L), ageAfter(Duration.ofDays(12)))
    }

    @Test fun aTimeInTheFutureNeverShowsANegativeAge() {
        assertEquals(UiText(R.string.time_just_now), formatAge(then, then.minus(Duration.ofMinutes(5))))
    }
}
