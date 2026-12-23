package com.familyconnect.app.core.location

import android.os.SystemClock
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.di.SessionScope
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal sealed interface MovementStatus {
    data object NotSharing : MovementStatus
    data object PreciseLocationNeeded : MovementStatus
    data class Reading(
        val state: MovementState,
        val reason: MovementReason,
        val lastObservationMs: Long?,
    ) : MovementStatus
}

/** What was asked for and what arrived in the live share; counts are not GPS activations (issue #101). */
internal data class AcquisitionStatus(
    val plan: AcquisitionPlan,
    val cadenceChanges: Int,
    val received: Int,
    val usable: Int,
    val config: AcquisitionConfig,
)

@Singleton
internal class MovementTracker(
    private val source: MovementObservationSource,
    private val sharing: LocationSharingController,
    private val sessionState: StateFlow<SessionState>,
    @SessionScope private val scope: CoroutineScope,
    private val batteryLevel: BatteryLevelSource = BatteryLevelSource { null },
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    @Inject constructor(
        source: MovementObservationSource,
        sharing: LocationSharingController,
        session: AuthSession,
        @SessionScope scope: CoroutineScope,
        batteryLevel: BatteryLevelSource,
    ) : this(source, sharing, session.state, scope, batteryLevel)

    private val lock = Mutex()
    private val planner = AcquisitionPlanner()
    private val estimator = MovementEstimator(planner::gapLimitMs, nowMs)
    private val _status = MutableStateFlow<MovementStatus>(MovementStatus.NotSharing)
    val status: StateFlow<MovementStatus> = _status.asStateFlow()
    private val _acquisition = MutableStateFlow<AcquisitionStatus?>(null)

    /** Null while nothing follows a plan, for example without a live share or with the app closed. */
    val acquisition: StateFlow<AcquisitionStatus?> = _acquisition.asStateFlow()
    private var countedShareId: String? = null
    private var cadenceChanges = 0
    private var received = 0
    private var usable = 0
    private var trackedShareId: String? = null
    private var generation = 0L
    private var collectionJob: Job? = null
    private var requestedIntervalMs: Long? = null
    private var currentRun: Any? = null
    private var lastObservedMs: Long? = null
    private var pauseEndedMs = 0L
    private var sentShareId: String? = null
    private var seenSentAt: Instant? = null
    private var confirmedAtMs: Long? = null
    @Volatile private var observationHandler: ((MovementObservation, MovementReading, Long) -> Unit)? = null

    init {
        scope.launch {
            combine(sharing.state, sessionState) { _, _ -> Unit }
                .collect { lock.withLock { onSharingChanged() } }
        }
    }

    fun observationAgeSeconds(): Long? {
        val last = (_status.value as? MovementStatus.Reading)?.lastObservationMs ?: return null
        return ((nowMs() - last) / 1_000).coerceAtLeast(0)
    }

    fun nextProbeSeconds(): Long? {
        val dueMs = _acquisition.value?.plan?.nextProbeAtMs ?: return null
        return ((dueMs - nowMs() + 999) / 1_000).coerceAtLeast(0)
    }

    suspend fun run(
        isPrecise: () -> Boolean,
        onObservation: (MovementObservation, MovementReading, ageMs: Long) -> Unit = { _, _, _ -> },
    ) {
        val thisRun = Any()
        lock.withLock {
            currentRun = thisRun
            observationHandler = onObservation
        }
        try {
            while (currentCoroutineContext().isActive) {
                lock.withLock { tick(isPrecise()) }
                delay(POLL_MS)
            }
        } finally {
            withContext(NonCancellable) {
                lock.withLock {
                    // A newer run may already have taken over.
                    if (currentRun === thisRun) {
                        currentRun = null
                        observationHandler = null
                        stopAsking()
                    }
                }
            }
        }
    }

    private fun tick(precise: Boolean) {
        val live = liveShareId()
        if (live == null) {
            if (trackedShareId != null || collectionJob != null || _status.value !is MovementStatus.NotSharing) {
                trackedShareId = null
                resetTracking()
                _status.value = MovementStatus.NotSharing
            }
            return
        }
        if (trackedShareId != live) {
            trackedShareId = live
            resetTracking()
        }
        if (!precise) {
            if (collectionJob != null || _status.value !is MovementStatus.PreciseLocationNeeded) {
                resetTracking()
                _status.value = MovementStatus.PreciseLocationNeeded
            }
            return
        }
        followPlan(live)
        _status.value = reading()
    }

    private fun onSharingChanged() {
        (sharing.state.value as? LocationSharingState.Active)?.let(::noteConfirmedSend)
        val live = liveShareId()
        if (live == null) {
            if (trackedShareId != null || collectionJob != null) resetTracking()
            trackedShareId = null
            if (_status.value !is MovementStatus.NotSharing) _status.value = MovementStatus.NotSharing
        } else if (live != trackedShareId) {
            trackedShareId = live
            resetTracking()
            _status.value = reading()
        }
    }

    private fun liveShareId(): String? {
        if (sessionState.value != SessionState.SignedIn) return null
        val active = sharing.state.value as? LocationSharingState.Active ?: return null
        if (active.stopPending || sharing.hasExpired(active)) return null
        return active.shareId
    }

    /** Nothing asks for location afterwards; the next request starts with a new plan. */
    private fun stopAsking() {
        generation++
        request(null, shareId = "")
        planner.reset()
        _acquisition.value = null
        sharing.expectObservationWithin(null)
    }

    private fun resetTracking() {
        stopAsking()
        estimator.reset()
    }

    private fun noteConfirmedSend(active: LocationSharingState.Active) {
        if (active.shareId != sentShareId) {
            // First seen after it was sent, for example a restored share: only the wall clock knows its age.
            confirmedAtMs = sharing.lastSendAgeMs(active)?.let { nowMs() - it }
        } else if (active.lastSentAt != seenSentAt) {
            confirmedAtMs = nowMs()
        }
        sentShareId = active.shareId
        seenSentAt = active.lastSentAt
    }

    /** Asks for location as often as the planner wants (issue #101). */
    private fun followPlan(shareId: String) {
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        noteConfirmedSend(active)
        val now = nowMs()
        if (countedShareId != shareId) {
            countedShareId = shareId
            cadenceChanges = 0
            received = 0
            usable = 0
        }
        val before = planner.plan
        val plan = planner.update(
            now,
            estimator.reading().state,
            confirmedAtMs,
            sendPending = active.pendingSample != null,
            batteryPct = batteryLevel.percent(),
        )
        if (before != null && before.intervalMs != plan.intervalMs) cadenceChanges++
        _acquisition.value = AcquisitionStatus(plan, cadenceChanges, received, usable, planner.config)
        if (before?.mode == AcquisitionMode.PAUSED && plan.mode != AcquisitionMode.PAUSED) pauseEndedMs = now
        sharing.expectObservationWithin(quietLimitMs(plan))
        request(plan.intervalMs, shareId)
    }

    /** The time from the last observation until the next one is [OVERDUE_MS] late. */
    private fun quietLimitMs(plan: AcquisitionPlan): Long? {
        val last = lastObservedMs ?: return null
        val expected = plan.nextProbeAtMs ?: maxOf(pauseEndedMs, last + (plan.intervalMs ?: 0L))
        return expected + OVERDUE_MS - last
    }

    private fun request(intervalMs: Long?, shareId: String) {
        if (intervalMs != null && intervalMs == requestedIntervalMs && collectionJob?.isActive == true) return
        collectionJob?.cancel()
        collectionJob = null
        requestedIntervalMs = intervalMs
        if (intervalMs == null) return
        val gen = generation
        collectionJob = scope.launch {
            source.observations(intervalMs).collect { observation ->
                val reading = lock.withLock {
                    if (gen == generation && trackedShareId == shareId) {
                        val current = estimator.observe(observation)
                        planner.observed(observation, current)
                        lastObservedMs = nowMs()
                        received++
                        if (current.lastObservationMs == observation.elapsedMs) usable++
                        _status.value = MovementStatus.Reading(current.state, current.reason, current.lastObservationMs)
                        current
                    } else {
                        null
                    }
                } ?: return@collect
                val handler = observationHandler ?: return@collect
                currentCoroutineContext().ensureActive()
                handler(observation, reading, (nowMs() - observation.elapsedMs).coerceAtLeast(0))
                // Last, because a new interval cancels this collection.
                lock.withLock { if (gen == generation) followPlan(shareId) }
            }
        }
    }

    private fun reading(): MovementStatus.Reading {
        val reading = estimator.reading()
        return MovementStatus.Reading(reading.state, reading.reason, reading.lastObservationMs)
    }

    private companion object {
        const val POLL_MS = 1_000L
        const val OVERDUE_MS = 15_000L
    }
}
