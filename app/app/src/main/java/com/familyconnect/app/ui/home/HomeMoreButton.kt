package com.familyconnect.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.HandHelping
import com.composables.icons.lucide.Images
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppIconBadge
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

/** The last button of the map's side bar; its popover opens beside it and keeps the bar visible. */
@Composable
internal fun HomeMoreButton(onAlbums: () -> Unit, onHelp: () -> Unit) {
    val open = remember { MutableTransitionState(false) }
    fun choose(action: () -> Unit) {
        open.targetState = false
        action()
    }
    Box {
        val more = stringResource(R.string.home_more)
        AppIconButton(onClick = { open.targetState = true }, style = AppButtonStyle.Elevated) {
            Icon(Lucide.Ellipsis, more, Modifier.size(22.dp))
        }
        if (open.currentState || open.targetState) {
            Popup(
                popupPositionProvider = BesideAnchor,
                onDismissRequest = { open.targetState = false },
                properties = PopupProperties(focusable = true),
            ) {
                AnimatedVisibility(
                    visibleState = open,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TowardsButton),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TowardsButton),
                ) {
                    Surface(
                        // The popup window clips to its content: the padding leaves room for the shadow.
                        modifier = Modifier.padding(AppSpacing.medium).width(248.dp).semantics { paneTitle = more },
                        shape = AppShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = 6.dp,
                    ) {
                        Column(Modifier.padding(vertical = AppSpacing.small)) {
                            MoreRow(
                                Lucide.Images,
                                stringResource(R.string.home_more_albums),
                                stringResource(R.string.home_more_albums_description),
                            ) { choose(onAlbums) }
                            MoreRow(
                                Lucide.HandHelping,
                                stringResource(R.string.home_more_help),
                                stringResource(R.string.home_more_help_description),
                                highlighted = true,
                            ) { choose(onHelp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, subtitle: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppIconBadge(icon, highlighted = highlighted)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val TowardsButton = TransformOrigin(1f, 0.5f)

/** On the inner side of the anchor, centered on it, and kept inside the window. */
private object BesideAnchor : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left - popupContentSize.width else anchorBounds.right
        val y = anchorBounds.center.y - popupContentSize.height / 2
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
