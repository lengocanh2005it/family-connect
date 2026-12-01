package com.familyconnect.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.User
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppPasswordField
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType

@Composable
internal fun RegisterScreen(vm: RegisterViewModel, onBack: () -> Unit, onRegistered: (email: String) -> Unit) {
    val email by vm.email.collectAsStateWithLifecycle()
    val displayName by vm.displayName.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val password = vm.password
    val errors = (state as? RegisterUiState.Editing)?.errors ?: RegisterFieldErrors()
    val submitting = state == RegisterUiState.Submitting
    val focusManager = LocalFocusManager.current
    val toast = LocalAppToastState.current
    val register = {
        focusManager.clearFocus()
        vm.register()
    }
    LaunchedEffect(state) {
        when (val current = state) {
            is RegisterUiState.Registered -> onRegistered(current.email)
            is RegisterUiState.Failed -> {
                toast.show(current.error.registerMessage(), type = AppToastType.Error)
                vm.errorShown()
            }
            else -> Unit
        }
    }

    AppScreenLayout("Create account", onBack) {
        item {
            AppTextField(
                value = displayName,
                onValueChange = vm::updateDisplayName,
                placeholder = "Your name",
                modifier = Modifier.fillMaxWidth(),
                error = errors.displayName?.message(),
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                leadingIcon = { Icon(Lucide.User, contentDescription = null, modifier = Modifier.size(20.dp)) },
            )
        }
        item {
            AppTextField(
                value = email,
                onValueChange = vm::updateEmail,
                placeholder = "Email",
                modifier = Modifier.fillMaxWidth(),
                error = errors.email?.message(),
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                leadingIcon = { Icon(Lucide.Mail, contentDescription = null, modifier = Modifier.size(20.dp)) },
            )
        }
        item {
            AppPasswordField(
                value = password,
                onValueChange = vm::updatePassword,
                placeholder = "Password (at least ${AuthFieldRules.PASSWORD_MIN} characters)",
                modifier = Modifier.fillMaxWidth(),
                error = errors.password?.message(),
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { register() }),
            )
        }
        item {
            Text(
                "A long passphrase is easier to remember. Spaces are allowed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppButton(
                text = "Create account",
                onClick = register,
                modifier = Modifier.fillMaxWidth(),
                size = AppButtonSize.Large,
                isLoading = submitting,
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Already have an account?", style = MaterialTheme.typography.bodyMedium)
                AppButton(text = "Sign in", onClick = onBack, style = AppButtonStyle.Text)
            }
        }
    }
}
