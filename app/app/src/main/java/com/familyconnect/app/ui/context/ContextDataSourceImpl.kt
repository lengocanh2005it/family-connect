package com.familyconnect.app.ui.context

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.room.Dao
import androidx.room.Query
import com.familyconnect.app.api.location.FamilyLocationsService
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.MovementTracker
import com.familyconnect.app.core.location.UpdateContext
import com.familyconnect.app.core.location.UpdateSendLog
import com.familyconnect.app.core.location.sendStats
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.di.AuthenticatedApi
import com.google.android.gms.location.LocationServices
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import retrofit2.Retrofit

@OptIn(ExperimentalCoroutinesApi::class)
internal class ContextDataSourceImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sharing: LocationSharingController,
    session: AuthSession,
    database: FamilyConnectDatabase,
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
    private val sendLog: UpdateSendLog,
    private val movement: MovementTracker,
) : ContextDataSource {
    private val location = LocationServices.getFusedLocationProviderClient(context)

    private val familyLocations = retrofit.create(FamilyLocationsService::class.java)

    override val snapshots = session.state.flatMapLatest {
        val owner = session.current()?.userId() ?: return@flatMapLatest flowOf(null)
        channelFlow<ContextSnapshot?> {
            val online = connectivity().shareIn(this, SharingStarted.Eagerly, replay = 1)
            val requests = sharing.state.map { (it as? LocationSharingState.Active)?.let { active ->
                ReadingRequest(active.familyId, active.shareId, active.lastSentAt)
            } }
            val readings = observeServerReading(requests, online) { request ->
                ownReading(owner, request.familyId, request.shareId)
            }
            val shares = combine(sharing.state, sendLog.entries()) { state, sent -> state to sent }
            combine(shares, database.contextOutboxDao().observe(owner), deviceSnapshots(), readings, online) {
                    (share, sent), rows, device, reading, connected ->
                if (share is LocationSharingState.RestoreFailed) error("Share state unavailable")
                val lastSync = rows.firstOrNull {
                    it.state == OutboxState.SENT || it.state == OutboxState.FAILED ||
                        (it.state == OutboxState.QUEUED && it.hasError)
                }
                device.copy(
                    share = when (share) {
                        is LocationSharingState.Active -> ContextShare(
                            share.shareId.take(8), share.expiresAt, share.lastSentAt,
                            sharing.updateDecision().takeUnless { share.stopPending },
                            sendStats(sent, share.shareId),
                            event = sharing.eventUpdateStatus().takeUnless { share.stopPending },
                            publishError = share.publishError,
                        )
                        is LocationSharingState.Stopping -> ContextShare(share.shareId.take(8), share.expiresAt, null, null)
                        else -> null
                    },
                    online = connected,
                    reading = reading?.second?.takeIf {
                        connected && reading.first == (share as? LocationSharingState.Active)?.shareId
                    },
                    stopping = share is LocationSharingState.Stopping || (share as? LocationSharingState.Active)?.stopPending == true,
                    outboxCounts = rows.groupingBy { it.state }.eachCount(),
                    lastSyncAt = lastSync?.let { Instant.ofEpochMilli(it.updatedAtEpochMs) },
                    lastSyncFailed = lastSync?.let { it.hasError || it.state == OutboxState.FAILED } == true,
                )
            }.collect { send(it) }
        }
    }

    private suspend fun ownReading(owner: String, familyId: String, shareId: String): Pair<String, ServerReading>? {
        val result = json.apiCall { familyLocations.locations(familyId) } as? ApiResult.Success ?: return null
        val row = result.value.members.firstOrNull { it.userId == owner && it.shareId == shareId } ?: return null
        return shareId to ServerReading(
            row.freshness, row.capturedAt?.let(Instant::parse), row.receivedAt?.let(Instant::parse),
        )
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun connectivity() = flow {
        val network = context.getSystemService(ConnectivityManager::class.java)
        while (true) {
            emit(network.getNetworkCapabilities(network.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            delay(1_000)
        }
    }.distinctUntilChanged()

    private fun deviceSnapshots() = flow {
        val battery = context.getSystemService(BatteryManager::class.java)
        while (true) {
            val foreground = when {
                granted(Manifest.permission.ACCESS_FINE_LOCATION) -> LocationPermission.PRECISE
                granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationPermission.APPROXIMATE
                else -> LocationPermission.DENIED
            }
            val fix = if (foreground == LocationPermission.DENIED) null else cachedFix()
            emit(ContextSnapshot(
                updateContext = UpdateContext(
                    speedMps = fix?.takeIf { it.hasSpeed() }?.speed,
                    batteryPct = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 },
                    accuracyM = fix?.takeIf { it.hasAccuracy() }?.accuracy,
                ),
                capturedAt = fix?.let { Instant.ofEpochMilli(it.time) },
                foreground = foreground,
                background = foreground != LocationPermission.DENIED &&
                    (Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
                notifications = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                    (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)),
                movement = movement.status.value,
                movementAgeSeconds = movement.observationAgeSeconds(),
                acquisition = movement.acquisition.value,
                nextProbeSeconds = movement.nextProbeSeconds(),
            ))
            delay(1_000)
        }
    }

    @SuppressLint("MissingPermission") // Checked before reading. Revocation can race with the check.
    private suspend fun cachedFix(): Location? = suspendCancellableCoroutine { continuation ->
        try {
            location.lastLocation.addOnCompleteListener { task ->
                continuation.resume(if (task.isSuccessful) task.result else null)
            }
        } catch (_: SecurityException) {
            continuation.resume(null)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface ContextModule {
    @Binds fun contextDataSource(implementation: ContextDataSourceImpl): ContextDataSource
}

internal data class OutboxStatus(val state: OutboxState, val updatedAtEpochMs: Long, val hasError: Boolean)

@Dao
internal interface ContextOutboxDao {
    @Query("SELECT state, updatedAtEpochMs, lastError IS NOT NULL AS hasError FROM sync_outbox " +
        "WHERE ownerUserId = :ownerUserId ORDER BY updatedAtEpochMs DESC")
    fun observe(ownerUserId: String): Flow<List<OutboxStatus>>
}

internal data class ReadingRequest(val familyId: String, val shareId: String, val lastSentAt: Instant?)

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeServerReading(
    requests: Flow<ReadingRequest?>,
    online: Flow<Boolean>,
    read: suspend (ReadingRequest) -> Pair<String, ServerReading>?,
): Flow<Pair<String, ServerReading>?> =
    combine(requests, online) { request, connected -> request.takeIf { connected } }
        .distinctUntilChanged()
        .flatMapLatest { request ->
            if (request == null) flowOf(null) else flow<Pair<String, ServerReading>?> {
                while (true) {
                    emit(read(request))
                    delay(FRESHNESS_REFRESH_MS)
                }
            }
        }

private const val FRESHNESS_REFRESH_MS = 30_000L
