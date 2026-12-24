package com.familyconnect.app.ui.status

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.model.activeAt
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppDialog
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppSegmentedControl
import com.familyconnect.app.ui.common.formatting.LocalNow
import com.familyconnect.app.ui.home.share.ExactTimeRows
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val BadgeSize = 40.dp
private val SmallIconSize = 14.dp

@Composable
internal fun MyStatusPanel(
    state: MyStatusUiState,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onSave: (text: String, emoji: String, expiry: StatusExpiry) -> Unit,
    onClear: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state == MyStatusUiState.NoFamily) return
    val editing = state is MyStatusUiState.Ready && state.editing
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(
                horizontal = AppSpacing.regular,
                vertical = if (editing) AppSpacing.regular else AppSpacing.medium,
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            when (state) {
                MyStatusUiState.Loading -> LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.regular),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                MyStatusUiState.Error -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
                ) {
                    Text(
                        stringResource(R.string.status_error_load),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppButton(stringResource(R.string.status_try_again), onRetry, style = AppButtonStyle.Outlined, size = AppButtonSize.Small)
                }
                is MyStatusUiState.Ready ->
                    if (state.editing) StatusEditor(state, onCancel, onSave) else StatusSummary(state, onEdit, onClear)
                MyStatusUiState.NoFamily -> Unit
            }
        }
    }
}

@Composable
internal fun MetaLabel(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.tiny),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(SmallIconSize), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Badge(color: Color, content: @Composable () -> Unit) {
    Box(Modifier.size(BadgeSize).background(color, AppShapes.pill), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun StatusSummary(state: MyStatusUiState.Ready, onEdit: () -> Unit, onClear: () -> Unit) {
    val now = LocalNow.current
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    val active = state.status.activeAt(now)
    val colors = MaterialTheme.colorScheme
    if (active == null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = !state.saving, role = Role.Button, onClick = onEdit),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            Badge(colors.surfaceContainer) {
                Icon(Lucide.Plus, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurface)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.status_set_a_status), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.status_set_description),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Icon(Lucide.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    } else {
        var confirmClear by rememberSaveable { mutableStateOf(false) }
        val until = untilLabel(active.expiresAt, now, ZoneId.systemDefault(), locale, is24Hour).resolve()
        val summaryDescription = UiText(
            R.string.status_summary_accessibility,
            active.text,
            until.replaceFirstChar { it.lowercase() },
        ).resolve()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            Badge(colors.tertiaryContainer) {
                Text(active.emoji ?: DEFAULT_STATUS_EMOJI, style = MaterialTheme.typography.titleMedium)
            }
            Column(
                modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = summaryDescription },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    active.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MetaLabel(Lucide.Clock, until)
            }
            Row {
                AppIconButton(onClick = onEdit, size = AppButtonSize.Small, enabled = !state.saving) {
                    Icon(Lucide.Pencil, contentDescription = stringResource(R.string.status_change), modifier = Modifier.size(18.dp))
                }
                AppIconButton(onClick = { confirmClear = true }, size = AppButtonSize.Small, isLoading = state.saving) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.status_clear), modifier = Modifier.size(18.dp))
                }
            }
        }
        if (confirmClear) {
            AppDialog(
                title = stringResource(R.string.status_clear_title),
                text = stringResource(R.string.status_clear_confirmation, active.text),
                confirmText = stringResource(R.string.status_clear_confirm),
                onConfirm = { confirmClear = false; onClear() },
                onDismissRequest = { confirmClear = false },
                dismissText = stringResource(R.string.status_cancel),
                onDismiss = { confirmClear = false },
                confirmStyle = AppDialogConfirmStyle.Destructive,
            )
        }
    }
    state.message?.let { ErrorMessage(it.resolve()) }
}

@Composable
private fun StatusEditor(
    state: MyStatusUiState.Ready,
    onCancel: () -> Unit,
    onSave: (String, String, StatusExpiry) -> Unit,
) {
    val current = state.status.activeAt(LocalNow.current)
    var text by rememberSaveable { mutableStateOf(current?.text.orEmpty()) }
    var emoji by rememberSaveable { mutableStateOf(current?.emoji.orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(StatusDuration.ONE_HOUR) }
    var customUntil by rememberSaveable { mutableStateOf<LocalDateTime?>(null) }
    val now = LocalNow.current
    val zone = ZoneId.systemDefault()
    val expiry = customUntil?.let { StatusExpiry.At(it) } ?: StatusExpiry.After(duration)
    val expiryValid = expiry.ttlSeconds(now.atZone(zone)) != null
    val enabled = !state.saving

    StatusInput(text, { text = it }, emoji, { emoji = it }, enabled)

    Row(
        modifier = Modifier
            .bleed(AppSpacing.regular)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.regular),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        StatusPresets.forEach { preset ->
            val presetText = preset.text.resolve()
            PresetChip(
                text = presetText,
                emoji = preset.emoji,
                selected = text == presetText && emoji == preset.emoji,
                enabled = enabled,
                onClick = {
                    text = presetText
                    emoji = preset.emoji
                },
            )
        }
    }

    val options = StatusDuration.entries.map { stringResource(it.labelResId) } + stringResource(R.string.status_duration_custom)
    AppSegmentedControl(
        options = options,
        selectedIndex = if (customUntil != null) options.lastIndex else duration.ordinal,
        onSelect = { index ->
            if (index == options.lastIndex) {
                customUntil = customUntil ?: defaultCustomUntil(now, zone)
            } else {
                customUntil = null
                duration = StatusDuration.entries[index]
            }
        },
        enabled = enabled,
    )

    customUntil?.let { until ->
        Surface(shape = AppShapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
            ExactTimeRows(
                dateTime = until,
                onDate = { customUntil = LocalDateTime.of(it, until.toLocalTime()) },
                onTime = { customUntil = LocalDateTime.of(until.toLocalDate(), it) },
            )
        }
        if (!expiryValid) {
            Text(
                CUSTOM_EXPIRY_ERROR.resolve(),
                modifier = Modifier.padding(horizontal = AppSpacing.tiny),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    state.message?.let { ErrorMessage(it.resolve()) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        AppButton(
            text = stringResource(R.string.status_cancel),
            onClick = onCancel,
            modifier = Modifier.weight(1f),
            style = AppButtonStyle.Outlined,
            enabled = enabled,
        )
        AppButton(
            text = stringResource(R.string.status_save),
            onClick = { onSave(text, emoji, expiry) },
            modifier = Modifier.weight(1f),
            enabled = text.isNotBlank() && expiryValid,
            isLoading = state.saving,
        )
    }
}

@Composable
private fun StatusInput(
    text: String,
    onTextChange: (String) -> Unit,
    emoji: String,
    onEmojiChange: (String) -> Unit,
    enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val emojiDescription = stringResource(R.string.status_emoji_optional)
    val textDescription = stringResource(R.string.status_text_input)
    val container = lerp(colors.surfaceContainerLow, colors.surfaceVariant, 0.5f)
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(container, AppShapes.pill)
            .padding(start = AppSpacing.small, end = AppSpacing.regular),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = emoji,
            onValueChange = { if (it.length <= QuickStatus.MAX_EMOJI_LENGTH) onEmojiChange(it) },
            modifier = Modifier.size(36.dp).semantics { contentDescription = emojiDescription },
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center, color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { inner ->
                Box(
                    Modifier.size(36.dp).background(colors.surfaceContainerLowest, AppShapes.pill),
                    contentAlignment = Alignment.Center,
                ) {
                    if (emoji.isEmpty()) {
                        Text(
                            DEFAULT_STATUS_EMOJI,
                            modifier = Modifier.alpha(0.4f).clearAndSetSemantics { },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    inner()
                }
            },
        )
        Box(
            Modifier
                .padding(horizontal = AppSpacing.medium)
                .width(1.dp)
                .height(24.dp)
                .background(colors.outlineVariant),
        )
        BasicTextField(
            value = text,
            onValueChange = { if (it.length <= QuickStatus.MAX_TEXT_LENGTH) onTextChange(it) },
            modifier = Modifier.weight(1f).semantics { contentDescription = textDescription },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            stringResource(R.string.status_prompt),
                            modifier = Modifier.clearAndSetSemantics { },
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    inner()
                }
            },
        )
        Text(
            stringResource(R.string.status_text_length, text.length, QuickStatus.MAX_TEXT_LENGTH),
            modifier = Modifier.padding(start = AppSpacing.small),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
    }
}


private fun Modifier.bleed(horizontal: Dp) = layout { measurable, constraints ->
    val extra = horizontal.roundToPx() * 2
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

@Composable
private fun PresetChip(text: String, emoji: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container = if (selected) colors.primary else lerp(colors.surfaceContainerLow, colors.surfaceVariant, 0.5f)
    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .background(container, AppShapes.pill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(emoji, style = MaterialTheme.typography.labelLarge)
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onPrimary else colors.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun ErrorMessage(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f), AppShapes.small)
            .padding(AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        Icon(Lucide.CircleAlert, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

internal fun untilLabel(expiresAt: Instant, now: Instant, zone: ZoneId, locale: Locale, is24Hour: Boolean): UiText {
    val end = expiresAt.plusSeconds(30).atZone(zone).truncatedTo(ChronoUnit.MINUTES)
    val today = now.atZone(zone).toLocalDate()
    val time = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale).format(end)
    return when {
        end.toLocalTime() == LocalTime.MIDNIGHT && end.toLocalDate() == today.plusDays(1) -> UiText(R.string.status_until_midnight)
        end.toLocalDate() == today -> UiText(R.string.status_until_time, time)
        else -> UiText(R.string.status_until_tomorrow, time)
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun MyStatusPanelPreview() {
    FamilyConnectTheme {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium), modifier = Modifier.padding(AppSpacing.regular)) {
            MyStatusPanel(
                state = MyStatusUiState.Ready("preview", QuickStatus("At school", "🏫", Instant.parse("2099-01-01T15:00:00Z"))),
                onEdit = {}, onCancel = {}, onSave = { _, _, _ -> }, onClear = {}, onRetry = {},
            )
            MyStatusPanel(
                state = MyStatusUiState.Ready("preview", null),
                onEdit = {}, onCancel = {}, onSave = { _, _, _ -> }, onClear = {}, onRetry = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun MyStatusEditorPreview() {
    FamilyConnectTheme {
        MyStatusPanel(
                state = MyStatusUiState.Ready("preview", null, editing = true, message = UiText(R.string.status_error_offline)),
            onEdit = {}, onCancel = {}, onSave = { _, _, _ -> }, onClear = {}, onRetry = {},
            modifier = Modifier.padding(AppSpacing.regular),
        )
    }
}

private fun defaultCustomUntil(now: Instant, zone: ZoneId): LocalDateTime {
    val start = now.atZone(zone).toLocalDateTime().plusHours(2).truncatedTo(ChronoUnit.MINUTES)
    return start.plusMinutes(((15 - start.minute % 15) % 15).toLong())
}
