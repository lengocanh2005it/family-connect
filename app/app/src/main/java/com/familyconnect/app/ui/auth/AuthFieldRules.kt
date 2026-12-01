package com.familyconnect.app.ui.auth

import java.util.Locale

/**
 * Client-side copies of the server rules in `api/src/modules/auth/presentation/dto`.
 * The server stays the final judge; these only catch obvious mistakes before a request.
 */
internal enum class AuthFieldError {
    EmailRequired,
    EmailInvalid,
    EmailTaken,
    DisplayNameRequired,
    DisplayNameTooLong,
    DisplayNameInvalid,
    PasswordTooShort,
    PasswordTooLong,
    PasswordInvalid,
}

internal object AuthFieldRules {
    const val DISPLAY_NAME_MAX = 60
    const val PASSWORD_MIN = 15
    const val PASSWORD_MAX = 128

    // Deliberately loose: the server's IsEmail check decides the edge cases.
    private val emailShape = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

    /** The server trims and lowercases the email before validating it. */
    fun normalizeEmail(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    fun emailError(normalized: String): AuthFieldError? = when {
        normalized.isEmpty() -> AuthFieldError.EmailRequired
        !emailShape.matches(normalized) -> AuthFieldError.EmailInvalid
        else -> null
    }

    /**
     * The server trims the display name, then requires 1–60 characters with no NUL or lone surrogate.
     * Its `@Length` counts a surrogate pair once, so count Unicode code points, not UTF-16 units.
     */
    fun displayNameError(trimmed: String): AuthFieldError? = when {
        trimmed.isEmpty() -> AuthFieldError.DisplayNameRequired
        trimmed.codePointCount(0, trimmed.length) > DISPLAY_NAME_MAX -> AuthFieldError.DisplayNameTooLong
        '\u0000' in trimmed || trimmed.hasLoneSurrogate() -> AuthFieldError.DisplayNameInvalid
        else -> null
    }

    /** 15–128 Unicode code points, spaces preserved, no character mix required. */
    fun passwordError(password: String): AuthFieldError? {
        if (password.hasLoneSurrogate()) return AuthFieldError.PasswordInvalid
        val length = password.codePointCount(0, password.length)
        return when {
            length < PASSWORD_MIN -> AuthFieldError.PasswordTooShort
            length > PASSWORD_MAX -> AuthFieldError.PasswordTooLong
            else -> null
        }
    }

    private fun String.hasLoneSurrogate(): Boolean {
        var i = 0
        while (i < length) {
            val c = this[i]
            when {
                c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate() -> i += 2
                c.isSurrogate() -> return true
                else -> i++
            }
        }
        return false
    }
}
