package com.familyconnect.app.auth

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.familyconnect.app.R
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppButtonSize
import com.familyconnect.app.common.components.AppButtonStyle
import com.familyconnect.app.common.components.AppPasswordField
import com.familyconnect.app.common.components.AppTextField
import com.familyconnect.app.common.components.LocalAppToastState
import com.familyconnect.app.common.theme.AppSpacing

@Composable
fun LoginScreen(onSignIn: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val toast = LocalAppToastState.current
    val colors = MaterialTheme.colorScheme
    val signIn = {
        focusManager.clearFocus()
        onSignIn()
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
                painter = painterResource(R.drawable.ig_signin),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().scale(1.2f)
            )
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                Text(
                    "Your family,\nalways close.",
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 34.sp,
                    lineHeight = 39.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Share everyday moments and stay connected, wherever life takes you.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                AppTextField(
                    value = email,
                    onValueChange = { email = it },
                    placeholder = "Email",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    leadingIcon = { Icon(Lucide.Mail, contentDescription = null, modifier = Modifier.size(20.dp)) },
                )
                AppPasswordField(
                    value = password,
                    onValueChange = { password = it },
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
