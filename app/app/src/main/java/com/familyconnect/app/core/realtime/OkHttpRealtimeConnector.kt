package com.familyconnect.app.core.realtime

import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Opens `/v1/realtime` on [apiBaseUrl]. The token goes in the header, never in the query string (ADR 0003). */
internal class OkHttpRealtimeConnector(
    private val client: OkHttpClient,
    private val apiBaseUrl: HttpUrl,
) : RealtimeConnector {
    override fun open(accessToken: String, listener: RealtimeSocketListener): RealtimeSocket {
        val request = Request.Builder()
            .url(apiBaseUrl.resolve("v1/realtime")!!)
            .header("Authorization", "Bearer $accessToken")
            .build()
        val opened = AtomicBoolean(false)
        val socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.set(true)
                    listener.onOpen()
                }

                override fun onMessage(webSocket: WebSocket, text: String) = listener.onText(text)

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL_CLOSURE, null)
                    listener.onClosed(code)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                    listener.onFailure(response?.code)
            },
        )
        return object : RealtimeSocket {
            // Before the upgrade there is nothing to close politely, so the handshake is abandoned.
            override fun close() {
                if (opened.get()) socket.close(NORMAL_CLOSURE, null) else socket.cancel()
            }
        }
    }

    private companion object {
        const val NORMAL_CLOSURE = 1000
    }
}
