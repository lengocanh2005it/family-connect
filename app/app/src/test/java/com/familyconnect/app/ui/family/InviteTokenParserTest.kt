package com.familyconnect.app.ui.family

import com.familyconnect.app.ui.family.invite.parseInviteToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteTokenParserTest {
    @Test fun httpsFragment() {
        assertEquals(TOKEN, parseInviteToken("https://sandbox-api.ngocanh2005it.site/join#$TOKEN"))
    }

    @Test fun customSchemeFragment() {
        assertEquals(TOKEN, parseInviteToken("familyconnect://join#$TOKEN"))
    }

    @Test fun queryFallbackTokenAndCode() {
        assertEquals(TOKEN, parseInviteToken("https://sandbox-api.ngocanh2005it.site/join?token=0123456789abcdef"))
        assertEquals(TOKEN, parseInviteToken("familyconnect://join?code=$TOKEN"))
    }

    @Test fun fragmentWinsOverQuery() {
        assertEquals(TOKEN, parseInviteToken("https://sandbox-api.ngocanh2005it.site/join?token=GARBAGE#$TOKEN"))
    }

    @Test fun rawTokenNormalizedLikeTypedInput() {
        assertEquals(TOKEN, parseInviteToken(" o123-4567-89ab-cdef "))
        assertEquals("1123456789ABCDEF", parseInviteToken("i123-4567-89ab-cdef"))
        assertEquals(TOKEN, parseInviteToken("0123456789abcdef"))
    }

    @Test fun garbageReturnsNull() {
        assertNull(parseInviteToken(null))
        assertNull(parseInviteToken(""))
        assertNull(parseInviteToken("https://example.test"))
        assertNull(parseInviteToken("https://sandbox-api.ngocanh2005it.site/join"))
        assertNull(parseInviteToken("not a token!!!"))
        assertNull(parseInviteToken("0123456789ABCDE"))
        assertNull(parseInviteToken("0123456789ABCDEU"))
    }

    private companion object { const val TOKEN = "0123456789ABCDEF" }
}
