package com.familyconnect.app.ui.home.share

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.familyconnect.app.core.location.BackgroundSharing
import com.familyconnect.app.core.location.LocationSharingController
import com.familyconnect.app.core.location.LocationSharingState
import com.familyconnect.app.core.location.MovementTracker
import com.familyconnect.app.core.location.PERMISSION_LOST_MESSAGE
import com.familyconnect.app.core.location.PublishResult
import com.familyconnect.app.core.location.SHARE_ENDED_MESSAGE
import com.familyconnect.app.core.location.ShareForegroundService
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Keeps an active share publishing while the signed-in app is in the foreground, whichever screen is shown (F07). */
@HiltViewModel
internal class ForegroundShareUpdatesViewModel @Inject constructor(
    private val sharing: LocationSharingController,
    private val clock: Clock,
    private val background: BackgroundSharing,
    private val movement: MovementTracker,
) : ViewModel() {
    suspend fun trackMovement(isPrecise: () -> Boolean) = movement.run(isPrecise) { observation, reading, ageMs ->
        viewModelScope.launch {
            publishResultMessage(sharing.publishObservation(observation, reading, ageMs))
        }
    }

    val liveShareId: StateFlow<String?> = sharing.state
        .map { state -> state.liveShareId() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val backgroundStart: StateFlow<String?> =
        combine(background.requestedShareId, background.runningShareId, liveShareId) { requested, running, live ->
            requested?.takeIf { running == null && it == live }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun backgroundStartFailed() = background.startFailed()

    val stopUnconfirmed: StateFlow<Boolean> =
        sharing.state.map { (it as? LocationSharingState.Active)?.stopPending == true }
            .stateIn(viewModelScope, SharingStarted.Eagerly, (sharing.state.value as? LocationSharingState.Active)?.stopPending == true)

    private val _message = MutableStateFlow<UiText?>(null)
    val message = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    private var backgroundedAt: Instant? = null

    private val missedShareId = MutableStateFlow<String?>(null)

    val backgroundGapNotice: StateFlow<Boolean> =
        combine(missedShareId, liveShareId) { missed, live -> missed != null && missed == live }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var updateJob: Job? = null

    init {
        viewModelScope.launch {
            sharing.restoreNotice.filterNotNull().collect { notice ->
                _message.value = notice
                sharing.clearRestoreNotice()
            }
        }
        viewModelScope.launch {
            val first = sharing.state.filterIsInstance<LocationSharingState.Active>().first { !it.stopPending }
            val lastSent = first.lastSentAt ?: return@launch
            if (missedUpdateSince(lastSent)) missedShareId.value = first.shareId
        }
        viewModelScope.launch {
            background.notice.filterNotNull().collect { notice ->
                _message.value = notice
                background.clearNotice()
            }
        }
    }

    fun publishIfDue(hasPermission: Boolean, precise: Boolean) {
        if (background.runningShareId.value != null) return
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            publishResultMessage(sharing.publishUpdateIfDue(hasPermission, precise))
        }
    }

    private fun publishResultMessage(result: PublishResult?) {
        when (result) {
            PublishResult.ShareEnded -> _message.value = SHARE_ENDED_MESSAGE
            PublishResult.PermissionLost -> _message.value = PERMISSION_LOST_MESSAGE
            else -> Unit
        }
    }

    fun onBackgrounded() {
        backgroundedAt = if (sharing.state.value.liveShareId() != null) clock.instant() else null
    }

    fun onForegrounded() {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        val active = sharing.state.value as? LocationSharingState.Active ?: return
        if (active.stopPending) return
        if (missedUpdateSince(maxOf(since, active.lastSentAt ?: since))) missedShareId.value = active.shareId
    }

    private fun missedUpdateSince(instant: Instant): Boolean {
        val slack = if (background.runningShareId.value != null) RUNNING_SERVICE_SLACK else Duration.ZERO
        return Duration.between(instant, clock.instant()) >= sharing.updateDecision().interval + slack
    }

    fun dismissBackgroundGapNotice() { missedShareId.value = null }

    private fun LocationSharingState.liveShareId(): String? =
        (this as? LocationSharingState.Active)?.takeUnless { it.stopPending }?.shareId
}

@Composable
internal fun ForegroundShareUpdates(
    modifier: Modifier = Modifier,
    vm: ForegroundShareUpdatesViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val toast = LocalAppToastState.current
    val liveShareId by vm.liveShareId.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.resolve()
    val gapNotice by vm.backgroundGapNotice.collectAsStateWithLifecycle()
    LaunchedEffect(messageText) {
        messageText?.let {
            toast.show(it)
            vm.clearMessage()
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> vm.onBackgrounded()
                Lifecycle.Event.ON_START -> vm.onForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                vm.stopUnconfirmed.collect { pending -> if (!pending) ShareForegroundService.clearEndNotification(context) }
            }
            vm.backgroundStart.filterNotNull().collect {
                if (!ShareForegroundService.start(context)) vm.backgroundStartFailed()
            }
        }
    }
    LaunchedEffect(liveShareId, lifecycleOwner) {
        if (liveShareId == null) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            fun granted(permission: String) =
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            launch { vm.trackMovement { granted(Manifest.permission.ACCESS_FINE_LOCATION) } }
            while (true) {
                val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                vm.publishIfDue(
                    hasPermission = precise || granted(Manifest.permission.ACCESS_COARSE_LOCATION),
                    precise = precise,
                )
                delay(POLL_MS)
            }
        }
    }
    if (gapNotice) {
        LaunchedEffect(Unit) {
            delay(GAP_NOTICE_MS)
            vm.dismissBackgroundGapNotice()
        }
        BackgroundGapBanner(onDismiss = vm::dismissBackgroundGapNotice, modifier = modifier)
    }
}

@Composable
private fun BackgroundGapBanner(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val dismissLabel = stringResource(R.string.share_dismiss)
    Surface(
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small)
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = AppShapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke((0.5).dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = AppSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.share_background_gap_notice),
                modifier = Modifier.weight(1f).padding(vertical = AppSpacing.small),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            IconButton(onClick = onDismiss) {
                Icon(Lucide.X, contentDescription = dismissLabel, modifier = Modifier.size(18.dp))
            }
        }
    }
}

internal val FOREGROUND_ONLY_NOTICE = UiText(R.string.share_foreground_notice)
internal val BACKGROUND_SHARING_NOTICE = UiText(R.string.share_background_notice)
internal val PILL_FOREGROUND_HINT = UiText(R.string.share_pill_foreground_hint)
internal val PILL_BACKGROUND_HINT = UiText(R.string.share_pill_background_hint)
private val RUNNING_SERVICE_SLACK: Duration = Duration.ofSeconds(30)
private const val POLL_MS = 5_000L
private const val GAP_NOTICE_MS = 10_000L
