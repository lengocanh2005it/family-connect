package com.familyconnect.app.ui.common.theme

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** The page background: a soft glow of the sign-in screen's yellow at the top, fading into the plain colour. */
@Composable
internal fun Modifier.appBackground(): Modifier {
    val glow = MaterialTheme.colorScheme.secondaryContainer
    val height = with(LocalDensity.current) { 260.dp.toPx() }
    return background(MaterialTheme.colorScheme.background)
        .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.3f), glow.copy(alpha = 0f)), endY = height))
}
