package com.familyconnect.app.core.session

import com.familyconnect.app.api.auth.AuthApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.core.session.tokenstore.AuthTokens
import com.familyconnect.app.core.session.tokenstore.TokenStore
import com.familyconnect.app.dto.AuthTokensResponse
import com.familyconnect.app.dto.LoginRequest
import com.familyconnect.app.dto.RegisterRequest
import com.familyconnect.app.dto.RegisteredProfile
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthSessionTest {
    private val now = 1_000_000L
    private val clock = Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC)
    private val expired = AuthTokens("old-access", "old-refresh", 0)
    private val fresh = AuthTokensResponse("new-access", "new-refresh", 900)

    @Test fun emptyStoreSignsOutAndValidStoredSessionSignsInWithoutRefresh() = runTest {
        val api = FakeApi()
        val empty = AuthSession(FakeStore(), api, clock, backgroundScope)
        val valid = AuthSession(FakeStore(expired.copy(expiresAtMillis = now + 60_000)), api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.SignedOut, empty.state.value)
        assertEquals(SessionState.SignedIn, valid.state.value)
        assertEquals(0, api.refreshCalls)
    }

    @Test fun readFailureCanBeRetried() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000)).apply { failRead = true }
        val session = AuthSession(store, FakeApi(), clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.Unavailable, session.state.value)
        store.failRead = false
        assertNotNull(session.retryRestore())
        runCurrent()
        assertEquals(SessionState.SignedIn, session.state.value)
    }

    @Test fun offlineOrServerFailureAtLaunchKeepsTheSessionAndItsSavedData() = runTest {
        for (error in listOf(ApiError.Network, ApiError.Unexpected(503, null))) {
            val store = FakeStore(expired)
            val api = FakeApi().apply { refreshResult = ApiResult.Failure(error) }
            val cache = FakeCache()
            val session = AuthSession(store, api, clock, backgroundScope, cache)
            runCurrent()
            assertEquals(SessionState.SignedIn, session.state.value)
            assertEquals(expired, store.saved)
            assertEquals(0, cache.purges)

            // Back online: the first request refreshes the token, or learns that the session is over.
            api.refreshResult = ApiResult.Success(fresh)
            assertEquals("new-access", session.refresh(session.current()!!)?.value)
            assertEquals("new-refresh", store.saved?.refreshToken)
            api.refreshResult = ApiResult.Failure(ApiError.Unauthorized)
            assertNull(session.refresh(session.current()!!))
            assertEquals(SessionState.SignedOut, session.state.value)
            assertEquals(1, cache.purges)
        }
    }

    @Test fun rejectedRefreshClearsSession() = runTest {
        val store = FakeStore(expired)
        val api = FakeApi().apply { refreshResult = ApiResult.Failure(ApiError.Unauthorized) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(session.current())
        assertNull(store.saved)
    }

    @Test fun failedRotationWriteRetainsNewPairForStorageRetryWithoutAnotherRefresh() = runTest {
        val store = FakeStore(expired).apply { failWrite = true }
        val api = FakeApi().apply { refreshResult = ApiResult.Success(fresh) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.Unavailable, session.state.value)
        assertNull(session.current())
        assertEquals(expired, store.saved)
        session.retryRestore()
        runCurrent()
        assertEquals(SessionState.Unavailable, session.state.value)
        assertEquals(1, api.refreshCalls)
        store.failWrite = false
        session.retryRestore()
        runCurrent()
        assertEquals(SessionState.SignedIn, session.state.value)
        assertEquals(AuthTokens("new-access", "new-refresh", now + 900_000), store.saved)
        assertEquals("new-access", session.current()?.value)
        assertEquals(1, api.refreshCalls)
        val reopened = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.SignedIn, reopened.state.value)
        assertEquals(1, api.refreshCalls)
    }

    @Test fun requestRefreshWriteFailureBlocksReplayUntilStorageRetry() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000))
        val api = FakeApi().apply { refreshResult = ApiResult.Success(fresh) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val token = requireNotNull(session.current())
        store.failWrite = true
        val refresh = async { runCatching { session.refresh(token) } }
        runCurrent()
        assertTrue(refresh.await().exceptionOrNull() is IOException)
        assertEquals(SessionState.Unavailable, session.state.value)
        assertEquals(RefreshOutcome.Transient, session.refreshTokens(token))
        store.failWrite = false
        session.retryRestore()
        runCurrent()
        assertEquals(SessionState.SignedIn, session.state.value)
        assertEquals(1, api.refreshCalls)
    }

    @Test fun signOutDiscardsPendingRotationWrite() = runTest {
        val store = FakeStore(expired).apply { failWrite = true }
        val api = FakeApi().apply { refreshResult = ApiResult.Success(fresh) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        session.signOut()
        runCurrent()
        assertEquals("new-refresh", api.loggedOutToken)
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(session.current())
        assertNull(store.saved)
        assertNull(session.retryRestore())
    }

    @Test fun signOutClearsPendingInvite() = runTest {
        val pending = FakePendingInvites("0123456789ABCDEF")
        val session = AuthSession(
            FakeStore(expired.copy(expiresAtMillis = now + 60_000)), FakeApi(), clock, backgroundScope,
            pendingInvites = pending,
        )
        runCurrent()
        assertEquals(SessionState.SignedIn, session.state.value)
        session.signOut()
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(pending.token.value)
        assertEquals(1, pending.clearCalls)
    }

    @Test fun concurrentRequestsShareRefreshAndLateOldGenerationUsesNewPair() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000))
        val response = CompletableDeferred<ApiResult<AuthTokensResponse>>()
        val api = FakeApi().apply { refreshResponse = response }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val token = requireNotNull(session.current())
        val first = async { session.refresh(token) }
        val second = async { session.refresh(token) }
        runCurrent()
        assertEquals(1, api.refreshCalls)
        response.complete(ApiResult.Success(fresh))
        runCurrent()
        assertEquals(first.await(), second.await())
        assertEquals(first.await(), session.refresh(token))
        assertEquals(1, api.refreshCalls)
    }

    @Test fun offlineLogoutClearFailureCanRetryWithoutRestoringSavedCredentials() = runTest {
        val saved = expired.copy(expiresAtMillis = now + 60_000)
        val store = FakeStore(saved)
        val api = FakeApi().apply { logoutResult = ApiResult.Failure(ApiError.Network) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val oldToken = requireNotNull(session.current())
        store.failClear = true
        session.signOut()
        runCurrent()
        assertEquals(SessionState.SignOutFailed, session.state.value)
        assertEquals(SignOutResult.LocalClearFailed, session.signOutResult.value)
        assertNull(session.current())
        assertEquals(RefreshOutcome.Stale, session.refreshTokens(oldToken))
        assertEquals(saved, store.saved)
        assertNotNull(session.retryRestore())
        runCurrent()
        assertEquals(SessionState.SignOutFailed, session.state.value)
        assertEquals(1, store.readCalls)
        store.failClear = false
        assertNotNull(session.retryRestore())
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(session.current())
        assertNull(store.saved)
        assertNull(session.signOutResult.value)
        assertEquals(1, store.readCalls)
        val reopened = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.SignedOut, reopened.state.value)
        assertEquals(0, api.refreshCalls)
    }

    @Test fun rejectedRefreshClearFailureAlsoRequiresLocalClearRetry() = runTest {
        val store = FakeStore(expired).apply { failClear = true }
        val api = FakeApi().apply { refreshResult = ApiResult.Failure(ApiError.Unauthorized) }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(SessionState.SignOutFailed, session.state.value)
        assertNull(session.current())
        assertEquals(expired, store.saved)
        store.failClear = false
        session.retryRestore()
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(store.saved)
        assertEquals(1, api.refreshCalls)
        assertEquals(1, store.readCalls)
    }

    @Test fun lateLogoutResponseDoesNotReportAlreadyResolvedClearFailure() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000))
        val response = CompletableDeferred<ApiResult<Unit>>()
        val api = FakeApi().apply { logoutResponse = response }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        store.failClear = true
        session.signOut()
        runCurrent()
        assertEquals(SessionState.SignOutFailed, session.state.value)
        store.failClear = false
        session.retryRestore()
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        response.complete(ApiResult.Failure(ApiError.Network))
        runCurrent()
        assertEquals(SignOutResult.ServerUnconfirmed, session.signOutResult.value)
        assertNull(store.saved)
    }

    @Test fun lateLoginAfterLogoutIsCancelledAndItsTokensAreRevoked() = runTest {
        val store = FakeStore()
        val response = CompletableDeferred<ApiResult<AuthTokensResponse>>()
        val api = FakeApi().apply { login = { response.await() } }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val pending = async { runCatching { session.signIn("first@example.com", "synthetic password") } }
        runCurrent()
        session.signOut()
        runCurrent()
        response.complete(ApiResult.Success(fresh))
        runCurrent()
        assertTrue(pending.await().exceptionOrNull() is CancellationException)
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(store.saved)
        assertNull(session.current())
        assertEquals("new-refresh", api.loggedOutToken)
    }

    @Test fun olderLoginCannotReplaceNewerSuccessfulLogin() = runTest {
        val store = FakeStore()
        val firstResponse = CompletableDeferred<ApiResult<AuthTokensResponse>>()
        val api = FakeApi().apply {
            login = { request ->
                if (request.email == "first@example.com") firstResponse.await()
                else ApiResult.Success(fresh)
            }
        }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val first = async { runCatching { session.signIn("first@example.com", "synthetic password") } }
        runCurrent()
        assertEquals(ApiResult.Success(Unit), session.signIn("second@example.com", "synthetic password"))
        val active = session.current()
        firstResponse.complete(ApiResult.Success(AuthTokensResponse("stale-access", "stale-refresh", 900)))
        runCurrent()
        assertTrue(first.await().exceptionOrNull() is CancellationException)
        assertEquals(SessionState.SignedIn, session.state.value)
        assertEquals(active, session.current())
        assertEquals("new-refresh", store.saved?.refreshToken)
        assertEquals("stale-refresh", api.loggedOutToken)
    }

    @Test fun newerPendingLoginSupersedesOldLoginEvenBeforeItCompletes() = runTest {
        val store = FakeStore()
        val firstResponse = CompletableDeferred<ApiResult<AuthTokensResponse>>()
        val secondResponse = CompletableDeferred<ApiResult<AuthTokensResponse>>()
        val api = FakeApi().apply {
            login = { request ->
                if (request.email == "first@example.com") firstResponse.await() else secondResponse.await()
            }
        }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        val first = async { runCatching { session.signIn("first@example.com", "synthetic password") } }
        runCurrent()
        val second = async { session.signIn("second@example.com", "synthetic password") }
        runCurrent()
        firstResponse.complete(ApiResult.Success(AuthTokensResponse("stale-access", "stale-refresh", 900)))
        runCurrent()
        assertTrue(first.await().exceptionOrNull() is CancellationException)
        assertNull(store.saved)
        assertEquals(SessionState.SignedOut, session.state.value)
        secondResponse.complete(ApiResult.Success(fresh))
        runCurrent()
        assertEquals(ApiResult.Success(Unit), second.await())
        assertEquals("new-refresh", store.saved?.refreshToken)
        assertEquals(SessionState.SignedIn, session.state.value)
    }

    @Test fun currentLoginFailurePreservesExistingSession() = runTest {
        val saved = expired.copy(expiresAtMillis = now + 60_000)
        val store = FakeStore(saved)
        val api = FakeApi().apply { login = { ApiResult.Failure(ApiError.Unauthorized) } }
        val session = AuthSession(store, api, clock, backgroundScope)
        runCurrent()
        assertEquals(ApiResult.Failure(ApiError.Unauthorized), session.signIn("first@example.com", "incorrect"))
        assertEquals(saved, store.saved)
        assertEquals(SessionState.SignedIn, session.state.value)
        assertNull(api.loggedOutToken)
    }

    @Test fun signOutWipesTheOfflineCache() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000))
        val cache = FakeCache()
        val session = AuthSession(store, FakeApi(), clock, backgroundScope, cache)
        runCurrent()
        assertEquals(0, cache.purges)
        session.signOut()
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertEquals(1, cache.purges)
        assertNull(store.saved)
    }

    @Test fun rejectedRefreshAlsoWipesTheOfflineCache() = runTest {
        val cache = FakeCache()
        val api = FakeApi().apply { refreshResult = ApiResult.Failure(ApiError.Unauthorized) }
        val session = AuthSession(FakeStore(expired), api, clock, backgroundScope, cache)
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertEquals(1, cache.purges)
    }

    @Test fun cacheWipeFailureBlocksSignOutUntilRetrySucceeds() = runTest {
        val store = FakeStore(expired.copy(expiresAtMillis = now + 60_000))
        val cache = FakeCache().apply { fail = true }
        val session = AuthSession(store, FakeApi(), clock, backgroundScope, cache)
        runCurrent()
        session.signOut()
        runCurrent()
        assertEquals(SessionState.SignOutFailed, session.state.value)
        assertNull(session.current())
        cache.fail = false
        assertNotNull(session.retryRestore())
        runCurrent()
        assertEquals(SessionState.SignedOut, session.state.value)
        assertEquals(1, cache.purges)
    }

    @Test fun signInStartsFromAnEmptyCache() = runTest {
        val cache = FakeCache()
        val api = FakeApi().apply { login = { ApiResult.Success(fresh) } }
        val session = AuthSession(FakeStore(), api, clock, backgroundScope, cache)
        runCurrent()
        assertEquals(ApiResult.Success(Unit), session.signIn("b@example.test", "password"))
        assertEquals(SessionState.SignedIn, session.state.value)
        assertEquals(1, cache.purges)
    }

    @Test fun signInFailsWhenTheOldCacheCannotBeWiped() = runTest {
        val store = FakeStore()
        val cache = FakeCache().apply { fail = true }
        val api = FakeApi().apply { login = { ApiResult.Success(fresh) } }
        val session = AuthSession(store, api, clock, backgroundScope, cache)
        runCurrent()
        assertEquals(ApiResult.Failure(ApiError.Storage), session.signIn("b@example.test", "password"))
        assertEquals(SessionState.SignedOut, session.state.value)
        assertNull(store.saved)
    }

    private class FakePendingInvites(initial: String?) : PendingInviteStore {
        private val _token = MutableStateFlow(initial)
        override val token: StateFlow<String?> = _token
        var clearCalls = 0
        override suspend fun save(token: String) { _token.value = token }
        override suspend fun clear() { clearCalls++; _token.value = null }
        override suspend fun take(): String? {
            val value = _token.value
            _token.value = null
            return value
        }
    }

    private class FakeCache : SessionCachePurger {
        var fail = false
        var purges = 0
        override suspend fun purgeAll() {
            if (fail) throw IOException("Synthetic cache wipe failure")
            purges++
        }
    }

    private class FakeStore(var saved: AuthTokens? = null) : TokenStore {
        var failRead = false
        var failWrite = false
        var failClear = false
        var readCalls = 0
        override suspend fun read(): AuthTokens? {
            readCalls++
            if (failRead) throw IOException("Synthetic read failure")
            return saved
        }
        override suspend fun write(tokens: AuthTokens) {
            if (failWrite) throw IOException("Synthetic write failure")
            saved = tokens
        }
        override suspend fun clear() {
            if (failClear) throw IOException("Synthetic clear failure")
            saved = null
        }
    }

    private class FakeApi : AuthApi {
        var login: suspend (LoginRequest) -> ApiResult<AuthTokensResponse> = { error("unused") }
        var refreshCalls = 0
        var refreshResult: ApiResult<AuthTokensResponse> = ApiResult.Failure(ApiError.Network)
        var refreshResponse: CompletableDeferred<ApiResult<AuthTokensResponse>>? = null
        var loggedOutToken: String? = null
        var logoutResult: ApiResult<Unit> = ApiResult.Success(Unit)
        var logoutResponse: CompletableDeferred<ApiResult<Unit>>? = null
        override suspend fun register(request: RegisterRequest): ApiResult<RegisteredProfile> = error("unused")
        override suspend fun login(request: LoginRequest) = login.invoke(request)
        override suspend fun refresh(refreshToken: String): ApiResult<AuthTokensResponse> {
            refreshCalls++
            return refreshResponse?.await() ?: refreshResult
        }
        override suspend fun logout(refreshToken: String): ApiResult<Unit> {
            loggedOutToken = refreshToken
            return logoutResponse?.await() ?: logoutResult
        }
    }
}
