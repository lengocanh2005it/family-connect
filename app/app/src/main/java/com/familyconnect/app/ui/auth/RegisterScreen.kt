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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.User
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppPasswordField
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.components.AppTextField
import com.familyconnect.app.ui.common.components.LanguagePicker
import com.familyconnect.app.ui.common.components.LocalAppToastState
import com.familyconnect.app.ui.common.model.AppButtonSize
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.model.resolve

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
    val context = LocalContext.current
    val register = {
        focusManager.clearFocus()
        vm.register()
    }

    // Resolve field error messages using AuthMessages
    val displayNameError = errors.displayName?.message()?.resolve()
    val emailError = errors.email?.message()?.resolve()
    val passwordError = errors.password?.message()?.resolve()

    // Resolve the failed error message using AuthMessages
    val failedErrorMessage = (state as? RegisterUiState.Failed)?.error?.registerMessage()?.resolve(context)

    LaunchedEffect(state) {
        when (val current = state) {
            is RegisterUiState.Registered -> onRegistered(current.email)
            is RegisterUiState.Failed -> {
                toast.show(failedErrorMessage ?: context.getString(R.string.register_error_general), type = AppToastType.Error)
                vm.errorShown()
            }
            else -> Unit
        }
    }

    AppScreenLayout(stringResource(R.string.register_title), onBack) {
        item {
            AppTextField(
                value = displayName,
                onValueChange = vm::updateDisplayName,
                placeholder = stringResource(R.string.register_name),
                modifier = Modifier.fillMaxWidth(),
                error = displayNameError,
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
                placeholder = stringResource(R.string.register_email),
                modifier = Modifier.fillMaxWidth(),
                error = emailError,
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
                placeholder = stringResource(R.string.register_password),
                modifier = Modifier.fillMaxWidth(),
                error = passwordError,
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { register() }),
            )
        }
        item {
            Text(
                stringResource(R.string.register_passphrase_hint, AuthFieldRules.PASSWORD_MIN),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppButton(
                text = stringResource(R.string.register_button),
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
                Text(stringResource(R.string.register_have_account), style = MaterialTheme.typography.bodyMedium)
                AppButton(text = stringResource(R.string.register_sign_in), onClick = onBack, style = AppButtonStyle.Text)
            }
        }
        item {
            LanguagePicker()
        }
    }
}
