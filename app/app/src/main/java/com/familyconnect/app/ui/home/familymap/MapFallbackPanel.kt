package com.familyconnect.app.ui.home.familymap

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPinOff
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppButtonSize
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme

private val FallbackBadgeSize = 40.dp
private val FallbackIconSize = 22.dp

@Composable
internal fun MapFallbackPanel(
    state: FamilyMapUiState,
    selectedUserId: String?,
    onSelect: (String) -> Unit,
    onRetryMap: () -> Unit,
    onRetryLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().widthIn(max = MemberCardMaxWidth),
        shape = AppShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(AppSpacing.regular),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            Box(
                modifier = Modifier.size(FallbackBadgeSize).clip(AppShapes.small)
                    .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.MapPinOff, null, Modifier.size(FallbackIconSize), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.map_unavailable), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = stringResource(R.string.showing_family_as_list),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppButton(text = stringResource(R.string.retry_map), onClick = onRetryMap, style = AppButtonStyle.Text, size = AppButtonSize.Small)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        when (state) {
            FamilyMapUiState.Loading ->
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(AppSpacing.regular))
            FamilyMapUiState.Error -> LoadError(onRetryLoad)
            is FamilyMapUiState.Content ->
                if (state.members.isEmpty()) EmptyFamily()
                else FamilyMemberList(
                    members = state.members,
                    selectedUserId = selectedUserId,
                    onSelect = onSelect,
                    showCoordinates = true,
                )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 520)
@Composable
private fun MapFallbackPanelPreview() {
    FamilyConnectTheme {
        MapFallbackPanel(
            state = FamilyMapUiState.Content(PreviewMembers),
            selectedUserId = PreviewMembers.first().userId,
            onSelect = {},
            onRetryMap = {},
            onRetryLoad = {},
            modifier = Modifier.padding(AppSpacing.regular),
        )
    }
}
