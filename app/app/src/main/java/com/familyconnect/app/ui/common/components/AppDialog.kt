package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppDialogConfirmStyle

@Composable
fun AppDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    confirmStyle: AppDialogConfirmStyle = AppDialogConfirmStyle.Primary,
    confirmEnabled: Boolean = true,
    illustration: Painter? = null,
) {
    require(title.isNotBlank()) { "Dialog title must not be blank" }
    require(text.isNotBlank()) { "Dialog text must not be blank" }
    require(confirmText.isNotBlank()) { "Confirm action label must not be blank" }
    if (dismissText != null) require(dismissText.isNotBlank()) {
        "Dismiss action label must not be blank"
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0.2f) }

        if (illustration != null) {
            IllustratedDialogCard(
                illustration = illustration,
                title = title,
                text = text,
                confirmText = confirmText,
                onConfirm = onConfirm,
                onDismissRequest = onDismissRequest,
                modifier = modifier,
                dismissText = dismissText,
                onDismiss = onDismiss,
                confirmStyle = confirmStyle,
                confirmEnabled = confirmEnabled,
            )
            return@Dialog
        }

        Surface(
            modifier = modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 328.dp)
                .fillMaxWidth(),
            shape = AppShapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 0.dp,
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                if (dismissText == null) {
                    AppButton(
                        text = confirmText,
                        onClick = onConfirm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                        style = when (confirmStyle) {
                            AppDialogConfirmStyle.Primary -> AppButtonStyle.Primary
                            AppDialogConfirmStyle.Destructive -> AppButtonStyle.Destructive
                        },
                        enabled = confirmEnabled,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppButton(
                            text = confirmText,
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f),
                            style = when (confirmStyle) {
                                AppDialogConfirmStyle.Primary -> AppButtonStyle.Primary
                                AppDialogConfirmStyle.Destructive -> AppButtonStyle.Destructive
                            },
                            enabled = confirmEnabled,
                        )
                        AppButton(
                            text = dismissText,
                            onClick = {
                                onDismiss?.invoke()
                                onDismissRequest()
                            },
                            modifier = Modifier.weight(1f),
                            style = AppButtonStyle.Outlined,
                        )
                    }
                }
            }
        }
    }
}

private val HumpHeight = 36.dp
private val HumpHalfWidth = 92.dp
private val BadgeSize = 92.dp

private class HumpCardShape(private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        with(density) {
            val top = HumpHeight.toPx()
            val half = HumpHalfWidth.toPx()
            val r = corner.toPx().coerceAtMost((size.height - top) / 2)
            val cx = size.width / 2
            val path = Path().apply {
                moveTo(0f, top + r)
                arcTo(Rect(0f, top, 2 * r, top + 2 * r), 180f, 90f, false)
                lineTo(cx - half, top)
                cubicTo(cx - half * 0.45f, top, cx - half * 0.5f, 0f, cx, 0f)
                cubicTo(cx + half * 0.5f, 0f, cx + half * 0.45f, top, cx + half, top)
                lineTo(size.width - r, top)
                arcTo(Rect(size.width - 2 * r, top, size.width, top + 2 * r), 270f, 90f, false)
                lineTo(size.width, size.height - r)
                arcTo(Rect(size.width - 2 * r, size.height - 2 * r, size.width, size.height), 0f, 90f, false)
                lineTo(r, size.height)
                arcTo(Rect(0f, size.height - 2 * r, 2 * r, size.height), 90f, 90f, false)
                close()
            }
            Outline.Generic(path)
        }
}

@Composable
private fun IllustratedDialogCard(
    illustration: Painter,
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    dismissText: String?,
    onDismiss: (() -> Unit)?,
    confirmStyle: AppDialogConfirmStyle,
    confirmEnabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 328.dp)
            .fillMaxWidth(),
        shape = HumpCardShape(24.dp),
        color = colors.surfaceContainerLowest,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(BadgeSize)
                        .background(colors.primaryContainer.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = illustration,
                        contentDescription = null,
                        modifier = Modifier.size(60.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                AppButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    style = when (confirmStyle) {
                        AppDialogConfirmStyle.Primary -> AppButtonStyle.Primary
                        AppDialogConfirmStyle.Destructive -> AppButtonStyle.Destructive
                    },
                    enabled = confirmEnabled,
                )
                if (dismissText != null) {
                    AppButton(
                        text = dismissText,
                        onClick = {
                            onDismiss?.invoke()
                            onDismissRequest()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        style = AppButtonStyle.Text,
                    )
                }
            }
            IconButton(
                onClick = onDismissRequest,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = HumpHeight + 4.dp, end = 4.dp),
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(R.string.close),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier
                        .size(32.dp)
                        .background(colors.surfaceContainerHigh, CircleShape)
                        .padding(8.dp),
                )
            }
        }
    }
}

@Composable
fun AppAlertDialog(
    title: String,
    text: String,
    confirmText: String? = null,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedConfirmText = confirmText ?: stringResource(R.string.common_ok)
    AppDialog(
        title = title,
        text = text,
        confirmText = resolvedConfirmText,
        onConfirm = {
            onConfirm()
            onDismissRequest()
        },
        onDismissRequest = onDismissRequest,
        modifier = modifier,
    )
}

@Composable
fun AppConfirmationDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    illustration: Painter? = null,
) {
    val resolvedDismissText = dismissText ?: stringResource(R.string.common_cancel)
    AppDialog(
        title = title,
        text = text,
        confirmText = confirmText,
        onConfirm = {
            onConfirm()
            onDismissRequest()
        },
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        dismissText = resolvedDismissText,
        onDismiss = null,
        confirmStyle = if (destructive) {
            AppDialogConfirmStyle.Destructive
        } else {
            AppDialogConfirmStyle.Primary
        },
        confirmEnabled = confirmEnabled,
        illustration = illustration,
    )
}
