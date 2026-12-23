package com.familyconnect.app.core.location

import com.familyconnect.app.api.location.LocationSample
import com.familyconnect.app.api.location.LocationShareRepository
import com.familyconnect.app.api.location.OwnShareStatus
import com.familyconnect.app.api.location.VISIBILITY_FAMILY
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.core.session.AuthSession
import com.familyconnect.app.core.session.SessionState
import com.familyconnect.app.di.SessionScope
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.home.share.ShareRequest
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

internal enum class StartStep { AcquiringFix, CreatingShare, PublishingSample }

@Serializable
internal enum class PublishErrorKind { Uncertain, UpdateRequired, Unauthorized, Validation, LocationUnavailable }

internal sealed interface LocationSharingState {
    data object Inactive : LocationSharingState
    data object RestoreFailed : LocationSharingState
    class Starting(val step: StartStep) : LocationSharingState
    @Serializable
    data class Active(
        val shareId: String,
        val familyId: String,
        @Serializable(with = InstantSerializer::class) val expiresAt: Instant,
        val lastSeq: Int,
        val lastSentAt: @Serializable(with = InstantSerializer::class) Instant?,
        val pendingSample: LocationSample? = null,
        val warningMessage: String? = null,
        val stopPending: Boolean = false,
        val stopError: PublishErrorKind? = null,
        val publishError: PublishErrorKind? = null,
        val visibilityMode: String? = null,
        val recipientIds: List<String> = emptyList(),
        val recipientsUncertain: Boolean = false,
    ) : LocationSharingState {
        val visibleToEveryone: Boolean get() = visibilityMode == VISIBILITY_FAMILY
    }
    data class Stopping(val shareId: String, val expiresAt: Instant) : LocationSharingState
}

internal sealed interface StartShareResult {
    data object Started : StartShareResult
    data object StartedWithPublishError : StartShareResult
    data object PermissionDenied : StartShareResult
    data object Timeout : StartShareResult
    data object LocationUnavailable : StartShareResult
    data object ShareEnded : StartShareResult
    data object AlreadyInProgress : StartShareResult
    data class Failed(val error: ApiError) : StartShareResult
}

internal sealed interface StopShareResult {
    data object Stopped : StopShareResult
    data object Busy : StopShareResult
    data class Failed(val error: ApiError) : StopShareResult
}

internal sealed interface UpdateRecipientsResult {
    data object Updated : UpdateRecipientsResult
    data object ShareEnded : UpdateRecipientsResult
    data class Failed(val error: ApiError) : UpdateRecipientsResult
}

internal val PERMISSION_LOST_MESSAGE = UiText(R.string.warning_permission_lost)
internal val ENDED_ELSEWHERE_MESSAGE = UiText(R.string.share_ended_elsewhere)

internal sealed interface PublishResult {
    data object Sent : PublishResult
    data object ShareEnded : PublishResult
    data object PermissionLost : PublishResult
    data object Busy : PublishResult
    data class Failed(val message: UiText, val error: ApiError? = null) : PublishResult
}

internal data class EventUpdateStatus(
    val latest: EventDecision,
    val holdsSinceSend: Int,
    val lastSendReason: EventReason?,
    val config: EventUpdateConfig,
    val sendsTried: Int = 0,
    val sendsConfirmed: Int = 0,
)

@Singleton
internal class LocationSharingController(
    private val repository: LocationShareRepository,
    private val fixSource: LocationFixSource,
    private val clock: Clock,
    private val sessionState: StateFlow<SessionState>,
    private val scope: CoroutineScope,
    private val store: ActiveShareStore,
    private val currentUserId: () -> String?,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val fixTimeoutMs: Long = 15_000L,
    private val updatePolicy: UpdatePolicy = FixedUpdatePolicy(),
    private val eventPolicy: EventUpdatePolicy = EventUpdatePolicy(),
    private val batteryLevel: BatteryLevelSource = BatteryLevelSource { null },
    private val sendLog: UpdateSendLog = UpdateSendLog.None,
) : ProfileSharingControls {
    @Inject constructor(
        repository: LocationShareRepository,
        fixSource: LocationFixSource,
        clock: Clock,
        session: AuthSession,
        @SessionScope scope: CoroutineScope,
        store: LocalActiveShareStore,
        updatePolicy: UpdatePolicy,
        batteryLevel: BatteryLevelSource,
        sendLog: UpdateSendLog,
    ) : this(
        repository, fixSource, clock, session.state, scope, store, { session.current()?.userId() },
        updatePolicy = updatePolicy,
        batteryLevel = batteryLevel,
        sendLog = sendLog,
    )

    private val _state = MutableStateFlow<LocationSharingState>(LocationSharingState.Inactive)
    val state: StateFlow<LocationSharingState> = _state.asStateFlow()
    private val publishLock = Mutex()
    private val stateLock = Mutex()
    private val consentLock = Mutex()
    private val stopAllLock = Mutex()
    private val _pendingStopAll = MutableStateFlow<PendingStopAll?>(null)
    override val pendingStopAll = _pendingStopAll.asStateFlow()
    private val _restoreNotice = MutableStateFlow<UiText?>(null)
    val restoreNotice: StateFlow<UiText?> = _restoreNotice.asStateFlow()
    @Volatile private var revokeRequested = false
    @Volatile private var capture: Deferred<Result<LocationFix>>? = null
    @Volatile private var owner: String? = null
    @Volatile private var startCancelled = false
    @Volatile private var lastPublishAttempt: Instant? = null
    @Volatile private var lastFixContext = UpdateContext()
    @Volatile private var lastObservationShareId: String? = null
    @Volatile private var lastObservationHandledAt: Instant? = null
    @Volatile private var observationQuietLimitMs = OBSERVATION_FALLBACK_MS
    private var eventPolicyShareId: String? = null
    private var eventFirstObservationMs: Long? = null
    @Volatile private var eventLatestDecision: EventDecision? = null
    @Volatile private var eventHoldsSinceSend = 0
    @Volatile private var eventLastSendReason: EventReason? = null
    @Volatile private var sendsTried = 0
    @Volatile private var sendsConfirmed = 0
    private val pendingStops = AtomicInteger(0)
    private var stopRetries = 0

    init {
        scope.launch { sessionState.collect { syncAccount() } }
        scope.launch {
            state.collectLatest { current ->
                if (current is LocationSharingState.Inactive) publishLock.withLock { resetEventPolicy() }
                if (current is LocationSharingState.Inactive || (current is LocationSharingState.Active && !current.stopPending)) {
                    stopRetries = 0
                }
                val active = current as? LocationSharingState.Active ?: return@collectLatest
                if (active.stopPending) {
                    while (stopRetries < MAX_STOP_RETRIES) {
                        delay(STOP_RETRY_BASE_MS shl stopRetries)
                        stopRetries++
                        stopSharing()
                    }
                    return@collectLatest
                }
                val remainingMs = Duration.between(clock.instant(), active.expiresAt).toMillis().coerceAtLeast(0)
                var waitedMs = 0L
                while (waitedMs < remainingMs && clock.instant() < active.expiresAt) {
                    val step = minOf(remainingMs - waitedMs, EXPIRY_CHECK_MS)
                    delay(step)
                    waitedMs += step
                }
                stopSharing()
            }
        }
    }

    fun hasExpired(active: LocationSharingState.Active): Boolean = clock.instant() >= active.expiresAt

    fun cancelStart() {
        if (_state.value is LocationSharingState.Starting) startCancelled = true
    }

    suspend fun retryRestore() {
        scope.async { syncAccount() }.await()
    }

    suspend fun restoredState(): LocationSharingState = scope.async {
        syncAccount()
        _state.value
    }.await()

    private suspend fun syncAccount(): String? {
        var shouldRetryStop = false
        var toReconcile: LocationSharingState.Active? = null
        val resolved = stateLock.withLock {
            val userId = signedInUserId()
            if (owner == userId && _state.value !is LocationSharingState.RestoreFailed) return@withLock owner
            owner = null
            lastFixContext = UpdateContext()
            _state.value = LocationSharingState.Inactive
            _pendingStopAll.value = null
            _restoreNotice.value = null
            revokeRequested = false
            if (userId == null) return@withLock null

            val saved = try {
                val pending = store.readPendingStopAll(userId)
                _pendingStopAll.value = pending
                revokeRequested = pending != null
                if (pending == null) store.read(userId) else null
            } catch (_: IOException) {
                if (signedInUserId() == userId) _state.value = LocationSharingState.RestoreFailed
                return@withLock null
            }
            if (signedInUserId() != userId) return@withLock null
            owner = userId
            if (saved != null) {
                _state.value = saved
                shouldRetryStop = saved.stopPending || saved.expiresAt <= clock.instant()
                if (!shouldRetryStop) toReconcile = saved
            }
            userId
        }
        if (resolved != null && shouldRetryStop) {
            scope.launch { stopSharing() }
        }
        val restored = toReconcile
        if (resolved != null && restored != null) {
            scope.launch { reconcileWithServer(resolved, restored.shareId, restored.familyId) }
        }
        return resolved
    }

    private suspend fun reconcileWithServer(userId: String, shareId: String, familyId: String) {
        val remote = repository.ownShareStatus(familyId, userId, shareId)
        publishLock.withLock {
            val active = stateLock.withLock {
                val current = _state.value as? LocationSharingState.Active ?: return@withLock null
                if (owner != userId || signedInUserId() != userId) return@withLock null
                current.takeIf { it.shareId == shareId && !it.stopPending }
            } ?: return@withLock
            val own = when (remote) {
                is ApiResult.Failure -> {
                    if (remote.error.endsShare && stop(userId) == StopShareResult.Stopped) notifyRestoredShareEnded(userId)
                    return@withLock
                }
                is ApiResult.Success -> remote.value
            }
            when {
                own != null && own.shareId == shareId && own.status == SHARE_ACTIVE -> adoptServerExpiry(userId, active, own)
                own != null && own.shareId == shareId -> {
                    endIf(userId, active)
                    if (_state.value is LocationSharingState.Inactive) notifyRestoredShareEnded(userId)
                }
                else -> if (stop(userId) == StopShareResult.Stopped) notifyRestoredShareEnded(userId)
            }
        }
    }

    private suspend fun notifyRestoredShareEnded(userId: String) = stateLock.withLock {
        if (owner == userId && signedInUserId() == userId && _state.value is LocationSharingState.Inactive) {
            _restoreNotice.value = ENDED_ELSEWHERE_MESSAGE
        }
    }

    private suspend fun adoptServerExpiry(userId: String, active: LocationSharingState.Active, own: OwnShareStatus) {
        val serverNow = own.serverTime ?: return
        val serverExpiry = clock.instant().plus(Duration.between(serverNow, own.expiresAt).coerceAtLeast(Duration.ZERO))
        if (serverExpiry >= active.expiresAt) return
        stateLock.withLock {
            if (!owns(userId, active)) return@withLock
            val updated = active.copy(expiresAt = serverExpiry)
            save(userId, updated)
            _state.value = updated
        }
    }

    fun clearRestoreNotice() {
        _restoreNotice.value = null
    }

    private fun signedInUserId() = if (sessionState.value == SessionState.SignedIn) currentUserId() ?: owner else null

    override suspend fun restorePrivacyControl() {
        syncAccount()
    }

    override suspend fun stopAllSharing(signOutAfter: Boolean): ApiResult<Unit> = scope.async {
        stopAllLock.withLock {
            val userId = syncAccount() ?: return@withLock ApiResult.Failure(ApiError.Storage)
            revokeRequested = true
            startCancelled = true
            capture?.cancel()
            val existing = _pendingStopAll.value
            val pending = PendingStopAll(
                existing?.commandId ?: newId(),
                (existing?.signOutAfter ?: false) || signOutAfter,
            )
            _pendingStopAll.value = pending
            try {
                store.writePendingStopAll(userId, pending)
                consentLock.withLock {
                    publishLock.withLock stopExecution@{
                        if (signedInUserId() != userId) return@stopExecution ApiResult.Failure(ApiError.Unauthorized)
                        val create = store.readPendingCreate(userId)
                        if (create != null) {
                            val recipients = if (create.everyone) null else create.recipientIds
                            val result = repository.createShare(create.familyId, create.expiresAt, create.commandId, recipients)
                            if (result is ApiResult.Failure && !result.error.isDefinitiveCreateFailure) return@stopExecution result
                            store.writePendingCreate(userId, null)
                        }
                        when (val result = repository.stopAllSharing(pending.commandId)) {
                            is ApiResult.Failure -> result
                            is ApiResult.Success -> {
                                store.write(userId, null)
                                store.writePendingStopAll(userId, null)
                                stateLock.withLock {
                                    if (owner == userId && signedInUserId() == userId) {
                                        _state.value = LocationSharingState.Inactive
                                        _pendingStopAll.value = null
                                        revokeRequested = false
                                    }
                                }
                                result
                            }
                        }
                    }
                }
            } catch (_: IOException) {
                ApiResult.Failure(ApiError.Storage)
            }
        }
    }.await()

    suspend fun startSharing(
        request: ShareRequest,
        commandId: String,
        hasPermission: Boolean,
        precise: Boolean,
    ): StartShareResult = scope.async {
        if (!hasPermission) return@async StartShareResult.PermissionDenied
        val userId = syncAccount() ?: return@async StartShareResult.Failed(ApiError.Storage)
        consentLock.withLock {
            if (revokeRequested) StartShareResult.AlreadyInProgress
            else start(request, commandId, precise, userId)
        }
    }.await()

    suspend fun publishUpdate(hasPermission: Boolean, precise: Boolean): PublishResult = scope.async {
        val userId = syncAccount() ?: return@async PublishResult.ShareEnded
        if (!publishLock.tryLock()) return@async PublishResult.Busy
        try {
            publish(userId, hasPermission, precise)
        } finally {
            publishLock.unlock()
        }
    }.await()

    /** Runs the event-triggered policy on one observation; null when it holds or no share is live. */
    suspend fun publishObservation(observation: MovementObservation, reading: MovementReading, ageMs: Long): PublishResult? = scope.async {
        val userId = syncAccount() ?: return@async null
        if (!publishLock.tryLock()) return@async PublishResult.Busy
        try {
            publishObservation(userId, observation, reading, ageMs)
        } finally {
            publishLock.unlock()
        }
    }.await()

    private suspend fun publishObservation(
        userId: String,
        observation: MovementObservation,
        reading: MovementReading,
        ageMs: Long,
    ): PublishResult? {
        if (revokeRequested) return null
        val active = _state.value as? LocationSharingState.Active ?: return null
        if (active.stopPending) return null
        if (pendingStops.get() > 0) return null
        if (clock.instant() >= active.expiresAt) return stopExpiredShare(userId)
        val now = clock.instant()
        ensureEventPolicyFor(active.shareId)
        val firstObservationMs = eventFirstObservationMs ?: observation.elapsedMs.also { eventFirstObservationMs = it }
        val sinceStartMs = observation.elapsedMs - firstObservationMs
        val sinceAckMs = active.lastSentAt?.let { sentAt ->
            val elapsedMs = Duration.between(sentAt, now).toMillis()
            if (elapsedMs < 0) eventPolicy.config.maxWaitMs else elapsedMs
        }
        val pendingAgeMs = active.pendingSample?.let { sample ->
            val ageMs = Duration.between(sample.capturedAt, now).toMillis()
            if (ageMs < 0) eventPolicy.config.retryMaxAgeMs else ageMs
        }
        val batteryPct = batteryLevel.percent()
        val decision = eventPolicy.decide(observation, reading, sinceStartMs, sinceAckMs, pendingAgeMs, batteryPct)
        eventLatestDecision = decision
        if (decision.action == EventAction.HOLD) eventHoldsSinceSend++
        stateLock.withLock {
            if (owns(userId, active)) {
                lastFixContext = UpdateContext(speedMps = observation.speedMps, accuracyM = observation.accuracyM)
                lastObservationShareId = active.shareId
                lastObservationHandledAt = now
            }
        }
        if (decision.action == EventAction.HOLD) return null
        val retry = decision.action == EventAction.RETRY
        val sample = if (retry) {
            active.pendingSample ?: return null
        } else {
            val accuracy = observation.accuracyM?.toDouble() ?: return null
            LocationSample(
                sampleId = newId(),
                seq = (active.pendingSample?.seq ?: active.lastSeq) + 1,
                lat = observation.latitude,
                lon = observation.longitude,
                accuracy = accuracy,
                capturedAt = now.minusMillis(ageMs.coerceAtLeast(0)),
                batteryPct = batteryPct,
            )
        }
        eventPolicy.attemptStarted(observation, reading, retry = retry)
        return send(
            userId,
            active,
            active.copy(
                pendingSample = sample,
                warningMessage = UNCERTAIN_PUBLISH_WARNING,
                publishError = PublishErrorKind.Uncertain,
            ),
            sample,
            eventReason = decision.reason,
        )
    }

    fun updateDecision(): UpdateDecision = updatePolicy.next(updateContext())

    /** The event-triggered policy's latest decision; null when it is not the policy in use. */
    fun eventUpdateStatus(): EventUpdateStatus? {
        val active = _state.value as? LocationSharingState.Active ?: return null
        if (active.stopPending) return null
        val latest = eventLatestDecision ?: return null
        if (!observationWasHandledRecently(active.shareId, clock.instant())) return null
        return EventUpdateStatus(latest, eventHoldsSinceSend, eventLastSendReason, eventPolicy.config, sendsTried, sendsConfirmed)
    }

    private fun updateContext(): UpdateContext = lastFixContext.copy(batteryPct = batteryLevel.percent())

    private fun resetEventPolicy() {
        eventPolicy.reset()
        eventPolicyShareId = null
        eventFirstObservationMs = null
        lastObservationShareId = null
        lastObservationHandledAt = null
        eventLatestDecision = null
        eventHoldsSinceSend = 0
        eventLastSendReason = null
        sendsTried = 0
        sendsConfirmed = 0
    }

    private fun ensureEventPolicyFor(shareId: String) {
        if (eventPolicyShareId != null && eventPolicyShareId != shareId) resetEventPolicy()
        eventPolicyShareId = shareId
    }

    private suspend fun stopExpiredShare(userId: String): PublishResult =
        when (val stopped = stop(userId)) {
            StopShareResult.Stopped -> PublishResult.ShareEnded
            StopShareResult.Busy -> PublishResult.Busy
            is StopShareResult.Failed -> PublishResult.Failed(stopErrorText(stopped.error), stopped.error)
        }

    private fun observationWasHandledRecently(shareId: String, now: Instant): Boolean {
        if (lastObservationShareId != shareId) return false
        val handledAt = lastObservationHandledAt ?: return false
        return Duration.between(handledAt, now).toMillis() in 0..observationQuietLimitMs
    }

    /** How long the #47 fallback waits after an observation (issue #101); null and anything shorter mean the default. */
    fun expectObservationWithin(limitMs: Long?) {
        observationQuietLimitMs = maxOf(OBSERVATION_FALLBACK_MS, limitMs ?: 0L)
    }

    fun lastSendAgeMs(active: LocationSharingState.Active): Long? =
        active.lastSentAt?.let { Duration.between(it, clock.instant()).toMillis().coerceAtLeast(0) }

    suspend fun publishUpdateIfDue(hasPermission: Boolean, precise: Boolean): PublishResult? {
        val active = _state.value as? LocationSharingState.Active ?: return null
        if (active.stopPending) return null
        if (!hasPermission) return stopForLostPermission()
        val now = clock.instant()
        if (precise && observationWasHandledRecently(active.shareId, now)) return null
        val interval = updateDecision().interval
        val lastSent = active.lastSentAt
        val lastAttempt = lastPublishAttempt
        if (active.publishError == null && lastSent != null && Duration.between(lastSent, now) < interval) return null
        if (lastAttempt != null && Duration.between(lastAttempt, now) < minOf(interval, BASELINE_INTERVAL)) return null
        lastPublishAttempt = now
        return publishUpdate(hasPermission, precise)
    }

    suspend fun stopSharing(): StopShareResult = scope.async {
        val userId = syncAccount() ?: return@async StopShareResult.Failed(ApiError.Storage)
        if (_state.value is LocationSharingState.Stopping) return@async StopShareResult.Busy
        pendingStops.incrementAndGet()
        if (_state.value is LocationSharingState.Active) capture?.cancel()
        try {
            publishLock.withLock { stop(userId) }
        } finally {
            pendingStops.decrementAndGet()
        }
    }.await()

    suspend fun updateRecipients(
        everyone: Boolean,
        recipientIds: List<String>,
        expectedShareId: String? = null,
    ): UpdateRecipientsResult = scope.async {
        val userId = syncAccount() ?: return@async UpdateRecipientsResult.Failed(ApiError.Storage)
        val targetShareId = expectedShareId ?: stateLock.withLock {
            if (owner != userId || signedInUserId() != userId) return@withLock null
            (_state.value as? LocationSharingState.Active)?.shareId
        } ?: return@async UpdateRecipientsResult.ShareEnded
        publishLock.withLock {
            val active = stateLock.withLock {
                val current = _state.value as? LocationSharingState.Active ?: return@withLock null
                if (owner != userId || signedInUserId() != userId) return@withLock null
                if (current.shareId != targetShareId || current.stopPending) return@withLock null
                current
            } ?: return@withLock UpdateRecipientsResult.ShareEnded
            if (clock.instant() >= active.expiresAt) return@withLock UpdateRecipientsResult.ShareEnded
            val wasUncertain = active.recipientsUncertain
            if (!wasUncertain) {
                val persisted = stateLock.withLock {
                    val current = _state.value as? LocationSharingState.Active ?: return@withLock null
                    if (owner != userId || signedInUserId() != userId) return@withLock null
                    if (current.shareId != targetShareId || current.stopPending) return@withLock null
                    save(userId, current.copy(recipientsUncertain = true))
                }
                when (persisted) {
                    null -> return@withLock UpdateRecipientsResult.ShareEnded
                    false -> return@withLock UpdateRecipientsResult.Failed(ApiError.Storage)
                    true -> Unit
                }
            }
            val recipients = if (everyone) null else recipientIds
            when (val result = repository.updateRecipients(active.shareId, recipients)) {
                is ApiResult.Success -> {
                    val share = result.value
                    if (share.state != "ACTIVE") {
                        endShare(userId, active.shareId)
                        return@withLock UpdateRecipientsResult.ShareEnded
                    }
                    stateLock.withLock {
                        val current = _state.value as? LocationSharingState.Active
                        if (owner != userId || signedInUserId() != userId || current?.shareId != share.id || current.stopPending) {
                            return@withLock UpdateRecipientsResult.ShareEnded
                        }
                        val updated = current.copy(
                            visibilityMode = share.visibilityMode,
                            recipientIds = share.recipientIds,
                            recipientsUncertain = false,
                        )
                        save(userId, updated)
                        _state.value = updated
                        UpdateRecipientsResult.Updated
                    }
                }
                is ApiResult.Failure -> if (result.error.isGone) {
                    endShare(userId, active.shareId)
                    UpdateRecipientsResult.ShareEnded
                } else {
                    if (result.error.isDefinitiveCreateFailure) {
                        if (!wasUncertain) restoreConfirmedRecipientsOnDisk(userId, active.shareId)
                    } else {
                        markRecipientsUncertain(userId, active.shareId)
                    }
                    UpdateRecipientsResult.Failed(result.error)
                }
            }
        }
    }.await()

    private suspend fun restoreConfirmedRecipientsOnDisk(userId: String, shareId: String) = stateLock.withLock {
        val current = _state.value as? LocationSharingState.Active ?: return@withLock
        if (owner == userId && signedInUserId() == userId && current.shareId == shareId && !current.stopPending && !current.recipientsUncertain) {
            save(userId, current)
        }
    }

    private suspend fun markRecipientsUncertain(userId: String, shareId: String) = stateLock.withLock {
        val current = _state.value as? LocationSharingState.Active ?: return@withLock
        if (owner == userId && signedInUserId() == userId && current.shareId == shareId && !current.stopPending && !current.recipientsUncertain) {
            val updated = current.copy(recipientsUncertain = true)
            save(userId, updated)
            _state.value = updated
        }
    }

    private suspend fun endShare(userId: String, shareId: String) = stateLock.withLock {
        val current = _state.value as? LocationSharingState.Active ?: return@withLock
        if (owner == userId && signedInUserId() == userId && current.shareId == shareId) {
            save(userId, null)
            _state.value = LocationSharingState.Inactive
        }
    }

    private suspend fun start(request: ShareRequest, commandId: String, precise: Boolean, userId: String): StartShareResult {
        val acquiring = LocationSharingState.Starting(StartStep.AcquiringFix)
        if (!transition(userId, LocationSharingState.Inactive, acquiring)) return StartShareResult.AlreadyInProgress
        startCancelled = false

        val sample = try {
            currentSample(precise, seq = 1, userId = userId)
        } catch (_: TimeoutCancellationException) {
            return abortStart(acquiring, StartShareResult.Timeout)
        } catch (error: CancellationException) {
            abortStart(acquiring, StartShareResult.ShareEnded)
            throw error
        } catch (_: SecurityException) {
            return abortStart(acquiring, StartShareResult.PermissionDenied)
        } catch (_: Exception) {
            return abortStart(acquiring, StartShareResult.LocationUnavailable)
        }

        if (startCancelled) return abortStart(acquiring, StartShareResult.ShareEnded)
        val creating = LocationSharingState.Starting(StartStep.CreatingShare)
        if (!transition(userId, acquiring, creating)) return StartShareResult.ShareEnded

        val existingPending = try {
            store.readPendingCreate(userId)
        } catch (_: IOException) {
            return abortStart(creating, StartShareResult.Failed(ApiError.Storage))
        }

        val effectiveCommandId: String
        val effectiveExpiry: Instant
        if (existingPending != null && existingPending.commandId == commandId && existingPending.matches(request)) {
            effectiveCommandId = existingPending.commandId
            effectiveExpiry = if (existingPending.expiresAt > clock.instant()) existingPending.expiresAt else request.expiresAt
        } else {
            if (existingPending != null) {
                val reconciled = reconcileDifferentPending(userId, creating, existingPending)
                if (reconciled != null) return reconciled
            }
            effectiveCommandId = commandId
            effectiveExpiry = request.expiresAt
            val newPending = PendingCreateShare(
                commandId = effectiveCommandId,
                familyId = request.familyId,
                expiresAt = effectiveExpiry,
                recipientIds = request.recipientIds,
                everyone = request.everyone,
            )
            if (!savePendingCreate(userId, newPending)) {
                return abortStart(creating, StartShareResult.Failed(ApiError.Storage))
            }
        }

        val recipients = if (request.everyone) null else request.recipientIds
        val share = when (val result = repository.createShare(request.familyId, effectiveExpiry, effectiveCommandId, recipients)) {
            is ApiResult.Failure -> {
                if (result.error.isDefinitiveCreateFailure) savePendingCreate(userId, null)
                return abortStart(creating, StartShareResult.Failed(result.error))
            }
            is ApiResult.Success -> result.value
        }

        val serverDuration = Duration.between(share.startedAt, share.expiresAt).coerceAtLeast(Duration.ZERO)
        if (share.state != "ACTIVE" || serverDuration.isZero) {
            savePendingCreate(userId, null)
            return abortStart(creating, StartShareResult.ShareEnded)
        }
        val localExpiresAt = minOf(clock.instant().plus(serverDuration), effectiveExpiry)
        val active = LocationSharingState.Active(
            shareId = share.id,
            familyId = share.familyId,
            expiresAt = localExpiresAt,
            lastSeq = 0,
            lastSentAt = null,
            pendingSample = sample,
            visibilityMode = share.visibilityMode,
            recipientIds = share.recipientIds,
            warningMessage = UNCERTAIN_PUBLISH_WARNING,
            publishError = PublishErrorKind.Uncertain,
        )
        return publishLock.withLock {
            if (startCancelled) return@withLock stopCreatedShare(userId, creating, active)
            val publishing = LocationSharingState.Starting(StartStep.PublishingSample)
            if (!transition(userId, creating, publishing)) return@withLock StartShareResult.ShareEnded
            val result = send(userId, publishing, active, sample, clearPendingCreate = true)
            if (startCancelled && _state.value is LocationSharingState.Active) {
                stop(userId)
                return@withLock StartShareResult.ShareEnded
            }
            when (result) {
                PublishResult.Sent -> StartShareResult.Started
                PublishResult.ShareEnded, PublishResult.PermissionLost -> StartShareResult.ShareEnded
                is PublishResult.Failed -> StartShareResult.StartedWithPublishError
                PublishResult.Busy -> StartShareResult.AlreadyInProgress
            }
        }
    }

    private suspend fun stopCreatedShare(
        userId: String,
        from: LocationSharingState.Starting,
        active: LocationSharingState.Active,
    ): StartShareResult {
        val created = active.copy(pendingSample = null, warningMessage = null, publishError = null)
        val adopted = stateLock.withLock {
            if (!owns(userId, from)) return@withLock false
            save(userId, created)
            savePendingCreate(userId, null)
            _state.value = created
            true
        }
        if (adopted) stop(userId)
        return StartShareResult.ShareEnded
    }

    private suspend fun reconcileDifferentPending(
        userId: String,
        from: LocationSharingState.Starting,
        pending: PendingCreateShare,
    ): StartShareResult? {
        val recipients = if (pending.everyone) null else pending.recipientIds
        return when (val result = repository.createShare(pending.familyId, pending.expiresAt, pending.commandId, recipients)) {
            is ApiResult.Failure -> if (result.error.isDefinitiveCreateFailure) {
                savePendingCreate(userId, null)
                null
            } else {
                abortStart(from, StartShareResult.Failed(result.error))
            }
            is ApiResult.Success -> {
                val old = result.value
                if (old.state != "ACTIVE") {
                    savePendingCreate(userId, null)
                    null
                } else {
                    when (val stopped = repository.stopShare(old.id)) {
                        is ApiResult.Success -> {
                            savePendingCreate(userId, null)
                            null
                        }
                        is ApiResult.Failure -> if (stopped.error.endsShare) {
                            savePendingCreate(userId, null)
                            null
                        } else {
                            val serverDuration = Duration.between(old.startedAt, old.expiresAt).coerceAtLeast(Duration.ZERO)
                            val pendingStopActive = LocationSharingState.Active(
                                shareId = old.id,
                                familyId = old.familyId,
                                expiresAt = minOf(clock.instant().plus(serverDuration), pending.expiresAt),
                                lastSeq = 0,
                                lastSentAt = null,
                                stopPending = true,
                                warningMessage = stopErrorMessage(stopped.error),
                                stopError = stopErrorKind(stopped.error),
                                visibilityMode = old.visibilityMode,
                                recipientIds = old.recipientIds,
                            )
                            stateLock.withLock {
                                if (owns(userId, from)) {
                                    save(userId, pendingStopActive)
                                    savePendingCreate(userId, null)
                                    _state.value = pendingStopActive
                                }
                            }
                            StartShareResult.Failed(stopped.error)
                        }
                    }
                }
            }
        }
    }

    private fun abortStart(from: LocationSharingState.Starting, result: StartShareResult): StartShareResult =
        if (_state.compareAndSet(from, LocationSharingState.Inactive)) result else StartShareResult.ShareEnded

    private suspend fun currentSample(precise: Boolean, seq: Int, userId: String): LocationSample {
        if (revokeRequested) throw CancellationException("Sharing revoked")
        val request = scope.async { runCatching { withTimeout(fixTimeoutMs) { fixSource.current(precise) } } }
        capture = request
        val fix = try {
            val stopping = pendingStops.get() > 0 && _state.value is LocationSharingState.Active
            if (revokeRequested || stopping) request.cancel()
            request.await().getOrThrow()
        } finally {
            request.cancel()
            if (capture === request) capture = null
        }
        val accuracy = fix.accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
            ?: throw IllegalStateException("Location accuracy is unavailable. Try getting a new fix.")
        stateLock.withLock {
            if (owner == userId && signedInUserId() == userId) {
                lastFixContext = UpdateContext(speedMps = fix.speedMps, accuracyM = accuracy)
            }
        }
        val now = clock.instant()
        val capturedAt = fix.capturedAt?.takeIf { it <= now } ?: now
        return LocationSample(newId(), seq, fix.latitude, fix.longitude, accuracy.toDouble(), capturedAt, batteryLevel.percent())
    }

    private suspend fun publish(userId: String, hasPermission: Boolean, precise: Boolean): PublishResult {
        if (revokeRequested) return PublishResult.ShareEnded
        val active = _state.value as? LocationSharingState.Active ?: return PublishResult.ShareEnded
        if (active.stopPending) return PublishResult.ShareEnded
        if (clock.instant() >= active.expiresAt) return stopExpiredShare(userId)
        if (!hasPermission) return stopAfterPermissionLoss(userId)
        val pending = active.pendingSample
        val sample = pending?.takeUnless(::isTooOldToResend) ?: run {
            try {
                currentSample(precise, (pending?.seq ?: active.lastSeq) + 1, userId)
            } catch (_: TimeoutCancellationException) {
                return fixFailed(
                    userId,
                    active,
                    UiText(R.string.location_request_timed_out),
                    "Location request timed out. Try again outdoors.",
                )
            } catch (error: CancellationException) {
                if (pendingStops.get() > 0) return PublishResult.Busy
                throw error
            } catch (_: SecurityException) {
                return stopAfterPermissionLoss(userId)
            } catch (_: Exception) {
                return fixFailed(userId, active, UiText(R.string.warning_location_unavailable), "Unable to get your location.")
            }
        }
        if (pendingStops.get() > 0) return PublishResult.Busy
        return send(
            userId,
            active,
            active.copy(
                pendingSample = sample,
                warningMessage = UNCERTAIN_PUBLISH_WARNING,
                publishError = PublishErrorKind.Uncertain,
            ),
            sample,
        )
    }

    private fun isTooOldToResend(sample: LocationSample): Boolean =
        Duration.between(sample.capturedAt, clock.instant()) > MAX_RESEND_AGE

    private suspend fun stopForLostPermission(): PublishResult = toPermissionLost(stopSharing())

    private suspend fun stopAfterPermissionLoss(userId: String): PublishResult = toPermissionLost(stop(userId))

    private fun toPermissionLost(stopped: StopShareResult): PublishResult = when (stopped) {
        StopShareResult.Stopped -> PublishResult.PermissionLost
        StopShareResult.Busy -> PublishResult.Busy
        is StopShareResult.Failed -> PublishResult.Failed(stopErrorText(stopped.error), stopped.error)
    }

    private suspend fun fixFailed(
        userId: String,
        active: LocationSharingState.Active,
        message: UiText,
        storedMessage: String,
    ): PublishResult {
        stateLock.withLock {
            if (owns(userId, active)) {
                val warned = active.copy(warningMessage = storedMessage, publishError = PublishErrorKind.LocationUnavailable)
                save(userId, warned)
                _state.value = warned
            }
        }
        return PublishResult.Failed(message)
    }

    private suspend fun send(
        userId: String,
        from: LocationSharingState,
        pending: LocationSharingState.Active,
        sample: LocationSample,
        clearPendingCreate: Boolean = false,
        eventReason: EventReason? = null,
    ): PublishResult {
        ensureEventPolicyFor(pending.shareId)
        stateLock.withLock {
            if (revokeRequested) return PublishResult.ShareEnded
            if (!owns(userId, from)) return PublishResult.ShareEnded
            val saved = save(userId, pending)
            if (saved && clearPendingCreate) savePendingCreate(userId, null)
            if (!saved) {
                _state.value = pending
                if (eventReason != null) eventPolicy.failed()
                return PublishResult.Failed(UiText(R.string.warning_uncertain_publish), ApiError.Storage)
            }
        }
        if (revokeRequested || signedInUserId() != userId || _state.value !== from) return PublishResult.ShareEnded
        sendsTried++
        val result = repository.publishLocation(pending.shareId, sample)
        var sent: SendLogEntry? = null
        val outcome = stateLock.withLock {
            if (!owns(userId, from)) return@withLock PublishResult.ShareEnded
            when (result) {
                is ApiResult.Success -> {
                    val sentAt = clock.instant()
                    val active = pending.copy(
                        lastSeq = sample.seq,
                        lastSentAt = sentAt,
                        pendingSample = null,
                        warningMessage = null,
                        publishError = null,
                    )
                    save(userId, active)
                    _state.value = active
                    eventPolicy.acknowledged(sample.lat, sample.lon, sample.accuracy)
                    eventHoldsSinceSend = 0
                    eventLastSendReason = eventReason
                    sendsConfirmed++
                    sent = sendLogEntry(active.shareId, sample.seq, sentAt, eventReason, sample.accuracy.toFloat())
                    PublishResult.Sent
                }
                is ApiResult.Failure -> if (result.error.endsShare) {
                    save(userId, null)
                    _state.value = LocationSharingState.Inactive
                    PublishResult.ShareEnded
                } else {
                    val (kind, message, keepSample) = classifyPublishError(result.error)
                    val failedActive = pending.copy(
                        lastSeq = if (keepSample) pending.lastSeq else sample.seq,
                        pendingSample = if (keepSample) sample else null,
                        publishError = kind,
                    )
                    save(userId, failedActive)
                    _state.value = failedActive
                    if (eventReason != null) eventPolicy.failed()
                    PublishResult.Failed(message, result.error)
                }
            }
        }
        sent?.let { recordSend(it) }
        return outcome
    }

    private fun sendLogEntry(
        shareId: String,
        seq: Int,
        sentAt: Instant,
        eventReason: EventReason? = null,
        eventAccuracyM: Float? = null,
    ): SendLogEntry {
        val context = updateContext()
        if (eventReason != null) {
            return SendLogEntry(
                shareId = shareId,
                seq = seq,
                sentAt = sentAt,
                intervalSeconds = eventPolicy.config.maxWaitMs / 1000,
                reason = eventReason.name,
                speedMps = context.speedMps,
                batteryPct = context.batteryPct,
                accuracyM = eventAccuracyM,
            )
        }
        val decision = updatePolicy.next(context)
        return SendLogEntry(
            shareId = shareId,
            seq = seq,
            sentAt = sentAt,
            intervalSeconds = decision.interval.seconds,
            reason = decision.reason,
            speedMps = context.speedMps,
            batteryPct = context.batteryPct,
            accuracyM = context.accuracyM,
        )
    }

    private suspend fun recordSend(entry: SendLogEntry) {
        try {
            sendLog.record(entry)
        } catch (_: IOException) {
        }
    }

    private suspend fun stop(userId: String): StopShareResult {
        val active = when (val current = _state.value) {
            is LocationSharingState.Active -> current
            LocationSharingState.Inactive -> return StopShareResult.Stopped
            else -> return StopShareResult.Busy
        }
        val pendingStop = active.copy(
            pendingSample = null,
            stopPending = true,
            stopError = null,
            publishError = null,
            warningMessage = STOP_WARNING,
        )
        val stopping = LocationSharingState.Stopping(active.shareId, active.expiresAt)
        val transitioned = stateLock.withLock {
            if (!owns(userId, active)) return@withLock false
            save(userId, pendingStop)
            _state.value = stopping
            true
        }
        if (!transitioned) return StopShareResult.Busy
        return when (val result = repository.stopShare(active.shareId)) {
            is ApiResult.Success -> finishStop(userId, stopping)
            is ApiResult.Failure -> if (result.error.endsShare) {
                finishStop(userId, stopping)
            } else {
                val failedStop = pendingStop.copy(
                    warningMessage = stopErrorMessage(result.error),
                    stopError = stopErrorKind(result.error),
                )
                stateLock.withLock {
                    if (owns(userId, stopping)) {
                        save(userId, failedStop)
                        _state.value = failedStop
                    }
                }
                StopShareResult.Failed(result.error)
            }
        }
    }

    private suspend fun finishStop(userId: String, stopping: LocationSharingState.Stopping): StopShareResult {
        endIf(userId, stopping)
        return StopShareResult.Stopped
    }

    private suspend fun endIf(userId: String, expected: LocationSharingState) = stateLock.withLock {
        if (owns(userId, expected)) {
            save(userId, null)
            _state.value = LocationSharingState.Inactive
        }
    }

    private suspend fun transition(userId: String, expected: LocationSharingState, next: LocationSharingState): Boolean =
        stateLock.withLock {
            if (!owns(userId, expected)) return@withLock false
            _state.value = next
            true
        }

    private fun owns(userId: String, expected: LocationSharingState) =
        owner == userId && signedInUserId() == userId && _state.value === expected

    private suspend fun save(userId: String, active: LocationSharingState.Active?): Boolean = try {
        store.write(userId, active)
        true
    } catch (_: IOException) {
        false
    }

    private suspend fun savePendingCreate(userId: String, pending: PendingCreateShare?): Boolean = try {
        store.writePendingCreate(userId, pending)
        true
    } catch (_: IOException) {
        false
    }

    private fun PendingCreateShare.matches(request: ShareRequest): Boolean =
        familyId == request.familyId && everyone == request.everyone && recipientIds == request.recipientIds

    private fun classifyPublishError(error: ApiError): Triple<PublishErrorKind, UiText, Boolean> = when (error) {
        ApiError.AppUpdateRequired -> Triple(PublishErrorKind.UpdateRequired, UiText(R.string.warning_update_required), false)
        ApiError.Unauthorized -> Triple(PublishErrorKind.Unauthorized, UiText(R.string.warning_unauthorized), false)
        is ApiError.Validation -> Triple(PublishErrorKind.Validation, UiText(R.string.warning_validation), false)
        else -> Triple(PublishErrorKind.Uncertain, UiText(R.string.warning_uncertain_publish), true)
    }

    private fun stopErrorKind(error: ApiError): PublishErrorKind = when (error) {
        ApiError.AppUpdateRequired -> PublishErrorKind.UpdateRequired
        ApiError.Unauthorized -> PublishErrorKind.Unauthorized
        else -> PublishErrorKind.Uncertain
    }

    private fun stopErrorText(error: ApiError): UiText = UiText(stopErrorKind(error).stopErrorTextResId())

    private fun stopErrorMessage(error: ApiError): String = when (error) {
        ApiError.AppUpdateRequired -> "Update the app to stop sharing your location."
        ApiError.Unauthorized -> "Your session expired. Sign in again to stop sharing."
        else -> STOP_WARNING
    }

    private val ApiError.endsShare: Boolean
        get() = this is ApiError.Unexpected && (status == 404 || status == 410)

    private val ApiError.isGone: Boolean
        get() = this is ApiError.Unexpected && status == 410

    private val ApiError.isDefinitiveCreateFailure: Boolean
        get() = when (this) {
            is ApiError.Validation, ApiError.Unauthorized, ApiError.AppUpdateRequired -> true
            is ApiError.Unexpected -> status != null && status in 400..499
            else -> false
        }

    private companion object {
        const val UNCERTAIN_PUBLISH_WARNING = "Couldn't confirm location was sent."
        const val STOP_WARNING = "Couldn't stop sharing. Tap Stop again to retry."
        const val STOP_RETRY_BASE_MS = 30_000L
        const val MAX_STOP_RETRIES = 5
        const val EXPIRY_CHECK_MS = 30_000L
        const val OBSERVATION_FALLBACK_MS = 30_000L
        val MAX_RESEND_AGE: Duration = Duration.ofMinutes(2)
        const val SHARE_ACTIVE = "ACTIVE"
    }
}
