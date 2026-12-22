package com.familyconnect.app.core.location

import android.os.SystemClock
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.di.SessionScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

internal sealed interface MovementStatus {
    data object NotSharing : MovementStatus
    data object PreciseLocationNeeded : MovementStatus
    data class Reading(
        val state: MovementState,
        val reason: MovementReason,
        val lastObservationMs: Long?,
    ) : MovementStatus
}

@Singleton
internal class MovementTracker(
    private val source: MovementObservationSource,
    private val sharing: LocationSharingController,
    private val sessionState: StateFlow<SessionState>,
    @SessionScope private val scope: CoroutineScope,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    @Inject constructor(
        source: MovementObservationSource,
        sharing: LocationSharingController,
        session: AuthSession,
        @SessionScope scope: CoroutineScope,
    ) : this(source, sharing, session.state, scope)

    private val lock = Mutex()
    private val estimator = MovementEstimator(nowMs = nowMs)
    private val _status = MutableStateFlow<MovementStatus>(MovementStatus.NotSharing)
    val status: StateFlow<MovementStatus> = _status.asStateFlow()
    private var trackedShareId: String? = null
    private var generation = 0L
    private var collectionJob: Job? = null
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

    suspend fun run(
        isPrecise: () -> Boolean,
        onObservation: (MovementObservation, MovementReading, ageMs: Long) -> Unit = { _, _, _ -> },
    ) {
        observationHandler = onObservation
        try {
            while (currentCoroutineContext().isActive) {
                lock.withLock { tick(isPrecise()) }
                delay(POLL_MS)
            }
        } finally {
            // A newer run may already have set its own handler.
            if (observationHandler === onObservation) observationHandler = null
            collectionJob?.cancel()
            collectionJob = null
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
        ensureCollection(live)
        _status.value = reading()
    }

    private fun onSharingChanged() {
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

    private fun resetTracking() {
        generation++
        collectionJob?.cancel()
        collectionJob = null
        estimator.reset()
    }

    private fun ensureCollection(shareId: String) {
        if (collectionJob?.isActive == true) return
        val gen = generation
        collectionJob = scope.launch {
            source.observations().collect { observation ->
                val reading = lock.withLock {
                    if (gen == generation && trackedShareId == shareId) {
                        val current = estimator.observe(observation)
                        _status.value = MovementStatus.Reading(current.state, current.reason, current.lastObservationMs)
                        current
                    } else {
                        null
                    }
                } ?: return@collect
                val handler = observationHandler ?: return@collect
                currentCoroutineContext().ensureActive()
                handler(observation, reading, (nowMs() - observation.elapsedMs).coerceAtLeast(0))
            }
        }
    }

    private fun reading(): MovementStatus.Reading {
        val reading = estimator.reading()
        return MovementStatus.Reading(reading.state, reading.reason, reading.lastObservationMs)
    }

    private companion object {
        const val POLL_MS = 1_000L
    }
}
