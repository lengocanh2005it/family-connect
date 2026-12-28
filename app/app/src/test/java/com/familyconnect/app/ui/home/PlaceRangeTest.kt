package com.familyconnect.app.ui.home

import com.familyconnect.app.R
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceRangeTest {
    @Test fun boundaryIncludesExactRadius() {
        assertEquals(R.string.place_inside, rangeStatus(100.0, 100, 100f))
    }
    @Test fun outsideRadius() {
        assertEquals(R.string.place_outside, rangeStatus(100.1, 100, 10f))
    }

    @Test fun poorAccuracyPreventsConfirmation() {
        assertEquals(R.string.place_low, rangeStatus(0.0, 100, 101f))
    }

    @Test fun missingLocation() {
        assertEquals(R.string.place_unknown, rangeStatus(null, 100, null))
    }
}
