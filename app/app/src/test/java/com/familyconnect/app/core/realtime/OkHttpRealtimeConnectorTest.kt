package com.familyconnect.app.core.realtime

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OkHttpRealtimeConnectorTest {
    private val server = MockWebServer()
    private val seen = LinkedBlockingQueue<String>()
    private val listener = object : RealtimeSocketListener {
        override fun onOpen() { seen += "open" }
        override fun onText(text: String) { seen += "text $text" }
        override fun onClosed(code: Int) { seen += "closed $code" }
        override fun onFailure(httpStatus: Int?) { seen += "failure $httpStatus" }
    }

    private fun connector() = OkHttpRealtimeConnector(OkHttpClient(), server.url("/"))

    private fun next(): String? = seen.poll(5, TimeUnit.SECONDS)

    @After fun tearDown() = server.shutdown()

    @Test
    fun opensTheRealtimePathWithTheTokenInTheHeaderAndPassesFramesOn() {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"event":"ready"}""")
                        webSocket.close(1001, "restart")
                    }
                },
            ),
        )
        connector().open("token-1", listener)

        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/v1/realtime", request.path)
        assertEquals("Bearer token-1", request.getHeader("Authorization"))
        assertEquals("open", next())
        assertEquals("""text {"event":"ready"}""", next())
        assertEquals("closed 1001", next())
        assertNull(seen.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun reportsARefusedHandshakeWithItsStatus() {
        server.enqueue(MockResponse().setResponseCode(401))
        connector().open("expired", listener)
        assertEquals("failure 401", next())
    }

    @Test
    fun reportsALostServerAsAFailureWithoutStatus() {
        val connector = connector()
        server.shutdown()
        connector.open("token-1", listener)
        assertEquals("failure null", next())
    }
}
