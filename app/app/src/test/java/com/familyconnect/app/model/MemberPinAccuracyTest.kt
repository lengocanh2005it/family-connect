package com.familyconnect.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberPinAccuracyTest {
    private fun pin(meters: Float?, flag: Boolean = false) =
        MemberPin(userId = "u", displayName = "U", accuracyMeters = meters, accuracyLowFlag = flag)

    @Test fun exactlyTheThresholdIsNotLow() = assertFalse(pin(100f).isLowAccuracy)

    @Test fun justAboveTheThresholdIsLow() = assertTrue(pin(100.5f).isLowAccuracy)

    @Test fun theServerFlagWinsOverTheLocalThreshold() = assertTrue(pin(40f, flag = true).isLowAccuracy)

    @Test fun noAccuracyIsNeverShownAsLow() = assertFalse(pin(null, flag = true).isLowAccuracy)
}
