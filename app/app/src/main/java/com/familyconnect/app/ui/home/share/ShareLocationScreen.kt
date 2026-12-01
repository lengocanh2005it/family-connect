package com.familyconnect.app.ui.home.share

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.UserPlus
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppSegmentedControl
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun ShareLocationScreen(
    vm: ShareLocationViewModel,
    onBack: () -> Unit,
    onStarted: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        if (state == ShareLocationUiState.Started) onStarted()
        if (state == ShareLocationUiState.Stopped) onBack()
    }
    ShareLocationContent(
        state = state,
        onBack = onBack,
        onSelectDuration = vm::selectDuration,
        onSelectExact = vm::selectExactTime,
        onExactDate = vm::setExactDate,
        onExactTime = vm::setExactTime,
        onToggleMember = vm::toggleMember,
        onToggleEveryone = vm::toggleEveryone,
        onRetry = vm::retry,
        onStopSharing = vm::stopSharing,
        onStopAndStartNew = vm::stopAndStartNew,
        onStart = vm::start,
    )
}

@Composable
internal fun ShareLocationContent(
    state: ShareLocationUiState,
    onBack: () -> Unit,
    onSelectDuration: (ShareDuration) -> Unit,
    onSelectExact: () -> Unit,
    onExactDate: (LocalDate) -> Unit,
    onExactTime: (LocalTime) -> Unit,
    onToggleMember: (String) -> Unit,
    onToggleEveryone: () -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    onStopSharing: () -> Unit = {},
    onStopAndStartNew: () -> Unit = {},
) {
    val editing = state as? ShareLocationUiState.Editing
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        AppHeader(title = "Share location", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
        ) {
            when (state) {
                ShareLocationUiState.Loading, ShareLocationUiState.Started, ShareLocationUiState.Stopped -> LoadingBody()
                is ShareLocationUiState.Active -> ActiveShareBody(state, onStopSharing, onStopAndStartNew)
                is ShareLocationUiState.Error -> ErrorBody(state.message, onRetry)
                is ShareLocationUiState.Editing -> {
                    SectionLabel("Stop sharing")
                    StopCard(state, onSelectDuration, onSelectExact, onExactDate, onExactTime)
                    Text(
                        "Only the people you pick below can see where you are. You can stop sharing at any time.",
                        modifier = Modifier.padding(start = AppSpacing.tiny, top = AppSpacing.medium, end = AppSpacing.tiny),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RecipientsSection(state, onToggleMember, onToggleEveryone)
                }
            }
        }
        editing?.startError?.let { error ->
            Text(
                error,
                modifier = Modifier.padding(horizontal = AppSpacing.regular),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state !is ShareLocationUiState.Active) StartBar(label = startLabel(editing), enabled = editing?.canStart == true, loading = editing?.starting == true, onStart = onStart)
    }
}

private fun startLabel(state: ShareLocationUiState.Editing?): String {
    val count = state?.selectedIds?.size ?: 0
    return when {
        state == null || count == 0 -> "Choose who can see"
        state.everyone -> "Share with everyone"
        count == 1 -> "Share with 1 person"
        else -> "Share with $count people"
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.tiny, end = AppSpacing.tiny, bottom = AppSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(content = content)
    }
}

@Composable
private fun StopCard(
    state: ShareLocationUiState.Editing,
    onSelectDuration: (ShareDuration) -> Unit,
    onSelectExact: () -> Unit,
    onExactDate: (LocalDate) -> Unit,
    onExactTime: (LocalTime) -> Unit,
) {
    val expiry = state.expiry
    val options = ShareDuration.entries.map { it.label } + "Custom"
    val selected = when (expiry) {
        is ShareExpiry.After -> ShareDuration.entries.indexOf(expiry.duration)
        is ShareExpiry.At -> options.lastIndex
    }
    Card {
        AppSegmentedControl(
            options = options,
            selectedIndex = selected,
            onSelect = { index -> if (index == options.lastIndex) onSelectExact() else onSelectDuration(ShareDuration.entries[index]) },
            modifier = Modifier.padding(AppSpacing.small),
        )
        when (expiry) {
            is ShareExpiry.After -> {
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                var now by remember { mutableStateOf(LocalTime.now()) }
                LaunchedEffect(lifecycle) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (isActive) {
                            val current = LocalTime.now()
                            now = current
                            delay(60_000L - current.second * 1_000L - current.nano / 1_000_000L)
                        }
                    }
                }
                val endsAt = now.plusMinutes(expiry.duration.minutes).format(DateTimeFormatter.ofPattern("HH:mm"))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.regular, end = AppSpacing.regular, top = AppSpacing.tiny, bottom = AppSpacing.medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Ends", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("around $endsAt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }
            is ShareExpiry.At -> {
                ExactTimeRows(dateTime = expiry.dateTime, onDate = onExactDate, onTime = onExactTime)
                state.expiryError?.let { error ->
                    Text(
                        error,
                        modifier = Modifier.padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.medium),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RecipientsSection(
    state: ShareLocationUiState.Editing,
    onToggleMember: (String) -> Unit,
    onToggleEveryone: () -> Unit,
) {
    SectionLabel(
        "Visible to",
        modifier = Modifier.padding(top = AppSpacing.large),
        trailing = if (state.members.isEmpty()) null else "${state.selectedIds.size} of ${state.members.size}",
    )
    if (state.members.isEmpty()) {
        EmptyMembers()
        return
    }
    Card(
        Modifier
            .weight(1f, fill = false)
            .padding(bottom = AppSpacing.regular),
    ) {
        EveryoneRow(
            state = when {
                state.everyone -> ToggleableState.On
                state.selectedIds.isEmpty() -> ToggleableState.Off
                else -> ToggleableState.Indeterminate
            },
            memberCount = state.members.size,
            onClick = onToggleEveryone,
        )
        LazyColumn {
            itemsIndexed(state.members, key = { _, member -> member.id }) { _, member ->
                InsetDivider()
                MemberRow(
                    member = member,
                    selected = member.id in state.selectedIds,
                    onToggle = { onToggleMember(member.id) },
                )
            }
        }
    }
}

@Composable
private fun InsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = AppSpacing.regular + RowLeadingSize + AppSpacing.medium),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

private val RowLeadingSize = 40.dp

@Composable
private fun EveryoneRow(state: ToggleableState, memberCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .triStateToggleable(state = state, interactionSource = null, indication = null, role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = AppSpacing.regular),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(RowLeadingSize)
                .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Users, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = AppSpacing.medium),
        ) {
            Text("Everyone", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                if (memberCount == 1) "1 person in your family" else "$memberCount people in your family",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SelectionMark(state)
    }
}

@Composable
private fun MemberRow(member: ShareMember, selected: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = selected, interactionSource = null, indication = null, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 60.dp)
            .padding(horizontal = AppSpacing.regular),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(member.name, Modifier.size(RowLeadingSize))
        Text(
            text = member.name,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = AppSpacing.medium),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        SelectionMark(if (selected) ToggleableState.On else ToggleableState.Off)
    }
}

@Composable
private fun SelectionMark(state: ToggleableState) {
    val on = state != ToggleableState.Off
    val fill by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "selection",
    )
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(fill)
            .border(
                width = 1.5.dp,
                color = if (on) Color.Transparent else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            ToggleableState.On -> Icon(Lucide.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            ToggleableState.Indeterminate -> Icon(Lucide.Minus, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            ToggleableState.Off -> Unit
        }
    }
}

@Composable
private fun EmptyMembers() {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppSpacing.large),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.UserPlus, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
            Text(
                "No connected members yet",
                modifier = Modifier.padding(top = AppSpacing.medium),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "Connect with your family first, then share your location with them.",
                modifier = Modifier.padding(top = AppSpacing.tiny),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LoadingBody() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.5f),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ErrorBody(message: String, onRetry: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppSpacing.large),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            AppButton(
                text = "Try again",
                onClick = onRetry,
                modifier = Modifier.padding(top = AppSpacing.medium),
                style = AppButtonStyle.Outlined,
            )
        }
    }
}

@Composable
private fun ActiveShareBody(state: ShareLocationUiState.Active, onStop: () -> Unit, onStopAndStartNew: () -> Unit) {
    val until = state.share.expiresAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    val who = state.recipientNames?.joinToString() ?: "Everyone in your family"
    SectionLabel("You are sharing your location")
    Card {
        Column(Modifier.padding(AppSpacing.regular)) {
            Text("Until $until", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text("Visible to: $who", modifier = Modifier.padding(top = AppSpacing.tiny), style = MaterialTheme.typography.bodyMedium)
            state.stopError?.let {
                Text(it, modifier = Modifier.padding(top = AppSpacing.small), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            AppButton(
                text = "Stop sharing",
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.medium),
                enabled = !state.stopping,
                isLoading = state.stopping,
            )
            AppButton(
                text = "Stop and start new",
                onClick = onStopAndStartNew,
                modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.small),
                style = AppButtonStyle.Outlined,
                enabled = !state.stopping,
            )
        }
    }
}

@Composable
private fun StartBar(label: String, enabled: Boolean, loading: Boolean, onStart: () -> Unit) {
    AppButton(
        text = label,
        onClick = onStart,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.regular, end = AppSpacing.regular, top = AppSpacing.small, bottom = AppSpacing.medium),
        size = AppButtonSize.Large,
        enabled = enabled,
        isLoading = loading,
    )
}

private val previewMembers = listOf(
    ShareMember("member-1", "Mom"),
    ShareMember("member-2", "Dad"),
    ShareMember("member-3", "Emily Johnson"),
    ShareMember("member-4", "Grandma"),
    ShareMember("member-5", "Uncle Ben"),
    ShareMember("member-6", "Aunt Mary"),
    ShareMember("member-7", "Cousin Tom"),
)

@Composable
private fun ScreenPreview(state: ShareLocationUiState) {
    FamilyConnectTheme {
        ShareLocationContent(state, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }
}

@Preview(name = "Quick duration, some picked", showSystemUi = true)
@Composable
private fun ShareLocationPartialPreview() = ScreenPreview(
    ShareLocationUiState.Editing(previewMembers, setOf("member-1", "member-3"), ShareExpiry.After(ShareDuration.M30)),
)

@Preview(name = "Custom time", showSystemUi = true)
@Composable
private fun ShareLocationExactPreview() = ScreenPreview(
    ShareLocationUiState.Editing(
        previewMembers,
        previewMembers.map { it.id }.toSet(),
        ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 18, 45, 30)),
    ),
)

@Preview(name = "No members, large font", showSystemUi = true, fontScale = 1.5f)
@Composable
private fun ShareLocationEmptyPreview() = ScreenPreview(
    ShareLocationUiState.Editing(emptyList(), emptySet(), ShareExpiry.After(ShareDuration.M15)),
)
