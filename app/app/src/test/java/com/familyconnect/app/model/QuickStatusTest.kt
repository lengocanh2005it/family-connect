package com.familyconnect.app.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickStatusTest {
    private val expiry = "2026-12-12T11:00:00Z"

    @Test fun parsesTheApiFields() {
        assertEquals(
            QuickStatus("At school", "🏫", Instant.parse(expiry)),
            QuickStatus.from("At school", "🏫", expiry),
        )
    }

    @Test fun missingTextOrExpiryMeansNoStatus() {
        assertNull(QuickStatus.from(null, "🏫", expiry))
        assertNull(QuickStatus.from("  ", null, expiry))
        assertNull(QuickStatus.from("At school", null, null))
        assertNull(QuickStatus.from("At school", null, "not a date"))
    }

    @Test fun blankEmojiIsDropped() {
        assertNull(QuickStatus.from("At school", " ", expiry)?.emoji)
    }

    @Test fun expiredStatusIsHiddenAtTheExpiryInstant() {
        val status = QuickStatus.from("At school", null, expiry)
        assertEquals(status, status.activeAt(Instant.parse("2026-12-12T10:59:59Z")))
        assertNull(status.activeAt(Instant.parse(expiry)))
    }
}
