package com.familyconnect.app.ui.home.share

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun ShareRecipientsScreen(
    vm: ShareRecipientsViewModel,
    onBack: () -> Unit,
    onClosed: (toast: String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val closed by vm.closed.collectAsStateWithLifecycle()
    LaunchedEffect(closed) { closed?.let { onClosed(it.toast) } }
    ShareRecipientsContent(
        state = state,
        onBack = onBack,
        onToggleMember = vm::toggleMember,
        onToggleEveryone = vm::toggleEveryone,
        onRetry = vm::retry,
        onSave = vm::save,
        onStop = vm::stopSharing,
    )
}

@Composable
internal fun ShareRecipientsContent(
    state: ShareRecipientsUiState,
    onBack: () -> Unit,
    onToggleMember: (String) -> Unit,
    onToggleEveryone: () -> Unit,
    onRetry: () -> Unit,
    onSave: () -> Unit,
    onStop: () -> Unit,
) {
    val editing = state as? ShareRecipientsUiState.Editing
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        AppHeader(title = "Who can see you", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
        ) {
            when (state) {
                ShareRecipientsUiState.Loading -> LoadingBody()
                is ShareRecipientsUiState.Error -> ErrorBody(state.message, onRetry)
                is ShareRecipientsUiState.Editing -> {
                    SharingStatusCard(state.expiresAt)
                    RecipientsSection(
                        members = state.members,
                        selectedIds = state.selectedIds,
                        everyone = state.everyone,
                        onToggleMember = onToggleMember,
                        onToggleEveryone = onToggleEveryone,
                        losingAccess = state.losingAccess,
                    )
                    Text(
                        if (state.losingAccess.isEmpty()) {
                            "Changes apply as soon as you save."
                        } else {
                            "People you remove stop seeing your location as soon as you save."
                        },
                        modifier = Modifier.padding(start = AppSpacing.tiny, end = AppSpacing.tiny, bottom = AppSpacing.small),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        editing?.error?.let {
            Text(
                it,
                modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        PrimaryActionBar(
            label = saveLabel(editing),
            enabled = editing?.canSave == true,
            onStart = onSave,
        )
        if (editing != null) {
            StopSharingLink(busy = editing.isStopping, enabled = !editing.isBusy, onStop = onStop)
        }
    }
}

private fun saveLabel(state: ShareRecipientsUiState.Editing?): String = when {
    state == null -> "Save changes"
    state.isSaving -> "Saving…"
    state.selectedIds.isEmpty() -> "Choose who can see"
    !state.hasChanges && !state.audienceUncertain -> "No changes"
    else -> "Save changes"
}

@Composable
private fun SharingStatusCard(expiresAt: Instant) {
    val now = rememberMinuteTicker()
    val zone = ZoneId.systemDefault()
    val endsAt = expiresAt.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    val minutesLeft = Duration.between(now, expiresAt).toMinutes().coerceAtLeast(0)
    ShareCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = AppSpacing.regular),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiveDot()
            Text(
                "Sharing your location",
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = AppSpacing.medium),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Column(horizontalAlignment = Alignment.End) {
                Text("until $endsAt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    remainingLabel(minutesLeft),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal fun remainingLabel(minutesLeft: Long): String = when {
    minutesLeft < 1 -> "ending now"
    minutesLeft < 60 -> "$minutesLeft min left"
    minutesLeft % 60 == 0L -> "${minutesLeft / 60} h left"
    else -> "${minutesLeft / 60} h ${minutesLeft % 60} min left"
}

@Composable
internal fun rememberMinuteTicker(): Instant {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val current = Instant.now()
                now = current
                delay(60_000L - (current.epochSecond % 60) * 1_000L - current.nano / 1_000_000L)
            }
        }
    }
    return now
}

internal val SharingLiveColor = Color(0xFF2E9E5B)

@Composable
internal fun LiveDot(size: Dp = 10.dp) {
    val pulse = rememberInfiniteTransition(label = "live")
    val ring by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(1_400), RepeatMode.Restart),
        label = "ring",
    )
    Box(Modifier.size(size * 2.2f), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size)
                .scale(ring)
                .alpha((2.2f - ring) / 1.2f * 0.35f)
                .background(SharingLiveColor, CircleShape),
        )
        Box(
            Modifier
                .size(size)
                .background(SharingLiveColor, CircleShape),
        )
    }
}

@Composable
private fun StopSharingLink(busy: Boolean, enabled: Boolean, onStop: () -> Unit) {
    AppButton(
        text = if (busy) "Stopping…" else "Stop sharing",
        onClick = onStop,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.medium)
            .testTag("stop-sharing"),
        style = AppButtonStyle.Outlined,
        size = AppButtonSize.Large,
        enabled = enabled,
        isLoading = busy,
    )
}
