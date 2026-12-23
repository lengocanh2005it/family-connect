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

    // Resolve all strings at the top (composable context)
    val title = stringResource(R.string.register_title)
    val namePlaceholder = stringResource(R.string.register_name)
    val emailPlaceholder = stringResource(R.string.register_email)
    val passwordPlaceholder = stringResource(R.string.register_password)
    val passphraseHint = stringResource(R.string.register_passphrase_hint)
    val createAccountButton = stringResource(R.string.register_button)
    val haveAccountText = stringResource(R.string.register_have_account)
    val signInButton = stringResource(R.string.register_sign_in)
    val generalError = stringResource(R.string.register_error_general)

    // Resolve field error messages
    val displayNameError = when (errors.displayName) {
        AuthFieldError.DisplayNameRequired -> stringResource(R.string.register_error_name_required)
        AuthFieldError.DisplayNameTooLong -> stringResource(R.string.register_error_name_too_long, AuthFieldRules.DISPLAY_NAME_MAX)
        AuthFieldError.DisplayNameInvalid -> stringResource(R.string.register_error_name_invalid)
        else -> null
    }
    val emailError = when (errors.email) {
        AuthFieldError.EmailRequired -> stringResource(R.string.register_error_email_required)
        AuthFieldError.EmailInvalid -> stringResource(R.string.register_error_email_invalid)
        AuthFieldError.EmailTaken -> stringResource(R.string.register_error_email_taken)
        else -> null
    }
    val passwordError = when (errors.password) {
        AuthFieldError.PasswordTooShort -> stringResource(R.string.register_error_password_too_short, AuthFieldRules.PASSWORD_MIN)
        AuthFieldError.PasswordTooLong -> stringResource(R.string.register_error_password_too_long, AuthFieldRules.PASSWORD_MAX)
        AuthFieldError.PasswordInvalid -> stringResource(R.string.register_error_password_invalid)
        else -> null
    }

    // Resolve the failed error message outside LaunchedEffect
    val failedErrorMessage = (state as? RegisterUiState.Failed)?.error?.let { error ->
        when (error) {
            is com.familyconnect.app.core.network.ApiError.EmailAlreadyExists -> context.getString(R.string.register_error_email_taken)
            is com.familyconnect.app.core.network.ApiError.Network -> context.getString(R.string.register_error_network)
            is com.familyconnect.app.core.network.ApiError.AppUpdateRequired -> context.getString(R.string.register_error_update)
            is com.familyconnect.app.core.network.ApiError.Validation -> context.getString(R.string.register_error_validation)
            else -> context.getString(R.string.register_error_general)
        }
    }

    LaunchedEffect(state) {
        when (val current = state) {
            is RegisterUiState.Registered -> onRegistered(current.email)
            is RegisterUiState.Failed -> {
                toast.show(failedErrorMessage ?: generalError, type = AppToastType.Error)
                vm.errorShown()
            }
            else -> Unit
        }
    }

    AppScreenLayout(title, onBack) {
        item {
            AppTextField(
                value = displayName,
                onValueChange = vm::updateDisplayName,
                placeholder = namePlaceholder,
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
                placeholder = emailPlaceholder,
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
                placeholder = passwordPlaceholder,
                modifier = Modifier.fillMaxWidth(),
                error = passwordError,
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { register() }),
            )
        }
        item {
            Text(
                passphraseHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            AppButton(
                text = createAccountButton,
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
                Text(haveAccountText, style = MaterialTheme.typography.bodyMedium)
                AppButton(text = signInButton, onClick = onBack, style = AppButtonStyle.Text)
            }
        }
        item {
            LanguagePicker()
        }
    }
}
