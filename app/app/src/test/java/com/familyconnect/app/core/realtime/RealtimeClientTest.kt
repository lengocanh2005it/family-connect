package com.familyconnect.app.core.realtime

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RealtimeClientTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokens = FakeTokens()
    private val client = RealtimeClient(
        http = OkHttpClient(),
        url = server.url("/v1/realtime"),
        tokens = tokens,
        scope = scope,
        backoff = ReconnectBackoff(baseMillis = 5, maxMillis = 20),
    )

    @After fun tearDown() {
        client.disconnect()
        scope.cancel()
        server.shutdown()
    }

    @Test fun sendsBearerHeaderAndEmitsReadyThenHints() = runBlocking {
        val hint = """{"event":"hint","data":{"type":"notification.created","notificationId":"n1",""" +
            """"occurredAt":"2026-12-02T08:30:00.000Z","text":"never"}}"""
        server.enqueue(upgrade { it.send("""{"event":"ready"}"""); it.send("""{"event":"later"}"""); it.send(hint) })

        val received = withTimeout(TIMEOUT) { client.hints.onSubscription { client.connect() }.first() }

        assertEquals(Hint.NotificationCreated("n1", Instant.parse("2026-12-02T08:30:00Z")), received)
        val request = server.takeRequest()
        assertEquals("/v1/realtime", request.path)
        assertEquals("Bearer a", request.getHeader("Authorization"))
        assertEquals(RealtimeState.Connected, client.state.value)
    }

    @Test fun reconnectsAfterNetworkLoss() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(upgrade { it.send(READY) })
        val port = server.port
        val readies = Channel<RefetchReason>(Channel.UNLIMITED)
        val collector = launch(Dispatchers.IO) {
            client.refetchAll.onSubscription { client.connect() }.collect { readies.send(it) }
        }

        withTimeout(TIMEOUT) { readies.receive() }
        server.shutdown() // the network drops: open sockets die without a close frame
        val restarted = MockWebServer().apply { enqueue(upgrade { it.send(READY) }) }
        restarted.start(port)

        try {
            assertEquals(RefetchReason.Ready, withTimeout(TIMEOUT) { readies.receive() })
            assertEquals(1, restarted.requestCount)
            assertEquals(0, tokens.refreshCalls)
        } finally {
            collector.cancel()
            restarted.shutdown()
        }
    }

    @Test fun close4001RefreshesTokenOnceThenReconnects() = runBlocking {
        server.enqueue(upgrade { it.close(4001, "Token expired") })
        server.enqueue(upgrade { it.send(READY) })
        tokens.next = AccessToken("b", 1, 1)

        withTimeout(TIMEOUT) { client.refetchAll.onSubscription { client.connect() }.first() }

        assertEquals(1, tokens.refreshCalls)
        assertEquals("Bearer a", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer b", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun upgrade401RefreshesTokenThenReconnects() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(upgrade { it.send(READY) })
        tokens.next = AccessToken("b", 1, 1)

        withTimeout(TIMEOUT) { client.refetchAll.onSubscription { client.connect() }.first() }

        assertEquals(1, tokens.refreshCalls)
        server.takeRequest()
        assertEquals("Bearer b", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun close4001WithFailedRefreshStopsWithoutReconnecting() = runBlocking {
        server.enqueue(upgrade { it.close(4001, "Session ended") })
        server.enqueue(upgrade { it.send(READY) })
        tokens.next = null // the refresh is rejected and the session signs out

        client.connect()
        withTimeout(TIMEOUT) { client.state.first { it == RealtimeState.SignedOut } }

        assertEquals(1, tokens.refreshCalls)
        assertEquals(1, server.requestCount)
        assertNull(tokens.current())
    }

    @Test fun transientRefreshFailureRetriesWithBackoffAndKeepsSession() = runBlocking {
        server.enqueue(upgrade { it.close(4001, "Token expired") })
        server.enqueue(upgrade { it.send(READY) })
        tokens.failOnce = true

        withTimeout(TIMEOUT) { client.refetchAll.onSubscription { client.connect() }.first() }

        assertEquals(1, tokens.refreshCalls)
        assertEquals(2, server.requestCount)
    }

    @Test fun disconnectClosesTheSocketAndDoesNotReconnect() = runBlocking {
        val serverSawClose = CompletableDeferred<Int>()
        server.enqueue(upgrade(onClosing = { serverSawClose.complete(it) }) { it.send(READY) })
        withTimeout(TIMEOUT) { client.refetchAll.onSubscription { client.connect() }.first() }

        client.disconnect()

        assertEquals(1000, withTimeout(TIMEOUT) { serverSawClose.await() })
        assertEquals(RealtimeState.Idle, client.state.value)
        assertEquals(1, server.requestCount)
    }

    private fun upgrade(onClosing: (Int) -> Unit = {}, onOpen: (WebSocket) -> Unit) = MockResponse().withWebSocketUpgrade(
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = onOpen(webSocket)

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
                onClosing(code)
            }
        },
    )

    private class FakeTokens : AccessTokenProvider {
        @Volatile private var token: AccessToken? = AccessToken("a", 1, 0)
        @Volatile var next: AccessToken? = null
        @Volatile var failOnce = false
        @Volatile var refreshCalls = 0

        override fun current(): AccessToken? = token

        override suspend fun refresh(expired: AccessToken): AccessToken? {
            refreshCalls += 1
            if (failOnce) {
                failOnce = false
                throw IOException("offline")
            }
            token = next
            return next
        }
    }

    private companion object {
        const val READY = """{"event":"ready"}"""
        val TIMEOUT = TimeUnit.SECONDS.toMillis(10)
    }
}
