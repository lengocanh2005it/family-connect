package com.familyconnect.app.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class AuthFieldRulesTest {
    @Test fun emailIsTrimmedAndLowercasedLikeTheServer() {
        assertEquals("a.b@example.com", AuthFieldRules.normalizeEmail("  A.B@Example.COM\t"))
        assertEquals(AuthFieldError.EmailRequired, AuthFieldRules.emailError(""))
        assertEquals(AuthFieldError.EmailInvalid, AuthFieldRules.emailError("a@b"))
        assertEquals(AuthFieldError.EmailInvalid, AuthFieldRules.emailError("a b@example.com"))
        assertEquals(null, AuthFieldRules.emailError("a@example.com"))
    }

    @Test fun displayNameAllowsOneToSixtyCharactersAfterTrimming() {
        assertEquals(AuthFieldError.DisplayNameRequired, AuthFieldRules.displayNameError(""))
        assertEquals(null, AuthFieldRules.displayNameError("A"))
        assertEquals(null, AuthFieldRules.displayNameError("x".repeat(60)))
        assertEquals(AuthFieldError.DisplayNameTooLong, AuthFieldRules.displayNameError("x".repeat(61)))
        assertEquals(AuthFieldError.DisplayNameInvalid, AuthFieldRules.displayNameError("a\u0000b"))
        assertEquals(AuthFieldError.DisplayNameInvalid, AuthFieldRules.displayNameError("a\uD800b"))
    }

    @Test fun displayNameCountsUnicodeCodePointsLikeTheServer() {
        // 60 emoji are 120 UTF-16 units but 60 code points, which the server accepts.
        val emoji = "😀"
        assertEquals(null, AuthFieldRules.displayNameError(emoji.repeat(60)))
        assertEquals(AuthFieldError.DisplayNameTooLong, AuthFieldRules.displayNameError(emoji.repeat(61)))
        // A lone surrogate is still invalid, whatever the length.
        assertEquals(AuthFieldError.DisplayNameInvalid, AuthFieldRules.displayNameError("\uDE00"))
    }

    @Test fun passwordCountsUnicodeCodePointsAndKeepsSpaces() {
        assertEquals(AuthFieldError.PasswordTooShort, AuthFieldRules.passwordError(""))
        assertEquals(AuthFieldError.PasswordTooShort, AuthFieldRules.passwordError("x".repeat(7)))
        assertEquals(null, AuthFieldRules.passwordError("x".repeat(8)))
        assertEquals(null, AuthFieldRules.passwordError(" ".repeat(8)))
        assertEquals(null, AuthFieldRules.passwordError("x".repeat(128)))
        assertEquals(AuthFieldError.PasswordTooLong, AuthFieldRules.passwordError("x".repeat(129)))
        // 8 emoji are 16 UTF-16 units but 8 code points; 4 emoji are 8 units but too short.
        assertEquals(null, AuthFieldRules.passwordError("😀".repeat(8)))
        assertEquals(AuthFieldError.PasswordTooShort, AuthFieldRules.passwordError("😀".repeat(4)))
        assertEquals(null, AuthFieldRules.passwordError("😀".repeat(128)))
        assertEquals(AuthFieldError.PasswordTooLong, AuthFieldRules.passwordError("😀".repeat(129)))
        assertEquals(AuthFieldError.PasswordInvalid, AuthFieldRules.passwordError("x".repeat(20) + "\uDE00"))
    }
}
