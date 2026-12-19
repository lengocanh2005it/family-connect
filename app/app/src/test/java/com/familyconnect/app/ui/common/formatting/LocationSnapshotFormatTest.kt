package com.familyconnect.app.ui.common.formatting

import com.familyconnect.app.api.chat.LocationSnapshotDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationSnapshotFormatTest {
    private fun snapshot(accuracy: Double) = LocationSnapshotDto(10.5, 106.5, accuracy, "2026-12-18T09:00:00Z")

    @Test fun aWideRadiusIsMarkedAsLowAccuracy() {
        assertFalse(snapshot(100.0).isLowAccuracy)
        assertEquals("±100 m", snapshot(100.0).accuracyLabel())
        assertTrue(snapshot(250.0).isLowAccuracy)
        assertEquals("±250 m · Low accuracy", snapshot(250.0).accuracyLabel())
    }
}
