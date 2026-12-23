package com.familyconnect.app.ui.auth

import com.familyconnect.app.R
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.ui.common.model.UiText

internal fun ApiError.loginMessage(): UiText = when (this) {
    ApiError.Unauthorized -> UiText(R.string.signin_error_unauthorized)
    ApiError.Network -> UiText(R.string.signin_error_network)
    ApiError.AppUpdateRequired -> UiText(R.string.signin_error_update)
    ApiError.Storage -> UiText(R.string.signin_error_storage)
    is ApiError.Validation -> UiText(R.string.signin_error_validation)
    else -> UiText(R.string.signin_error_general)
}

internal fun ApiError.registerMessage(): UiText = when (this) {
    ApiError.EmailAlreadyExists -> UiText(R.string.register_error_email_taken)
    ApiError.Network -> UiText(R.string.register_error_network)
    ApiError.AppUpdateRequired -> UiText(R.string.register_error_update)
    is ApiError.Validation -> UiText(R.string.register_error_validation)
    else -> UiText(R.string.register_error_general)
}

internal fun AuthFieldError.message(): UiText = when (this) {
    AuthFieldError.EmailRequired -> UiText(R.string.register_error_email_required)
    AuthFieldError.EmailInvalid -> UiText(R.string.register_error_email_invalid)
    AuthFieldError.EmailTaken -> UiText(R.string.register_error_email_taken)
    AuthFieldError.DisplayNameRequired -> UiText(R.string.register_error_name_required)
    AuthFieldError.DisplayNameTooLong -> UiText(R.string.register_error_name_too_long, AuthFieldRules.DISPLAY_NAME_MAX)
    AuthFieldError.DisplayNameInvalid -> UiText(R.string.register_error_name_invalid)
    AuthFieldError.PasswordTooShort -> UiText(R.string.register_error_password_too_short, AuthFieldRules.PASSWORD_MIN)
    AuthFieldError.PasswordTooLong -> UiText(R.string.register_error_password_too_long, AuthFieldRules.PASSWORD_MAX)
    AuthFieldError.PasswordInvalid -> UiText(R.string.register_error_password_invalid)
}
