package com.familyconnect.app.core.realtime

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class RefetchReason {
    /** The server sent `ready` after a (re)connect. */
    Ready,

    /** The app came to the foreground or the user signed in. */
    Resume,
}

/** What repositories listen to. */
interface RealtimeEvents {
    val hints: SharedFlow<Hint>

    /** "Refetch everything visible": hints may have been missed. */
    val refetchAll: SharedFlow<RefetchReason>
}

interface RealtimeConnection {
    fun connect()
    fun disconnect()
    fun requestRefetch(reason: RefetchReason)
}

enum class RealtimeState { Idle, Connecting, Connected, WaitingToRetry, SignedOut }

/**
 * Client for `/v1/realtime` (`docs/contracts/realtime-hints.md`).
 *
 * - Sends the access token in the `Authorization` header of the upgrade, never in the URL.
 * - On an upgrade `401` or close `4001` it refreshes the token once and reconnects. If the
 *   refresh is rejected, [AccessTokenProvider] has already signed the user out, so it stops.
 * - Every other close or failure reconnects with [ReconnectBackoff]; the backoff resets once
 *   a connection has stayed open for [stableMillis].
 */
class RealtimeClient(
    private val http: OkHttpClient,
    private val url: HttpUrl,
    private val tokens: AccessTokenProvider,
    private val scope: CoroutineScope,
    private val backoff: ReconnectBackoff = ReconnectBackoff(),
    private val stableMillis: Long = 60_000,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = {},
) : RealtimeEvents, RealtimeConnection {
    private val _hints = MutableSharedFlow<Hint>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val hints: SharedFlow<Hint> = _hints.asSharedFlow()

    private val _refetchAll =
        MutableSharedFlow<RefetchReason>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val refetchAll: SharedFlow<RefetchReason> = _refetchAll.asSharedFlow()

    private val _state = MutableStateFlow(RealtimeState.Idle)
    val state: StateFlow<RealtimeState> = _state.asStateFlow()

    private var job: Job? = null

    @Synchronized
    override fun connect() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    @Synchronized
    override fun disconnect() {
        job?.cancel()
        job = null
        _state.value = RealtimeState.Idle
    }

    override fun requestRefetch(reason: RefetchReason) {
        _refetchAll.tryEmit(reason)
    }

    private suspend fun run() {
        var failures = 0
        var refreshedSinceReady = false
        var rejected: AccessToken? = null
        while (true) {
            val token = tokens.current()
            if (token == null || token == rejected) break
            _state.value = RealtimeState.Connecting
            val end = openUntilClosed(token)
            if (end.ready) refreshedSinceReady = false
            if (end.openMillis >= stableMillis) failures = 0
            if (end.unauthorized) {
                // A second rejection right after a refresh: wait before refreshing again.
                if (refreshedSinceReady) waitToRetry(failures++)
                refreshedSinceReady = true
                val fresh = try {
                    tokens.refresh(token)
                } catch (_: IOException) {
                    waitToRetry(failures++)
                    continue
                }
                if (fresh == null) rejected = token
                continue
            }
            waitToRetry(failures++)
        }
        _state.value = RealtimeState.SignedOut
    }

    private suspend fun waitToRetry(failures: Int) {
        _state.value = RealtimeState.WaitingToRetry
        delay(backoff.delayMillis(failures))
    }

    private class End(val unauthorized: Boolean, val ready: Boolean, val openMillis: Long)

    private suspend fun openUntilClosed(token: AccessToken): End = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${token.value}")
            .build()
        // OkHttp calls onOpen, onMessage and onClosing from the reader thread, but onClosed and
        // onFailure can come from the writer thread while onClosing is still running.
        val listener = object : WebSocketListener() {
            @Volatile var openedAt: Long? = null
            @Volatile var ready = false
            val done = AtomicBoolean(false)

            fun finish(unauthorized: Boolean) {
                if (!done.compareAndSet(false, true)) return
                val openMillis = openedAt?.let { nowMillis() - it } ?: 0
                if (cont.isActive) cont.resume(End(unauthorized, ready, openMillis))
            }

            override fun onOpen(webSocket: WebSocket, response: Response) {
                openedAt = nowMillis()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!cont.isActive) return // disconnected or already closing
                when (val frame = RealtimeFrameParser.parse(text)) {
                    RealtimeFrame.Ready -> {
                        ready = true
                        _state.value = RealtimeState.Connected
                        _refetchAll.tryEmit(RefetchReason.Ready)
                    }
                    is RealtimeFrame.HintFrame -> _hints.tryEmit(frame.hint)
                    RealtimeFrame.Ignored -> Unit
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (code == POLICY_VIOLATION) log("Realtime socket closed with 1008: $reason")
                // Finish before answering the close: close() lets the writer thread call onClosed
                // (or onFailure on a broken pipe), which must not decide the outcome of a 4001.
                finish(unauthorized = code == SESSION_CLOSED)
                webSocket.close(NORMAL_CLOSURE, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                finish(unauthorized = code == SESSION_CLOSED)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                finish(unauthorized = response?.code == HTTP_UNAUTHORIZED)
        }
        val socket = http.newWebSocket(request, listener)
        cont.invokeOnCancellation { socket.close(NORMAL_CLOSURE, null) }
    }

    private companion object {
        const val NORMAL_CLOSURE = 1000
        const val POLICY_VIOLATION = 1008
        const val SESSION_CLOSED = 4001
        const val HTTP_UNAUTHORIZED = 401
    }
}
