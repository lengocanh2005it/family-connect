package com.familyconnect.app.ui.family.join

import app.cash.turbine.test
import com.familyconnect.app.model.InviteQrPayload
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkTest {
    private val parser = InviteLinkParser(InviteQrPayload("fc.example.test"))

    @Test fun readsTheCodeFromTheVerifiedLinkFragment() {
        assertEquals(CODE, parser.code("https://fc.example.test/join#$CODE"))
        assertEquals(CODE, parser.code("https://FC.Example.TEST/join#$CODE"))
    }

    @Test fun readsTheCodeFromTheLandingPageButton() {
        assertEquals(CODE, parser.code("familyconnect://join?code=$CODE"))
        // Same typing rules as the join screen: case, hyphens, O for 0 and I or L for 1.
        assertEquals("7K3M9QX2ABCDEF01", parser.code("familyconnect://join?code=7k3m-9qx2-abcd-efol"))
    }

    @Test fun refusesAnyOtherLink() {
        listOf(
            null,
            "",
            "https://evil.example/join#$CODE",
            "http://fc.example.test/join#$CODE",
            "https://fc.example.test/join?code=$CODE",
            "https://fc.example.test/join/#$CODE",
            "https://fc.example.test/join#TOO-SHORT",
            "familyconnect://other?code=$CODE",
            "familyconnect://join/extra?code=$CODE",
            "familyconnect://join?code=$CODE&code=$CODE",
            "familyconnect://join?token=$CODE",
            "familyconnect://join#$CODE",
            "otherapp://join?code=$CODE",
            "not a uri ::",
        ).forEach { assertNull(it, parser.code(it)) }
    }

    @Test fun pendingCodeWaitsUntilTheJoinScreenTakesIt() = runTest {
        val pending = PendingInviteLink(parser)
        pending.code.test {
            assertNull(awaitItem())
            pending.offer("https://example.com/unrelated")
            pending.offer("https://fc.example.test/join#$CODE")
            assertEquals(CODE, awaitItem())
            // Taking an older code does not drop a newer link opened meanwhile.
            pending.offer("familyconnect://join?code=$OTHER")
            assertEquals(OTHER, awaitItem())
            pending.consume(CODE)
            expectNoEvents()
            pending.consume(OTHER)
            assertNull(awaitItem())
        }
    }

    private companion object {
        const val CODE = "7K3M9QX2ABCDEFGH"
        const val OTHER = "0123456789ABCDEF"
    }
}
