package com.familyconnect.app.ui.chat.components

import com.familyconnect.app.model.ChatLocation
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatBubbleTextTest {
    private val location = ChatLocation(10.762622, -106.660172, 14.6, Instant.parse("2026-12-01T08:59:00Z"))

    @Test fun coordinatesAreRoundedToFourDecimals() {
        assertEquals("10.7626, -106.6602", ChatBubbleText.coordinates(location))
    }

    @Test fun accuracyIsWholeMetres() {
        assertEquals("±15 m", ChatBubbleText.accuracy(location))
        assertEquals("±0 m", ChatBubbleText.accuracy(location.copy(accuracyMeters = 0.0)))
    }

    @Test fun captureTimeIsShownInTheGivenZone() {
        assertEquals("Captured Dec 1, 15:59", ChatBubbleText.capturedAt(location, ZoneId.of("Asia/Ho_Chi_Minh")))
        assertEquals("Captured Dec 1, 08:59", ChatBubbleText.capturedAt(location, ZoneId.of("UTC")))
    }
}
