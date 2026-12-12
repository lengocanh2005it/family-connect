package com.familyconnect.app.ui.common.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle

private val AppButtonSize.iconSize
    get() = when (this) {
        AppButtonSize.Small -> 18.dp
        AppButtonSize.Medium -> 20.dp
        AppButtonSize.Large -> 24.dp
    }

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppButtonStyle = AppButtonStyle.Primary,
    size: AppButtonSize = AppButtonSize.Medium,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (style == AppButtonStyle.TextOnly) {
        TextOnlyAppButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled && !isLoading)
        return
    }
    AppButtonContainer(onClick, modifier, style, size, enabled, isLoading) {
        if (isLoading) ButtonProgress(size) else leadingIcon?.let { ButtonIcon(size, it) }
        Text(
            text,
            style = when (size) {
                AppButtonSize.Small -> MaterialTheme.typography.labelMedium
                AppButtonSize.Medium -> MaterialTheme.typography.labelLarge
                AppButtonSize.Large -> MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp)
            },
            modifier = Modifier.weight(1f, fill = false),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (!isLoading) trailingIcon?.let { ButtonIcon(size, it) }
    }
}

@Composable
private fun TextOnlyAppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        ),
    )
}

@Composable
fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppButtonStyle = AppButtonStyle.Text,
    size: AppButtonSize = AppButtonSize.Medium,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val iconButtonStyle = if (style == AppButtonStyle.TextOnly) AppButtonStyle.Text else style
    AppButtonContainer(
        onClick = onClick,
        modifier = modifier,
        style = iconButtonStyle,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        iconOnly = true,
    ) {
        if (isLoading) ButtonProgress(size) else ButtonIcon(size, icon)
    }
}

@Composable
private fun ButtonIcon(size: AppButtonSize, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(size.iconSize),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        content()
    }
}

@Composable
private fun ButtonProgress(size: AppButtonSize) {
    CircularProgressIndicator(
        modifier = Modifier.size(size.iconSize),
        color = LocalContentColor.current,
        strokeWidth = 2.dp,
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun AppButtonContainer(
    onClick: () -> Unit,
    modifier: Modifier,
    style: AppButtonStyle,
    size: AppButtonSize,
    enabled: Boolean,
    isLoading: Boolean,
    iconOnly: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressFraction by animateFloatAsState(
        targetValue = if (style != AppButtonStyle.TextOnly && isPressed && enabled && !isLoading) 1f else 0f,
        animationSpec = tween(durationMillis = 100),
        label = "buttonPress",
    )
    val colors = MaterialTheme.colorScheme
    val containerColor = when (style) {
        AppButtonStyle.Primary -> colors.primary
        AppButtonStyle.Secondary -> colors.secondaryContainer
        AppButtonStyle.Outlined, AppButtonStyle.Text, AppButtonStyle.TextOnly -> Color.Transparent
        AppButtonStyle.Elevated -> colors.surfaceContainerLowest
        AppButtonStyle.Destructive -> colors.error
    }
    val contentColor = when (style) {
        AppButtonStyle.Primary -> colors.onPrimary
        AppButtonStyle.Secondary -> colors.onSecondaryContainer
        AppButtonStyle.Outlined, AppButtonStyle.Text, AppButtonStyle.TextOnly, AppButtonStyle.Elevated -> colors.primary
        AppButtonStyle.Destructive -> colors.onError
    }
    val isTransparent = style == AppButtonStyle.Outlined || style == AppButtonStyle.Text || style == AppButtonStyle.TextOnly
    val height = if (style == AppButtonStyle.TextOnly) 0.dp else if (size == AppButtonSize.Large) 56.dp else 48.dp
    val padding = when (size) {
        AppButtonSize.Small -> if (style == AppButtonStyle.TextOnly) PaddingValues(0.dp) else PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        AppButtonSize.Medium -> if (style == AppButtonStyle.TextOnly) PaddingValues(0.dp) else PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        AppButtonSize.Large -> if (style == AppButtonStyle.TextOnly) PaddingValues(0.dp) else PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    }
    val retainColors = enabled && isLoading
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        Button(
            onClick = onClick,
            modifier = modifier
                .graphicsLayer {
                    scaleX = 1f - 0.04f * pressFraction
                    scaleY = 1f - 0.04f * pressFraction
                    translationY = 2.dp.toPx() * pressFraction
                }
                .then(if (iconOnly) Modifier.size(height) else Modifier.defaultMinSize(minHeight = height)),
            enabled = enabled && !isLoading,
            interactionSource = interactionSource,
            shape = AppShapes.pill,
            contentPadding = if (iconOnly) PaddingValues(0.dp) else padding,
            colors = ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = when {
                    retainColors -> containerColor
                    isTransparent -> Color.Transparent
                    else -> colors.onSurface.copy(alpha = 0.12f)
                },
                disabledContentColor = if (retainColors) contentColor else colors.onSurface.copy(alpha = 0.38f),
            ),
            border = if (style == AppButtonStyle.Outlined) BorderStroke(
                1.dp, if (enabled) colors.outline else colors.onSurface.copy(alpha = 0.12f),
            ) else null,
            elevation = if (style == AppButtonStyle.Elevated) {
                ButtonDefaults.elevatedButtonElevation(pressedElevation = 0.dp)
            } else null,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(when (size) {
                    AppButtonSize.Small -> 6.dp
                    AppButtonSize.Medium -> 8.dp
                    AppButtonSize.Large -> 10.dp
                }),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}
