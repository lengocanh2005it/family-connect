package com.familyconnect.app.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal fun interface MovementObservationSource {
    /** Asks for one observation every [intervalMs] for as long as the flow is collected. */
    fun observations(intervalMs: Long): Flow<MovementObservation>
}

@Singleton
internal class FusedMovementObservationSource @Inject constructor(
    @ApplicationContext context: Context,
) : MovementObservationSource {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission")
    override fun observations(intervalMs: Long): Flow<MovementObservation> = callbackFlow {
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it.toMovementObservation()) }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setMaxUpdateDelayMillis(0)
            .setMaxUpdateAgeMillis(0)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .build()
        val task = try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        task.addOnFailureListener { close() }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    private fun Location.toMovementObservation() = MovementObservation(
        elapsedMs = elapsedRealtimeNanos / 1_000_000,
        latitude = latitude,
        longitude = longitude,
        accuracyM = if (hasAccuracy()) accuracy else null,
        speedMps = if (hasSpeed()) speed else null,
    )
}
