package com.familyconnect.app.ui.home.share

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Navigation
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.model.AppButtonStyle

@Composable
internal fun ShareLocationButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSharing: Boolean = false,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f),
    ) {
        AppIconButton(
            onClick = onClick,
            modifier = Modifier.semantics {
                contentDescription = if (isSharing) "Sharing location. Edit or stop" else "Share my location"
            },
            style = if (isSharing) AppButtonStyle.Primary else AppButtonStyle.Elevated,
        ) {
            Icon(Lucide.Navigation, contentDescription = null, modifier = Modifier.size(22.dp))
        }
    }
}
