package com.familyconnect.app.ui.status

import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class UntilLabelTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-12T10:00:00Z")

    @Test fun laterTodayShowsTheTime() {
        assertEquals(
            UiText(R.string.status_until_time, "6:07 PM"),
            untilLabel(Instant.parse("2026-12-12T11:07:00Z"), now, zone, Locale.US, is24Hour = false),
        )
    }

    @Test fun endOfDayReadsAsMidnightDespiteServerSkew() {
        assertEquals(
            UiText(R.string.status_until_midnight),
            untilLabel(Instant.parse("2026-12-12T17:00:00.647Z"), now, zone, Locale.US, is24Hour = false),
        )
        assertEquals(
            UiText(R.string.status_until_midnight),
            untilLabel(Instant.parse("2026-12-12T16:59:58Z"), now, zone, Locale.US, is24Hour = false),
        )
    }

    @Test fun crossingMidnightSaysTomorrow() {
        assertEquals(
            UiText(R.string.status_until_tomorrow, "1:30 AM"),
            untilLabel(Instant.parse("2026-12-12T18:30:00Z"), now, zone, Locale.US, is24Hour = false),
        )
    }

    @Test fun appLanguageDoesNotChangeTheChosenTwelveOrTwentyFourHourStyle() {
        assertEquals(
            UiText(R.string.status_until_time, "18:07"),
            untilLabel(Instant.parse("2026-12-12T11:07:00Z"), now, zone, Locale.US, is24Hour = true),
        )
        assertEquals(
            UiText(R.string.status_until_time, "18:07"),
            untilLabel(Instant.parse("2026-12-12T11:07:00Z"), now, zone, Locale.forLanguageTag("vi"), is24Hour = true),
        )
    }
}
