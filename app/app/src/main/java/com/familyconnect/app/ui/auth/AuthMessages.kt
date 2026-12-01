package com.familyconnect.app.ui.auth

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.friendlyMessage

private const val NETWORK = "Cannot reach the server. Check your connection and try again."
private const val UPDATE = "Please update the app to continue."

internal fun ApiError.loginMessage(): String = when (this) {
    ApiError.Unauthorized -> "Email or password is incorrect."
    ApiError.Network -> NETWORK
    ApiError.AppUpdateRequired -> UPDATE
    is ApiError.RateLimited -> friendlyMessage()
    ApiError.Storage -> "Cannot save your session on this phone. Free up storage and try again."
    is ApiError.Validation -> "Please check your email and password."
    else -> "Unable to sign in. Please try again."
}

internal fun ApiError.registerMessage(): String = when (this) {
    ApiError.EmailAlreadyExists -> AuthFieldError.EmailTaken.message()
    ApiError.Network -> NETWORK
    ApiError.AppUpdateRequired -> UPDATE
    is ApiError.RateLimited -> friendlyMessage()
    is ApiError.Validation -> "Please check your details and try again."
    else -> "Unable to create your account. Please try again."
}

internal fun AuthFieldError.message(): String = when (this) {
    AuthFieldError.EmailRequired -> "Enter your email."
    AuthFieldError.EmailInvalid -> "Enter a valid email address."
    AuthFieldError.EmailTaken -> "This email is already registered. Sign in instead."
    AuthFieldError.DisplayNameRequired -> "Enter your name."
    AuthFieldError.DisplayNameTooLong -> "Use at most ${AuthFieldRules.DISPLAY_NAME_MAX} characters."
    AuthFieldError.DisplayNameInvalid -> "Your name contains a character that is not supported."
    AuthFieldError.PasswordTooShort -> "Use at least ${AuthFieldRules.PASSWORD_MIN} characters."
    AuthFieldError.PasswordTooLong -> "Use at most ${AuthFieldRules.PASSWORD_MAX} characters."
    AuthFieldError.PasswordInvalid -> "Your password contains a character that is not supported."
}
