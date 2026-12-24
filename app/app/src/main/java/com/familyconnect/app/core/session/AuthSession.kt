package com.familyconnect.app.core.session

import com.familyconnect.app.api.auth.AuthApi
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.core.session.tokenstore.AuthTokens
import com.familyconnect.app.core.session.tokenstore.TokenStore
import com.familyconnect.app.di.SessionScope
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.AuthTokensResponse
import com.familyconnect.app.dto.LoginRequest
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SessionState {
    data object Restoring : SessionState
    data object SignedIn : SessionState
    data object SignedOut : SessionState
    data object Unavailable : SessionState
    data object SignOutFailed : SessionState
}

enum class SignOutResult {
    Completed,

    ServerUnconfirmed,

    LocalClearFailed,
}

internal sealed interface RefreshOutcome {
    data class Refreshed(val token: AccessToken) : RefreshOutcome
    data object SignedOut : RefreshOutcome
    data object Transient : RefreshOutcome
    data object Stale : RefreshOutcome
}

@Singleton
class AuthSession @Inject constructor(
    private val store: TokenStore,
    private val api: AuthApi,
    private val clock: Clock,
    @SessionScope private val scope: CoroutineScope,
    private val cache: SessionCachePurger = SessionCachePurger {},
    private val pendingInvites: PendingInviteStore? = null,
) : AccessTokenProvider {
    private data class Snapshot(
        val sessionId: Long,
        val generation: Long,
        val tokens: AuthTokens?,
        val needsPersistence: Boolean = false,
        val needsClear: Boolean = false,
    ) {
        fun accessToken() = tokens?.let { AccessToken(it.accessToken, sessionId, generation) }
    }

    private val mutex = Mutex()
    private val _state = MutableStateFlow<SessionState>(SessionState.Restoring)
    val state = _state.asStateFlow()
    private val _signOutResult = MutableStateFlow<SignOutResult?>(null)
    val signOutResult = _signOutResult.asStateFlow()

    @Volatile private var snapshot = Snapshot(0, 0, null)
    private var refreshing: CompletableDeferred<RefreshOutcome>? = null
    private var signInAttempt = 0L

    init {
        scope.launch { restore() }
    }

    override fun current(): AccessToken? = snapshot.takeUnless { it.needsPersistence }?.accessToken()

    override suspend fun refresh(expired: AccessToken): AccessToken? = when (val outcome = refreshTokens(expired)) {
        is RefreshOutcome.Refreshed -> outcome.token
        RefreshOutcome.SignedOut, RefreshOutcome.Stale -> null
        RefreshOutcome.Transient -> throw IOException("Session refresh failed; the session is kept")
    }

    suspend fun signIn(email: String, password: String): ApiResult<Unit> {
        val attempt = mutex.withLock {
            signInAttempt += 1
            snapshot.sessionId to signInAttempt
        }
        val result = api.login(LoginRequest(email, password))
        return mutex.withLock {
            if (snapshot.sessionId != attempt.first || signInAttempt != attempt.second) {
                if (result is ApiResult.Success) scope.launch { api.logout(result.value.refreshToken) }
                throw CancellationException("Sign-in was superseded by another session operation")
            }
            val tokens = when (result) {
                is ApiResult.Failure -> return@withLock result
                is ApiResult.Success -> result.value.toTokens()
            }
            try {
                cache.purgeAll()
                store.write(tokens)
            } catch (_: IOException) {
                scope.launch { api.logout(tokens.refreshToken) }
                return@withLock ApiResult.Failure(ApiError.Storage)
            }
            snapshot = Snapshot(snapshot.sessionId + 1, 0, tokens)
            refreshing = null
            _signOutResult.value = null
            _state.value = SessionState.SignedIn
            ApiResult.Success(Unit)
        }
    }

    fun signOut(): Job = scope.launch {
        val (refreshToken, endedSession) = mutex.withLock {
            val token = snapshot.tokens?.refreshToken
            endSessionLocked()
            token to snapshot.sessionId
        }
        val revoked = refreshToken == null || api.logout(refreshToken) is ApiResult.Success
        mutex.withLock {
            if (snapshot.sessionId != endedSession) return@withLock
            _signOutResult.value = when {
                snapshot.needsClear -> SignOutResult.LocalClearFailed
                revoked -> SignOutResult.Completed
                else -> SignOutResult.ServerUnconfirmed
            }
        }
    }

    fun signOutResultShown() {
        _signOutResult.value = null
    }

    fun retryRestore(): Job? {
        val state = _state.value
        if (state != SessionState.Unavailable && state != SessionState.SignOutFailed) return null
        if (!_state.compareAndSet(state, SessionState.Restoring)) return null
        return scope.launch { restore() }
    }

    internal suspend fun refreshTokens(expired: AccessToken): RefreshOutcome {
        val pending = mutex.withLock {
            val current = snapshot
            val tokens = current.tokens
            if (current.sessionId != expired.sessionId || tokens == null) return RefreshOutcome.Stale
            if (current.needsPersistence) return RefreshOutcome.Transient
            if (current.generation != expired.generation) return RefreshOutcome.Refreshed(current.accessToken()!!)
            refreshing ?: startRefreshLocked(current, tokens.refreshToken)
        }
        return pending.await()
    }

    private suspend fun restore() {
        val saved = try {
            mutex.withLock {
                if (snapshot.needsClear) {
                    store.clear()
                    cache.purgeAll()
                    snapshot = snapshot.copy(needsClear = false)
                    _signOutResult.compareAndSet(SignOutResult.LocalClearFailed, null)
                } else if (snapshot.tokens == null) {
                    snapshot = snapshot.copy(tokens = store.read())
                }
                if (snapshot.needsPersistence) {
                    store.write(requireNotNull(snapshot.tokens))
                    snapshot = snapshot.copy(needsPersistence = false)
                }
                snapshot
            }
        } catch (_: IOException) {
            val failure = if (snapshot.needsClear) SessionState.SignOutFailed else SessionState.Unavailable
            _state.compareAndSet(SessionState.Restoring, failure)
            return
        }
        val token = saved.accessToken()
        val expiresAt = saved.tokens?.expiresAtMillis
        val next = when {
            token == null || expiresAt == null -> SessionState.SignedOut
            expiresAt - EXPIRY_MARGIN_MS > clock.millis() -> SessionState.SignedIn
            else -> when (refreshTokens(token)) {
                // No answer from the server (offline, 5xx) is not a refusal: the saved data stays readable, and the
                // first request that gets through refreshes the token or ends the session.
                is RefreshOutcome.Refreshed, RefreshOutcome.Transient -> SessionState.SignedIn
                RefreshOutcome.SignedOut, RefreshOutcome.Stale -> SessionState.SignedOut
            }
        }
        _state.compareAndSet(SessionState.Restoring, next)
    }

    private fun startRefreshLocked(from: Snapshot, refreshToken: String): CompletableDeferred<RefreshOutcome> {
        val pending = CompletableDeferred<RefreshOutcome>()
        refreshing = pending
        scope.launch {
            try {
                pending.complete(applyRefresh(from, pending, api.refresh(refreshToken)))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutex.withLock { if (refreshing === pending) refreshing = null }
            } finally {
                pending.complete(RefreshOutcome.Transient)
            }
        }
        return pending
    }

    private suspend fun applyRefresh(
        from: Snapshot,
        pending: CompletableDeferred<RefreshOutcome>,
        result: ApiResult<AuthTokensResponse>,
    ): RefreshOutcome = mutex.withLock {
        if (refreshing === pending) refreshing = null
        when {
            snapshot.sessionId != from.sessionId || snapshot.generation != from.generation -> RefreshOutcome.Stale
            result is ApiResult.Success -> {
                val tokens = result.value.toTokens()
                val next = Snapshot(from.sessionId, from.generation + 1, tokens, needsPersistence = true)
                try {
                    store.write(tokens)
                } catch (_: IOException) {
                    snapshot = next
                    _state.value = SessionState.Unavailable
                    return@withLock RefreshOutcome.Transient
                }
                snapshot = next.copy(needsPersistence = false)
                RefreshOutcome.Refreshed(next.accessToken()!!)
            }
            result.endsSession() -> {
                endSessionLocked()
                RefreshOutcome.SignedOut
            }
            else -> RefreshOutcome.Transient
        }
    }

    private suspend fun endSessionLocked() {
        snapshot = Snapshot(snapshot.sessionId + 1, 0, null, needsClear = true)
        refreshing = null
        _state.value = SessionState.Restoring
        try {
            store.clear()
            pendingInvites?.clear()
            cache.purgeAll()
            snapshot = snapshot.copy(needsClear = false)
            _state.value = SessionState.SignedOut
        } catch (_: IOException) {
            _state.value = SessionState.SignOutFailed
        }
    }

    private fun ApiResult<*>.endsSession() = this is ApiResult.Failure &&
        (error == ApiError.Unauthorized || error is ApiError.Validation)

    private fun AuthTokensResponse.toTokens() =
        AuthTokens(accessToken, refreshToken, clock.millis() + expiresIn * 1_000)

    private companion object {
        const val EXPIRY_MARGIN_MS = 30_000L
    }
}
