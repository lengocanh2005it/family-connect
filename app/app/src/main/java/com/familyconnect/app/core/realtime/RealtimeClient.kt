package com.familyconnect.app.core.realtime

import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.session.SessionState
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Hints from the realtime socket, for any screen that shows server data. Subscribe while the screen is open. */
interface RealtimeHints {
    val events: SharedFlow<RealtimeEvent>

    /** Call after creating or joining a Family: the server puts a socket in its Family rooms only when it connects. */
    fun reconnect()
}

/** One WebSocket to `/v1/realtime`. Callbacks may arrive on any thread. */
internal interface RealtimeConnector {
    fun open(accessToken: String, listener: RealtimeSocketListener): RealtimeSocket
}

internal interface RealtimeSocket {
    fun close()
}

internal interface RealtimeSocketListener {
    fun onOpen()
    fun onText(text: String)

    /** The server closed the socket with [code]: `1001` on restart, `1011` or `1008` on a server fault, `4001` when the token expired or the session was signed out. */
    fun onClosed(code: Int)

    /** The handshake was refused with [httpStatus], or the connection dropped (`null`). */
    fun onFailure(httpStatus: Int?)
}

private sealed interface SocketSignal {
    data object Opened : SocketSignal
    data class Text(val text: String) : SocketSignal
    data class Ended(val unauthorized: Boolean) : SocketSignal
}

/**
 * Keeps one realtime socket open while the user is signed in and the app is in the foreground
 * (docs/contracts/realtime-hints.md). It only listens: what changed is always fetched over REST.
 */
internal class RealtimeClient(
    session: StateFlow<SessionState>,
    private val tokens: AccessTokenProvider,
    private val connector: RealtimeConnector,
    scope: CoroutineScope,
    private val now: () -> Long,
    private val jitter: () -> Double,
) : RealtimeHints {
    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    private val foreground = MutableStateFlow(false)
    private val reconnects = MutableStateFlow(0)

    init {
        scope.launch {
            combine(session, foreground, reconnects) { state, visible, count ->
                (state == SessionState.SignedIn && visible) to count
            }
                .distinctUntilChanged()
                .collectLatest { (wanted, _) -> if (wanted) stayConnected() }
        }
    }

    fun setForeground(foreground: Boolean) {
        this.foreground.value = foreground
    }

    override fun reconnect() = reconnects.update { it + 1 }

    private suspend fun stayConnected() {
        val backoff = ReconnectBackoff(jitter)
        // One refresh per run of refusals: a token the server still refuses after a refresh waits for the
        // backoff. Any other outcome ends the run, so a token that expires later is refreshed again.
        var mayRefresh = true
        while (true) {
            val token = tokens.current() ?: return
            var openedAt: Long? = null
            var unauthorized = false
            // A sign-in that replaced this session without a sign-out in between: drop its socket, pass nothing on.
            connection(token.value).takeWhile { tokens.current()?.sessionId == token.sessionId }.collect { signal ->
                when (signal) {
                    SocketSignal.Opened -> {
                        openedAt = now()
                        mayRefresh = true
                    }
                    is SocketSignal.Text -> parseRealtimeFrame(signal.text)?.let { _events.emit(it) }
                    is SocketSignal.Ended -> unauthorized = signal.unauthorized
                }
            }
            // The session was replaced or ended: go round at once, to its token or to a stop.
            if (tokens.current()?.sessionId != token.sessionId) continue
            if (openedAt?.let { now() - it >= STABLE_AFTER_MS } == true) backoff.reset()
            if (!unauthorized) mayRefresh = true
            if (unauthorized && mayRefresh) {
                mayRefresh = false
                try {
                    // Null means this token's session is over. The loop goes round at once: it stops when
                    // there is no session, or uses the token of a session that replaced it.
                    tokens.refresh(token)
                    continue
                } catch (_: IOException) {
                    // The refresh itself could not reach the server, so it has not been tried yet.
                    mayRefresh = true
                }
            }
            delay(backoff.next())
        }
    }

    private fun connection(accessToken: String): Flow<SocketSignal> = callbackFlow {
        val socket = connector.open(
            accessToken,
            object : RealtimeSocketListener {
                override fun onOpen() {
                    trySend(SocketSignal.Opened)
                }

                override fun onText(text: String) {
                    trySend(SocketSignal.Text(text))
                }

                override fun onClosed(code: Int) {
                    trySend(SocketSignal.Ended(unauthorized = code == CLOSE_TOKEN_EXPIRED))
                    channel.close()
                }

                override fun onFailure(httpStatus: Int?) {
                    trySend(SocketSignal.Ended(unauthorized = httpStatus == HTTP_UNAUTHORIZED))
                    channel.close()
                }
            },
        )
        awaitClose { socket.close() }
    }.buffer(Channel.UNLIMITED)

    private companion object {
        const val STABLE_AFTER_MS = 60_000L
        const val CLOSE_TOKEN_EXPIRED = 4001
        const val HTTP_UNAUTHORIZED = 401
    }
}
