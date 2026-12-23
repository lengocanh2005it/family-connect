package com.familyconnect.app.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppPasswordField
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LanguagePicker
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType

@Composable
internal fun LoginScreen(vm: LoginViewModel, onSignUp: () -> Unit) {
    val email by vm.email.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val password = vm.password
    val focusManager = LocalFocusManager.current
    val toast = LocalAppToastState.current
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val signIn = {
        focusManager.clearFocus()
        vm.signIn()
    }
    // Resolve the error message outside LaunchedEffect (which is not @Composable)
    val errorMessage = (state as? LoginUiState.Failed)?.error?.let { error ->
        // We can't call @Composable functions here, so resolve manually
        when (error) {
            is com.familyconnect.app.core.network.ApiError.Unauthorized -> context.getString(R.string.signin_error_unauthorized)
            is com.familyconnect.app.core.network.ApiError.Network -> context.getString(R.string.signin_error_network)
            is com.familyconnect.app.core.network.ApiError.AppUpdateRequired -> context.getString(R.string.signin_error_update)
            is com.familyconnect.app.core.network.ApiError.Storage -> context.getString(R.string.signin_error_storage)
            is com.familyconnect.app.core.network.ApiError.Validation -> context.getString(R.string.signin_error_validation)
            else -> context.getString(R.string.signin_error_general)
        }
    }
    LaunchedEffect(state) {
        val failed = state as? LoginUiState.Failed ?: return@LaunchedEffect
        toast.show(errorMessage ?: context.getString(R.string.signin_error_general), type = AppToastType.Error)
        vm.errorShown()
    }

    Box(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to colors.secondary.copy(alpha = 0.8f),
                0.6f to colors.background,
                1f to colors.background,
            ),
        )
            .safeDrawingPadding()
            .imePadding()
            .padding(top = AppSpacing.large),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.screen, vertical = AppSpacing.regular),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.large),
        ) {
            Image(
                painter = painterResource(R.drawable.img_signin),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().scale(1.2f)
            )
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                Text(
                    stringResource(R.string.signin_title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.signin_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                AppTextField(
                    value = email,
                    onValueChange = vm::updateEmail,
                    placeholder = stringResource(R.string.signin_email),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    leadingIcon = { Icon(Lucide.Mail, contentDescription = null, modifier = Modifier.size(20.dp)) },
                )
                AppPasswordField(
                    value = password,
                    onValueChange = vm::updatePassword,
                    placeholder = stringResource(R.string.signin_password),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { signIn() }),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                AppButton(
                    text = stringResource(R.string.signin_button),
                    onClick = signIn,
                    modifier = Modifier.fillMaxWidth(),
                    size = AppButtonSize.Large,
                    isLoading = state == LoginUiState.Submitting,
                    trailingIcon = { Icon(Lucide.ArrowRight, contentDescription = null) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.signin_no_account), style = MaterialTheme.typography.bodyMedium)
                    AppButton(
                        text = stringResource(R.string.signin_sign_up),
                        onClick = onSignUp,
                        style = AppButtonStyle.Text,
                    )
                }
            }
            LanguagePicker()
        }
    }
}
