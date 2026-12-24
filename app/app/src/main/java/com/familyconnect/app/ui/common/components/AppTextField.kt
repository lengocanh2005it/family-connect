package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    trailingPadding: Dp = 16.dp,
    trailingTextOffset: Dp = 0.dp,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The field itself is announced with the label, so the visible text is not read twice.
        if (label != null) Text(
            label,
            modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CompactTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            description = label ?: placeholder,
            errorMessage = error,
            enabled = enabled,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            trailingPadding = trailingPadding,
            trailingTextOffset = trailingTextOffset,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
        )
        if (error != null) Text(
            error,
            modifier = Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

}

@Composable
fun AppPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: @Composable (() -> Unit)? = {
        Icon(
            Lucide.Lock,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    },
) {
    var isPasswordVisible by rememberSaveable { mutableStateOf(false) }

    AppTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        error = error,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = if (isPasswordVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        leadingIcon = leadingIcon,
        trailingPadding = 4.dp,
        trailingIcon = {
            AppIconButton(
                onClick = { isPasswordVisible = !isPasswordVisible },
                enabled = enabled,
        ) {
            Icon(
                imageVector = if (isPasswordVisible) Lucide.EyeOff else Lucide.Eye,
                contentDescription = stringResource(if (isPasswordVisible) R.string.common_hide_password else R.string.common_show_password),
                modifier = Modifier.size(18.dp),
                )
            }
        },
    )
}

@Composable
fun AppSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    trailingPadding: Dp = 16.dp,
    trailingTextOffset: Dp = 0.dp,
) {
    CompactTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        trailingPadding = trailingPadding,
        trailingTextOffset = trailingTextOffset,
    )
}

@Composable
private fun CompactTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    description: String = placeholder,
    errorMessage: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    trailingPadding: Dp = 16.dp,
    trailingTextOffset: Dp = 0.dp,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
) {
    val colors = MaterialTheme.colorScheme
    val shape = if (singleLine) AppShapes.pill else AppShapes.small
    val containerColor = if (enabled) {
        lerp(colors.surfaceContainerLow, colors.surfaceVariant, 0.5f)
    } else colors.onSurface.copy(alpha = 0.04f)
    val iconColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        errorMessage != null -> colors.error
        else -> colors.onSurfaceVariant
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth()
            .semantics {
                contentDescription = description
                if (errorMessage != null) error(errorMessage)
            }
            .background(containerColor, shape)
            .then(if (enabled && errorMessage != null) Modifier.border(1.dp, colors.error, shape) else Modifier),
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
        ),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(if (errorMessage != null) colors.error else colors.primary),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .padding(
                    start = if (leadingIcon != null) 16.dp else 20.dp,
                        end = if (trailingIcon != null) trailingPadding else 20.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides iconColor) {
                    leadingIcon?.invoke()
                }
                Box(
                    Modifier.weight(1f)
                        .graphicsLayer { translationX = trailingTextOffset.toPx() }
                        .padding(vertical = 10.dp),
                ) {
                    if (value.isEmpty()) Text(
                        placeholder,
                        modifier = Modifier.clearAndSetSemantics { },
                        color = colors.onSurfaceVariant.copy(alpha = if (enabled) 0.94f else 0.38f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    innerTextField()
                }
                CompositionLocalProvider(LocalContentColor provides iconColor) {
                    trailingIcon?.invoke()
                }
            }
        },
    )
}
