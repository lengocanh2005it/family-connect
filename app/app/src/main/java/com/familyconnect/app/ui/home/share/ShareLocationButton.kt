package com.familyconnect.app.ui.home.share

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.familyconnect.app.R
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
    isBusy: Boolean = false,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f),
    ) {
        val description = stringResource(when {
            isBusy && isSharing -> R.string.share_button_stopping
            isBusy -> R.string.share_button_starting
            isSharing -> R.string.share_button_stop
            else -> R.string.share_button_start
        })
        AppIconButton(
            onClick = onClick,
            modifier = Modifier.semantics {
                contentDescription = description
            },
            style = AppButtonStyle.Elevated,
            enabled = !isBusy,
            isLoading = isBusy,
        ) {
            if (isSharing) {
                Box(
                    Modifier
                        .size(20.dp)
                        .padding(3.dp)
                        .background(MaterialTheme.colorScheme.error, RoundedCornerShape(3.dp)),
                )
            } else {
                Icon(Lucide.Navigation, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
    }
}
