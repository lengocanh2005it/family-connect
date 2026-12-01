package com.familyconnect.app.core.realtime

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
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
    private val sockets = TrackingSocketFactory()
    private val client = RealtimeClient(
        http = OkHttpClient.Builder().socketFactory(sockets).build(),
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
        val hint = """{"event":"hint","data":{"v":1,"type":"notification.created","notificationId":"n1",""" +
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
        // The network drops: the server side dies without a close frame.
        server.enqueue(upgrade { it.send(READY) })
        server.enqueue(upgrade { it.send(READY) })
        val readies = Channel<RefetchReason>(Channel.UNLIMITED)
        val collector = launch(Dispatchers.IO) {
            client.refetchAll.onSubscription { client.connect() }.collect { readies.send(it) }
        }

        try {
            assertEquals(RefetchReason.Ready, withTimeout(TIMEOUT) { readies.receive() })
            // The network drops: the TCP connection dies without a close frame.
            sockets.closeAll()
            assertEquals(RefetchReason.Ready, withTimeout(TIMEOUT) { readies.receive() })
            assertEquals(3, server.requestCount)
            assertEquals(0, tokens.refreshCalls)
        } finally {
            collector.cancel()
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

    /** Remembers the client's sockets so a test can cut the network under them. */
    private class TrackingSocketFactory : SocketFactory() {
        private val created = CopyOnWriteArrayList<Socket>()
        private val delegate = getDefault()

        fun closeAll() = created.forEach { it.close() }

        private fun track(socket: Socket) = socket.also { created += it }

        override fun createSocket(): Socket = track(delegate.createSocket())
        override fun createSocket(host: String, port: Int): Socket = track(delegate.createSocket(host, port))
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            track(delegate.createSocket(host, port, localHost, localPort))
        override fun createSocket(host: InetAddress, port: Int): Socket = track(delegate.createSocket(host, port))
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            track(delegate.createSocket(address, port, localAddress, localPort))
    }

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
