package com.familyconnect.app.core.realtime

import app.cash.turbine.test
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.session.SessionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSocket(val token: String, val listener: RealtimeSocketListener) : RealtimeSocket {
    var closed = false
        private set

    override fun close() {
        closed = true
    }
}

private class FakeConnector : RealtimeConnector {
    val opened = mutableListOf<FakeSocket>()
    val last get() = opened.last()

    override fun open(accessToken: String, listener: RealtimeSocketListener): RealtimeSocket =
        FakeSocket(accessToken, listener).also { opened += it }
}

private class FakeTokens(var token: AccessToken? = AccessToken("token-1", sessionId = 1, generation = 0)) : AccessTokenProvider {
    val refreshed = mutableListOf<AccessToken>()
    var onRefresh: (AccessToken) -> AccessToken? = { it.copy(value = "token-${it.generation + 2}", generation = it.generation + 1) }

    override fun current() = token

    override suspend fun refresh(expired: AccessToken): AccessToken? {
        refreshed += expired
        return onRefresh(expired)?.also { token = it }
    }
}

private const val READY = """{"event":"ready"}"""
private const val NOTIFICATION = """{"event":"hint","data":{"v":1,"type":"notification.created","notificationId":"n-1"}}"""

@OptIn(ExperimentalCoroutinesApi::class)
class RealtimeClientTest {
    private val connector = FakeConnector()
    private val tokens = FakeTokens()
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn)

    private fun TestScope.client(foreground: Boolean = true) = RealtimeClient(
        session = session,
        tokens = tokens,
        connector = connector,
        scope = backgroundScope,
        now = { testScheduler.currentTime },
        jitter = { 0.0 },
    ).also {
        it.setForeground(foreground)
        runCurrent()
    }

    /** Moves the clock by [millis] and runs what is due at the new time, too. */
    private fun TestScope.advance(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    /** The server dropped the connection without a close frame. */
    private fun FakeSocket.drop() = listener.onFailure(httpStatus = null)

    @Test
    fun connectsWithTheAccessTokenAndPassesReadyAndHintsOn() = runTest {
        val client = client()
        assertEquals(listOf("token-1"), connector.opened.map { it.token })

        client.events.test {
            connector.last.listener.onOpen()
            connector.last.listener.onText(READY)
            assertEquals(RealtimeEvent.Resync, awaitItem())
            connector.last.listener.onText(NOTIFICATION)
            assertEquals(RealtimeEvent.NotificationCreated("n-1"), awaitItem())
            connector.last.listener.onText("""{"event":"unknown"}""")
            expectNoEvents()
        }
    }

    @Test
    fun connectsOnlyAfterSignInAndClosesOnSignOut() = runTest {
        session.value = SessionState.SignedOut
        client()
        assertTrue(connector.opened.isEmpty())

        session.value = SessionState.SignedIn
        runCurrent()
        assertEquals(1, connector.opened.size)

        session.value = SessionState.SignedOut
        runCurrent()
        assertTrue(connector.last.closed)
        advance(120_000)
        assertEquals(1, connector.opened.size)
    }

    @Test
    fun closesInTheBackgroundAndReconnectsAtOnceOnResume() = runTest {
        val client = client(foreground = false)
        assertTrue(connector.opened.isEmpty())

        client.setForeground(true)
        runCurrent()
        val first = connector.last
        first.listener.onOpen()

        client.setForeground(false)
        runCurrent()
        assertTrue(first.closed)

        client.setForeground(true)
        runCurrent()
        assertEquals(2, connector.opened.size)
        assertFalse(connector.last.closed)
    }

    @Test
    fun aNewFamilyReplacesTheSocketAtOnceButOpensNoneInTheBackground() = runTest {
        val client = client()
        val first = connector.last
        first.listener.onOpen()

        client.reconnect()
        runCurrent()
        assertTrue(first.closed)
        assertEquals(2, connector.opened.size)
        assertFalse(connector.last.closed)

        client.setForeground(false)
        client.reconnect()
        runCurrent()
        assertEquals(2, connector.opened.size)
    }

    @Test
    fun reconnectsAfterADropWithGrowingDelays() = runTest {
        client()
        connector.last.listener.onClosed(1001)

        advance(999)
        assertEquals(1, connector.opened.size)
        advance(1)
        assertEquals(2, connector.opened.size)

        connector.last.drop()
        advance(1_999)
        assertEquals(2, connector.opened.size)
        advance(1)
        assertEquals(3, connector.opened.size)

        connector.last.listener.onFailure(httpStatus = 503)
        advance(4_000)
        assertEquals(4, connector.opened.size)
        assertTrue(tokens.refreshed.isEmpty())
    }

    @Test
    fun aConnectionThatStayedUpForAMinuteStartsTheBackoffOver() = runTest {
        client()
        repeat(3) {
            connector.last.drop()
            advance(10_000)
        }
        assertEquals(4, connector.opened.size)

        connector.last.listener.onOpen()
        advance(60_000)
        connector.last.drop()
        advance(1_000)
        assertEquals(5, connector.opened.size)
    }

    @Test
    fun aRefusedHandshakeRefreshesTheTokenOnceAndReconnectsAtOnce() = runTest {
        client()
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(listOf("token-1"), tokens.refreshed.map { it.value })
        assertEquals(listOf("token-1", "token-2"), connector.opened.map { it.token })

        // Still refused with the fresh token: wait instead of refreshing in a loop.
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(1, tokens.refreshed.size)
        assertEquals(2, connector.opened.size)
        advance(1_000)
        assertEquals(3, connector.opened.size)
    }

    @Test
    fun aTokenThatExpiresWhileConnectedIsRefreshedAfterEachGoodConnection() = runTest {
        client()
        connector.last.listener.onOpen()
        connector.last.listener.onClosed(4001)
        runCurrent()
        connector.last.listener.onOpen()
        connector.last.listener.onClosed(4001)
        runCurrent()
        assertEquals(listOf("token-1", "token-2", "token-3"), connector.opened.map { it.token })
    }

    @Test
    fun aTokenThatExpiredOnAnOpenSocketIsRefreshedWhenTheNextHandshakeIsRefused() = runTest {
        // The server does not close with 4001 yet: the socket stays open past the token's expiry,
        // and the expiry shows only as a 401 on the handshake after the next drop.
        client()
        connector.last.listener.onOpen()
        connector.last.drop()
        advance(1_000)
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(listOf("token-1", "token-1", "token-2"), connector.opened.map { it.token })

        connector.last.listener.onOpen()
        advance(120_000)
        assertEquals(1, tokens.refreshed.size)
        assertEquals(3, connector.opened.size)
    }

    @Test
    fun aRefusalAfterAnOutageRefreshesAgain() = runTest {
        // Refreshed once, then the server was unreachable long enough for the new token to expire.
        client()
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        connector.last.drop()
        advance(1_000)
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(2, tokens.refreshed.size)
        assertEquals("token-3", connector.last.token)
    }

    @Test
    fun aSocketOfAReplacedSessionPassesNothingOnAndIsReplaced() = runTest {
        val client = client()
        val old = connector.last
        old.listener.onOpen()
        tokens.token = AccessToken("new-session", sessionId = 2, generation = 0)

        client.events.test {
            old.listener.onText(NOTIFICATION)
            runCurrent()
            expectNoEvents()
        }
        assertTrue(old.closed)
        assertEquals("new-session", connector.last.token)
    }

    @Test
    fun aSlowScreenLosesNoEvents() = runTest {
        val client = client()
        val received = mutableListOf<RealtimeEvent>()
        backgroundScope.launch {
            client.events.collect {
                delay(10)
                received += it
            }
        }
        runCurrent()
        connector.last.listener.onOpen()

        repeat(200) { connector.last.listener.onText(NOTIFICATION) }
        connector.last.listener.onText(READY)
        advance(5_000)

        assertEquals(201, received.size)
        assertEquals(RealtimeEvent.Resync, received.last())
    }

    @Test
    fun stopsWhenTheRefreshEndsTheSession() = runTest {
        tokens.onRefresh = {
            tokens.token = null
            null
        }
        client()
        connector.last.listener.onFailure(httpStatus = 401)
        advance(120_000)
        assertEquals(1, connector.opened.size)
    }

    @Test
    fun aRefreshThatCannotReachTheServerFallsBackToTheBackoff() = runTest {
        tokens.onRefresh = { throw java.io.IOException("offline") }
        client()
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(1, connector.opened.size)
        advance(1_000)
        assertEquals(listOf("token-1", "token-1"), connector.opened.map { it.token })

        // The network came back: the next refusal may refresh again.
        tokens.onRefresh = { it.copy(value = "token-2", generation = 1) }
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(2, tokens.refreshed.size)
        assertEquals("token-2", connector.last.token)
    }

    @Test
    fun aRefreshThatLostARaceWithANewSignInUsesTheNewSessionsToken() = runTest {
        // AuthSession answers null for a token from a session that has since been replaced.
        tokens.onRefresh = { null }
        client()
        tokens.token = AccessToken("new-session", sessionId = 2, generation = 0)
        connector.last.listener.onFailure(httpStatus = 401)
        runCurrent()
        assertEquals(listOf("token-1", "new-session"), connector.opened.map { it.token })
    }
}
