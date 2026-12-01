package com.familyconnect.app.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
internal class FusedLocationSource @Inject constructor(
    @ApplicationContext context: Context,
    private val lastFix: LastFixStore,
) : CurrentLocationSource {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(precise: Boolean): Location = suspendCancellableCoroutine { continuation ->
        val cancellation = CancellationTokenSource()
        continuation.invokeOnCancellation { cancellation.cancel() }
        val request = CurrentLocationRequest.Builder()
            .setPriority(if (precise) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY)
            .setGranularity(if (precise) Granularity.GRANULARITY_FINE else Granularity.GRANULARITY_COARSE)
            .setMaxUpdateAgeMillis(0)
            .setDurationMillis(15_000)
            .build()
        client.getCurrentLocation(request, cancellation.token)
            .addOnSuccessListener { location ->
                if (continuation.isActive) {
                    if (location != null) {
                        lastFix.record(location.toLastFix(precise))
                        continuation.resume(location)
                    } else continuation.resumeWithException(IllegalStateException("No location fix was returned."))
                }
            }
            .addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
    }
}

private fun Location.toLastFix(precise: Boolean) = LastFix(
    accuracyMeters = accuracy.takeIf { hasAccuracy() },
    speedMps = speed.takeIf { hasSpeed() },
    capturedAt = Instant.ofEpochMilli(time),
    precise = precise,
)
