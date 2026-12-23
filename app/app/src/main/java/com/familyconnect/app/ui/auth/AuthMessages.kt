package com.familyconnect.app.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.core.network.ApiError

@Composable
internal fun ApiError.loginMessage(): String = when (this) {
    ApiError.Unauthorized -> stringResource(R.string.signin_error_unauthorized)
    ApiError.Network -> stringResource(R.string.signin_error_network)
    ApiError.AppUpdateRequired -> stringResource(R.string.signin_error_update)
    ApiError.Storage -> stringResource(R.string.signin_error_storage)
    is ApiError.Validation -> stringResource(R.string.signin_error_validation)
    else -> stringResource(R.string.signin_error_general)
}

@Composable
internal fun ApiError.registerMessage(): String = when (this) {
    ApiError.EmailAlreadyExists -> stringResource(R.string.register_error_email_taken)
    ApiError.Network -> stringResource(R.string.register_error_network)
    ApiError.AppUpdateRequired -> stringResource(R.string.register_error_update)
    is ApiError.Validation -> stringResource(R.string.register_error_validation)
    else -> stringResource(R.string.register_error_general)
}

@Composable
internal fun AuthFieldError.message(): String = when (this) {
    AuthFieldError.EmailRequired -> stringResource(R.string.register_error_email_required)
    AuthFieldError.EmailInvalid -> stringResource(R.string.register_error_email_invalid)
    AuthFieldError.EmailTaken -> stringResource(R.string.register_error_email_taken)
    AuthFieldError.DisplayNameRequired -> stringResource(R.string.register_error_name_required)
    AuthFieldError.DisplayNameTooLong -> stringResource(R.string.register_error_name_too_long, AuthFieldRules.DISPLAY_NAME_MAX)
    AuthFieldError.DisplayNameInvalid -> stringResource(R.string.register_error_name_invalid)
    AuthFieldError.PasswordTooShort -> stringResource(R.string.register_error_password_too_short, AuthFieldRules.PASSWORD_MIN)
    AuthFieldError.PasswordTooLong -> stringResource(R.string.register_error_password_too_long, AuthFieldRules.PASSWORD_MAX)
    AuthFieldError.PasswordInvalid -> stringResource(R.string.register_error_password_invalid)
}
