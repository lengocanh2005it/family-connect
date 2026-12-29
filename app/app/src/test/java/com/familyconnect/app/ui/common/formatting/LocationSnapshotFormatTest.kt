package com.familyconnect.app.ui.common.formatting

import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.moments.capture.components.formatPlaceName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationSnapshotFormatTest {
    private fun snapshot(accuracy: Double) = LocationSnapshotDto(10.5, 106.5, accuracy, "2026-12-18T09:00:00Z")

    @Test fun aWideRadiusIsMarkedAsLowAccuracy() {
        assertFalse(snapshot(100.0).isLowAccuracy)
        assertEquals(UiText(R.string.accuracy_label, 100.0), snapshot(100.0).accuracyLabel())
        assertTrue(snapshot(250.0).isLowAccuracy)
        assertEquals(UiText(R.string.accuracy_label_low, 250.0), snapshot(250.0).accuracyLabel())
    }

    @Test fun aLowAccuracyPlaceLabelDoesNotFallBackToAStreetName() {
        assertEquals(
            "City",
            formatPlaceName("Main Street", null, null, "City", null, withStreet = false),
        )
        assertEquals(
            "Main Street, City",
            formatPlaceName("Main Street", null, null, "City", null, withStreet = true),
        )
    }
}
