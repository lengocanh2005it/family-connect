package com.familyconnect.app.ui.status

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UntilLabelTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-12T10:00:00Z")

    @Test fun laterTodayShowsTheTime() {
        val label = untilLabel(Instant.parse("2026-12-12T11:07:00Z"), now, zone)
        assertTrue(label, label.startsWith("Until ") && !label.contains("tomorrow") && label.contains("07"))
    }

    @Test fun endOfDayReadsAsMidnightDespiteServerSkew() {
        assertEquals("Until midnight", untilLabel(Instant.parse("2026-12-12T17:00:00.647Z"), now, zone))
        assertEquals("Until midnight", untilLabel(Instant.parse("2026-12-12T16:59:58Z"), now, zone))
    }

    @Test fun crossingMidnightSaysTomorrow() {
        val label = untilLabel(Instant.parse("2026-12-12T18:30:00Z"), now, zone)
        assertTrue(label, label.startsWith("Until tomorrow, "))
    }
}
