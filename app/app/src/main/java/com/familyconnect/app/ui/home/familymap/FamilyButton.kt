package com.familyconnect.app.ui.home.familymap

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppSpacing
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme

private val FamilyBadgeSize = 20.dp
private val FamilyBadgeBorder = 2.dp

@Composable
internal fun FamilyButton(liveCount: Int, onClick: () -> Unit) {
    val description = stringResource(R.string.family_locations_accessibility, liveCount)
    Box {
        AppIconButton(
            onClick = onClick,
            style = AppButtonStyle.Elevated,
            modifier = Modifier.semantics { contentDescription = description },
        ) {
            Icon(Lucide.Users, null, Modifier.size(22.dp))
        }
        if (liveCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(FamilyBadgeSize)
                    .background(MaterialTheme.colorScheme.secondary, CircleShape)
                    .border(FamilyBadgeBorder, MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$liveCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondary,
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FamilyButtonPreview() {
    FamilyConnectTheme {
        Row(
            modifier = Modifier.padding(AppSpacing.regular),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FamilyButton(liveCount = 3, onClick = {})
            FamilyButton(liveCount = 0, onClick = {})
        }
    }
}
