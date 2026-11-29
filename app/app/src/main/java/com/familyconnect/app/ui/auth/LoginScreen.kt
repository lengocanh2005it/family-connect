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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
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
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType

@Composable
internal fun LoginScreen(vm: LoginViewModel) {
    val email by vm.email.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val password = vm.password
    val focusManager = LocalFocusManager.current
    val toast = LocalAppToastState.current
    val colors = MaterialTheme.colorScheme
    val signIn = {
        focusManager.clearFocus()
        vm.signIn()
    }
    LaunchedEffect(state) {
        val failed = state as? LoginUiState.Failed ?: return@LaunchedEffect
        toast.show(failed.error.loginMessage(), type = AppToastType.Error)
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
                    "Your people,\nalways close.",
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 34.sp,
                    lineHeight = 39.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                AppTextField(
                    value = email,
                    onValueChange = vm::updateEmail,
                    placeholder = "Email",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    leadingIcon = { Icon(Lucide.Mail, contentDescription = null, modifier = Modifier.size(20.dp)) },
                )
                AppPasswordField(
                    value = password,
                    onValueChange = vm::updatePassword,
                    placeholder = "Password",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { signIn() }),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                AppButton(
                    text = "Sign in",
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
                    Text("No account yet?", style = MaterialTheme.typography.bodyMedium)
                    AppButton(
                        text = "Sign up",
                        onClick = { toast.show("Registration will be available soon.") },
                        style = AppButtonStyle.Text,
                    )
                }
            }
        }
    }
}

private fun ApiError.loginMessage(): String = when (this) {
    ApiError.Unauthorized -> "Email or password is incorrect."
    ApiError.Network -> "Cannot reach the server. Check your connection and try again."
    ApiError.AppUpdateRequired -> "Please update the app to continue."
    is ApiError.Validation -> "Please check your email and password."
    else -> "Unable to sign in. Please try again."
}
