package com.familyconnect.app.core.location

import android.location.Location

/** One location fix on demand. [FusedLocationSource] is the Play services implementation. */
internal interface CurrentLocationSource {
    suspend fun currentLocation(precise: Boolean): Location
}
