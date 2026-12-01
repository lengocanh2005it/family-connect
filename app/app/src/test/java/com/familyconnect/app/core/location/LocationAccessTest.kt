package com.familyconnect.app.core.location

import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.LocationPermissionLevel.APPROXIMATE
import com.familyconnect.app.core.device.LocationPermissionLevel.DENIED
import com.familyconnect.app.core.device.LocationPermissionLevel.PRECISE
import org.junit.Assert.assertEquals
import org.junit.Test

class LocationAccessTest {
    private val online = Connectivity(online = true, airplaneMode = false)
    private val offline = Connectivity(online = false, airplaneMode = false)
    private val airplane = Connectivity(online = false, airplaneMode = true)

    @Test fun revokedPermissionStopsWhateverElseIsTrue() {
        assertEquals(LocationAccess.Stop(LocationRecovery.PERMISSION_REVOKED), locationAccess(DENIED, true, online, wantedPrecise = true))
        assertEquals(LocationAccess.Stop(LocationRecovery.PERMISSION_REVOKED), locationAccess(DENIED, false, airplane, wantedPrecise = false))
    }

    @Test fun locationSettingOffStops() {
        assertEquals(LocationAccess.Stop(LocationRecovery.LOCATION_OFF), locationAccess(PRECISE, false, online, wantedPrecise = true))
    }

    @Test fun downgradeToApproximateDegradesInsteadOfStopping() {
        assertEquals(
            LocationAccess.Collect(precise = false, recovery = LocationRecovery.APPROXIMATE_ONLY),
            locationAccess(APPROXIMATE, true, online, wantedPrecise = true),
        )
    }

    @Test fun approximateChosenFromTheStartIsNotAProblem() {
        assertEquals(LocationAccess.Collect(precise = false, recovery = null), locationAccess(APPROXIMATE, true, online, wantedPrecise = false))
    }

    @Test fun noNetworkStillCollectsButSaysSo() {
        assertEquals(LocationAccess.Collect(true, LocationRecovery.OFFLINE), locationAccess(PRECISE, true, offline, wantedPrecise = true))
        assertEquals(LocationAccess.Collect(true, LocationRecovery.AIRPLANE_MODE), locationAccess(PRECISE, true, airplane, wantedPrecise = true))
        // Airplane mode with Wi-Fi back on is simply online.
        assertEquals(
            LocationAccess.Collect(true, null),
            locationAccess(PRECISE, true, Connectivity(online = true, airplaneMode = true), wantedPrecise = true),
        )
    }

    @Test fun allGoodHasNoRecovery() {
        assertEquals(LocationAccess.Collect(precise = true, recovery = null), locationAccess(PRECISE, true, online, wantedPrecise = true))
    }
}
