package com.familyconnect.app.common.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.model.AppButtonStyle
import com.familyconnect.app.model.AppDialogConfirmStyle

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

@Composable
fun AppAlertDialog(
    title: String,
    text: String,
    confirmText: String = "OK",
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
    dismissText: String = "Cancel",
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
) {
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
        dismissText = dismissText,
        onDismiss = null,
        confirmStyle = if (destructive) {
            AppDialogConfirmStyle.Destructive
        } else {
            AppDialogConfirmStyle.Primary
        },
        confirmEnabled = confirmEnabled,
    )
}
