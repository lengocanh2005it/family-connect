package com.familyconnect.app.ui.context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.core.location.AcquisitionStatus
import com.familyconnect.app.core.location.EventUpdateStatus
import com.familyconnect.app.core.location.MovementStatus
import com.familyconnect.app.core.location.PublishErrorKind
import com.familyconnect.app.core.location.SendStats
import com.familyconnect.app.core.location.UpdateContext
import com.familyconnect.app.core.location.UpdateDecision
import com.familyconnect.app.core.location.UpdatePolicy
import com.familyconnect.app.core.outbox.OutboxState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal interface ContextDataSource {
    val snapshots: Flow<ContextSnapshot?>
}

internal enum class LocationPermission { PRECISE, APPROXIMATE, DENIED }

internal data class ContextShare(
    val shortId: String,
    val expiresAt: Instant,
    val lastSentAt: Instant?,
    val applied: UpdateDecision?,
    val sends: SendStats? = null,
    val event: EventUpdateStatus? = null,
    val publishError: PublishErrorKind? = null,
)

internal data class ServerReading(val freshness: String, val capturedAt: Instant?, val receivedAt: Instant?)

internal data class ContextSnapshot(
    val share: ContextShare? = null,
    val updateContext: UpdateContext = UpdateContext(),
    val capturedAt: Instant? = null,
    val online: Boolean = false,
    val outboxCounts: Map<OutboxState, Int> = emptyMap(),
    val lastSyncAt: Instant? = null,
    val lastSyncFailed: Boolean = false,
    val foreground: LocationPermission = LocationPermission.DENIED,
    val background: Boolean = false,
    val notifications: Boolean = false,
    val stopping: Boolean = false,
    val reading: ServerReading? = null,
    val movement: MovementStatus = MovementStatus.NotSharing,
    val movementAgeSeconds: Long? = null,
    val acquisition: AcquisitionStatus? = null,
    val nextProbeSeconds: Long? = null,
)

internal sealed interface ContextUiState {
    data class Loading(val previous: Content? = null) : ContextUiState
    data object Empty : ContextUiState
    data class Error(val previous: Content?) : ContextUiState
    data class Content(
        val snapshot: ContextSnapshot,
        val shareStatus: String,
        val remainingSeconds: Long?,
        val recommended: UpdateDecision?,
        val fixAgeSeconds: Long?,
    ) : ContextUiState {
        val pendingCount: Int get() = count(OutboxState.QUEUED) + count(OutboxState.SENDING)
        /** Absent while the #47 interval is in use, because that one asks for location itself. */
        val acquisition: AcquisitionStatus? get() = snapshot.acquisition.takeIf { snapshot.share?.event != null }
        val accuracyLow: Boolean get() = (snapshot.updateContext.accuracyM ?: 0f) > 100f
        val missingPermissions: Boolean
            get() = snapshot.foreground == LocationPermission.DENIED || !snapshot.background || !snapshot.notifications

        fun count(state: OutboxState): Int = snapshot.outboxCounts[state] ?: 0
    }
}

@HiltViewModel
internal class ContextViewModel @Inject constructor(
    private val source: ContextDataSource,
    private val policy: UpdatePolicy,
    private val clock: Clock,
) : ViewModel() {
    private val state = MutableStateFlow<ContextUiState>(ContextUiState.Loading())
    val uiState = state.asStateFlow()
    private var refreshJob: Job? = null

    init { refresh() }

    fun refresh() {
        val previous = when (val current = state.value) {
            is ContextUiState.Content -> current
            is ContextUiState.Loading -> current.previous
            is ContextUiState.Error -> current.previous
            ContextUiState.Empty -> null
        }
        refreshJob?.cancel()
        state.value = ContextUiState.Loading(previous)
        refreshJob = viewModelScope.launch {
            source.snapshots.catch {
                val current = state.value
                state.value = ContextUiState.Error(
                    current as? ContextUiState.Content ?: (current as? ContextUiState.Loading)?.previous,
                )
            }.collect { snapshot ->
                state.value = snapshot?.let(::content) ?: ContextUiState.Empty
            }
        }
    }

    private fun content(snapshot: ContextSnapshot): ContextUiState.Content {
        val now = clock.instant()
        val share = snapshot.share
        val status = when {
            share == null -> "OFF"
            share.expiresAt <= now -> "EXPIRED"
            snapshot.stopping -> "STOPPING"
            else -> "ACTIVE"
        }
        return ContextUiState.Content(
            snapshot,
            status,
            share?.let { ((it.expiresAt.toEpochMilli() - now.toEpochMilli() + 999) / 1000).coerceAtLeast(0) },
            policy.next(snapshot.updateContext).takeIf { status == "ACTIVE" },
            snapshot.capturedAt?.let { ((now.toEpochMilli() - it.toEpochMilli()) / 1000).coerceAtLeast(0) },
        )
    }
}
