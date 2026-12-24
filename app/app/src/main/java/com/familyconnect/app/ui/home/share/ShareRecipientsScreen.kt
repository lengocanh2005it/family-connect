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
import androidx.compose.ui.res.stringResource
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
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.appBackground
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
    val closedToast = closed?.toast?.resolve()
    LaunchedEffect(closed, closedToast) { closed?.let { onClosed(closedToast ?: return@let) } }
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
            .appBackground()
            .safeDrawingPadding(),
    ) {
        AppHeader(title = stringResource(R.string.share_who_can_see), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
        ) {
            when (state) {
                ShareRecipientsUiState.Loading -> LoadingBody()
                is ShareRecipientsUiState.Error -> ErrorBody(state.message.resolve(), onRetry)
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
                            stringResource(R.string.recipients_changes_apply)
                        } else {
                            stringResource(R.string.recipients_removed_apply)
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
                it.resolve(),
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

@Composable
private fun saveLabel(state: ShareRecipientsUiState.Editing?): String = when {
    state == null -> stringResource(R.string.recipients_save_changes)
    state.isSaving -> stringResource(R.string.recipients_saving)
    state.selectedIds.isEmpty() -> stringResource(R.string.share_choose_who)
    !state.hasChanges && !state.audienceUncertain -> stringResource(R.string.recipients_no_changes)
    else -> stringResource(R.string.recipients_save_changes)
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
                stringResource(R.string.share_location_unknown_audience),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = AppSpacing.medium),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.share_until_time, endsAt), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    remainingLabel(minutesLeft).resolve(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal fun remainingLabel(minutesLeft: Long): UiText = when {
    minutesLeft < 1 -> UiText(R.string.recipients_ending_now)
    minutesLeft < 60 -> UiText.plural(R.plurals.share_minutes_left, minutesLeft.toInt(), minutesLeft.toInt())
    minutesLeft % 60 == 0L -> UiText.plural(R.plurals.share_hours_left, (minutesLeft / 60).toInt(), minutesLeft / 60)
    else -> UiText.plural(
        R.plurals.share_hours_minutes_left,
        (minutesLeft / 60).toInt(),
        minutesLeft / 60,
        minutesLeft % 60,
    )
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
        text = stringResource(if (busy) R.string.recipients_stopping else R.string.recipients_stop_sharing),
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
