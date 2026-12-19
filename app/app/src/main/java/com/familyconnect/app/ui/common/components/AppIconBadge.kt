package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A decorative icon in a circle; [highlighted] uses the accent color. */
@Composable
internal fun AppIconBadge(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 40.dp, highlighted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.size(size).background(if (highlighted) colors.secondaryContainer else colors.surfaceContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(size / 2),
            tint = if (highlighted) colors.onSecondaryContainer else colors.onSurfaceVariant,
        )
    }
}
