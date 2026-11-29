package com.familyconnect.app.ui.home.familymap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepositoryImpl
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme
import java.util.Locale

private val MemberListMaxHeight = 420.dp
private val MemberRowMinHeight = 64.dp
private val RowLeadingSize = 40.dp
private const val DIMMED_ALPHA = 0.5f

@Composable
internal fun FamilyMemberList(
    members: List<MemberPin>,
    selectedUserId: String?,
    onSelect: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    showCoordinates: Boolean = false,
) {
    LazyColumn(modifier = modifier.fillMaxWidth().heightIn(max = MemberListMaxHeight)) {
        itemsIndexed(members.sortedBy { it.freshness.ordinal }, key = { _, pin -> pin.userId }) { index, pin ->
            if (index > 0) InsetDivider()
            MemberRow(
                pin = pin,
                selected = pin.userId == selectedUserId,
                showCoordinates = showCoordinates,
                onClick = onSelect?.let { select -> { select(pin.userId) } },
            )
        }
    }
}

@Composable
private fun MemberRow(
    pin: MemberPin,
    selected: Boolean,
    showCoordinates: Boolean,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow) else Modifier)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .heightIn(min = MemberRowMinHeight)
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        val dimmed = Modifier.alpha(if (pin.freshness == Freshness.NOT_SHARING) DIMMED_ALPHA else 1f)
        AppAvatar(pin.displayName, dimmed.size(RowLeadingSize))
        Column(dimmed.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = pin.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pin.statusLine(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (showCoordinates) {
                pin.coordinates()?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        FreshnessBadge(pin.freshness)
    }
}

@Composable
private fun InsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = AppSpacing.regular + RowLeadingSize + AppSpacing.medium),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

private fun MemberPin.coordinates(): String? {
    if (!showsOnMap) return null
    val latitude = latitude ?: return null
    val longitude = longitude ?: return null
    return String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}

@Composable
internal fun LoadError(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        Text("Couldn't load your family's locations.", style = MaterialTheme.typography.bodyMedium)
        AppButton(text = "Try again", onClick = onRetry, style = AppButtonStyle.Text)
    }
}

@Composable
internal fun EmptyFamily() {
    Text(
        text = "No one in your family yet. Invite someone to see them here.",
        modifier = Modifier.padding(AppSpacing.regular),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 520)
@Composable
private fun FamilyMemberListPreview() {
    FamilyConnectTheme {
        FamilyMemberList(
            members = FamilyMapRepositoryImpl.SAMPLE_MEMBERS,
            selectedUserId = FamilyMapRepositoryImpl.SAMPLE_MEMBERS.first().userId,
            onSelect = {},
            modifier = Modifier.padding(vertical = AppSpacing.regular),
        )
    }
}
