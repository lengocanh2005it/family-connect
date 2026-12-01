package com.familyconnect.app.repository.sharesessionrepository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.familyconnect.app.core.location.FusedLocationSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.withTimeout

internal interface LocationFixSource {
    /** One fix with a timeout. Throws when permission is missing, the fix times out or GPS is off. */
    suspend fun currentFix(): LocationFix
}

internal class FusedLocationFixSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val locationSource: FusedLocationSource,
) : LocationFixSource {
    override suspend fun currentFix(): LocationFix {
        val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!precise && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) throw SecurityException("Location permission is off.")
        val location = withTimeout(FIX_TIMEOUT_MS) { locationSource.currentLocation(precise) }
        return LocationFix(location.latitude, location.longitude, location.accuracy.toDouble(), Instant.ofEpochMilli(location.time))
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val FIX_TIMEOUT_MS = 20_000L
    }
}
