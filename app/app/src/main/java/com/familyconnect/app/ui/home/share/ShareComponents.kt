package com.familyconnect.app.ui.home.share

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import com.familyconnect.app.R
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.UserPlus
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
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
internal fun ShareCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun ColumnScope.RecipientsSection(
    members: List<ShareMember>,
    selectedIds: Set<String>,
    everyone: Boolean,
    onToggleMember: (String) -> Unit,
    onToggleEveryone: () -> Unit,
    losingAccess: Set<String> = emptySet(),
) {
    SectionLabel(
        stringResource(R.string.share_visible_to),
        modifier = Modifier.padding(top = AppSpacing.large),
        trailing = if (members.isEmpty()) null else stringResource(R.string.share_selected_count, members.count { it.id in selectedIds }, members.size),
    )
    if (members.isEmpty()) {
        EmptyMembers()
        return
    }
    ShareCard(
        Modifier
            .weight(1f, fill = false)
            .padding(bottom = AppSpacing.regular),
    ) {
        EveryoneRow(
            state = when {
                everyone -> ToggleableState.On
                selectedIds.isEmpty() -> ToggleableState.Off
                else -> ToggleableState.Indeterminate
            },
            memberCount = members.size,
            onClick = onToggleEveryone,
        )
        LazyColumn {
            itemsIndexed(members, key = { _, member -> member.id }) { _, member ->
                InsetDivider()
                MemberRow(
                    member = member,
                    selected = member.id in selectedIds,
                    losingAccess = member.id in losingAccess,
                    onToggle = { onToggleMember(member.id) },
                )
            }
        }
    }
}

@Composable
internal fun InsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = AppSpacing.regular + RowLeadingSize + AppSpacing.medium),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

private val RowLeadingSize = 40.dp

@Composable
internal fun EveryoneRow(state: ToggleableState, memberCount: Int, onClick: () -> Unit) {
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
            Text(stringResource(R.string.share_everyone), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                pluralStringResource(R.plurals.share_people_in_family, memberCount, memberCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SelectionMark(state)
    }
}

@Composable
internal fun MemberRow(member: ShareMember, selected: Boolean, onToggle: () -> Unit, losingAccess: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = selected, interactionSource = null, indication = null, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 60.dp)
            .padding(horizontal = AppSpacing.regular),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(member.name, Modifier.size(RowLeadingSize), member.id)
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = member.name,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AnimatedVisibility(visible = losingAccess, enter = fadeIn(), exit = fadeOut()) {
                LosingAccessTag(Modifier.padding(start = AppSpacing.small))
            }
        }
        SelectionMark(if (selected) ToggleableState.On else ToggleableState.Off)
    }
}

@Composable
private fun LosingAccessTag(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.share_will_lose_access),
        modifier = modifier
            .background(MaterialTheme.colorScheme.errorContainer, CircleShape)
            .padding(horizontal = AppSpacing.small, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
        maxLines = 1,
    )
}

@Composable
internal fun SelectionMark(state: ToggleableState) {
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
internal fun EmptyMembers() {
    ShareCard {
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
                stringResource(R.string.share_no_connected_members),
                modifier = Modifier.padding(top = AppSpacing.medium),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.share_connect_first),
                modifier = Modifier.padding(top = AppSpacing.tiny),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun LoadingBody() {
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
internal fun ErrorBody(message: String, onRetry: () -> Unit) {
    ShareCard {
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
                text = stringResource(R.string.try_again),
                onClick = onRetry,
                modifier = Modifier.padding(top = AppSpacing.medium),
                style = AppButtonStyle.Outlined,
            )
        }
    }
}

@Composable
internal fun PrimaryActionBar(label: String, enabled: Boolean, onStart: () -> Unit) {
    AppButton(
        text = label,
        onClick = onStart,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.regular, end = AppSpacing.regular, top = AppSpacing.small, bottom = AppSpacing.medium),
        size = AppButtonSize.Large,
        enabled = enabled,
    )
}
