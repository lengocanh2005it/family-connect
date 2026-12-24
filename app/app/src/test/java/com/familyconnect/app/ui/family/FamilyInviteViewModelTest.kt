package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.family.FamilyInvite
import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.InvitePreview
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.family.RetrofitFamilyInviteRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import com.familyconnect.app.core.session.pendinginvite.PendingInviteStore
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.ui.family.invite.InviteState
import com.familyconnect.app.ui.family.invite.InviteViewModel
import com.familyconnect.app.ui.family.invite.JoinFamilyState
import com.familyconnect.app.ui.family.invite.JoinFamilyViewModel
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyInviteViewModelTest {
    @Before fun setMain() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun inviteTargetsOnlyTheOpenFamilyAndRequiresATap() = runTest {
        val repository = FakeInvites()
        val vm = InviteViewModel(SavedStateHandle(mapOf("familyId" to "family-b")), repository)
        vm.state.test {
            assertEquals(InviteState.Idle, awaitItem())
            assertTrue(repository.invited.isEmpty())
            vm.create()
            vm.create()
            assertEquals(InviteState.Creating(null), awaitItem())
            val ready = awaitItem() as InviteState.Ready
            assertEquals(TOKEN, ready.invite.token)
            assertEquals(listOf("family-b"), repository.invited)

            repository.createResult = ApiResult.Failure(ApiError.Network)
            vm.create()
            assertEquals(InviteState.Creating(ready), awaitItem())
            val error = awaitItem() as InviteState.Error
            assertEquals(UiText(R.string.family_invite_create_failed), error.message)
            assertEquals(ready, error.previous)
        }
    }

    @Test fun invalidServerInviteUsesAnAppMessage() = runTest {
        val repository = FakeInvites().apply {
            createResult = ApiResult.Success(FamilyInvite("server detail", "2099-01-01T00:00:00.000Z"))
        }
        val vm = InviteViewModel(SavedStateHandle(mapOf("familyId" to "family-b")), repository)
        vm.state.test {
            assertEquals(InviteState.Idle, awaitItem())
            vm.create()
            assertEquals(InviteState.Creating(null), awaitItem())
            assertEquals(
                InviteState.Error(UiText(R.string.family_invite_invalid_server), previous = null),
                awaitItem(),
            )
        }
    }

    @Test fun scanningPreviewsWithoutClaimingAndClaimTimeoutRetriesTheSameToken() = runTest {
        val repository = FakeInvites()
        val vm = JoinFamilyViewModel(repository, FakePendingInvites())
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.scanned(TOKEN)
            assertEquals(TOKEN, vm.token.value)
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            val ready = awaitItem() as JoinFamilyState.PreviewReady
            assertEquals(TOKEN, ready.token)
            assertEquals("Family B", ready.familyName)
            assertEquals("Ana", ready.inviterName)
            assertEquals(Instant.parse("2099-01-01T00:00:00.000Z"), ready.expiresAt)
            assertTrue(repository.claimed.isEmpty())
            vm.join()
            vm.join()
            assertEquals(JoinFamilyState.Joining(ready), awaitItem())
            val error = awaitItem() as JoinFamilyState.Error
            assertEquals(UiText(R.string.join_error_confirm_failed), error.message)
            assertEquals(ready, error.previous)
            repository.claimResult = ApiResult.Success(MyFamily("family-b", "Family B", FamilyRole.MEMBER))
            vm.join()
            assertEquals(JoinFamilyState.Joining(ready), awaitItem())
            assertEquals(JoinFamilyState.Joined("family-b"), awaitItem())
        }
        assertEquals(listOf(TOKEN, TOKEN), repository.claimed)
        assertEquals(listOf(TOKEN), repository.previewed)
        assertEquals("", vm.token.value)
    }

    @Test fun scannedLinkPreviewsTheParsedToken() = runTest {
        val repository = FakeInvites()
        val vm = JoinFamilyViewModel(repository, FakePendingInvites())
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.scanned("https://sandbox-api.ngocanh2005it.site/join#$TOKEN")
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            assertEquals(TOKEN, (awaitItem() as JoinFamilyState.PreviewReady).token)
        }
        assertEquals(listOf(TOKEN), repository.previewed)
        assertTrue(repository.claimed.isEmpty())
    }

    @Test fun validationPreviewUsesAnAppMessage() = runTest {
        val repository = FakeInvites().apply {
            previewResult = ApiResult.Failure(ApiError.Validation("server detail"))
        }
        val vm = JoinFamilyViewModel(repository, FakePendingInvites())
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.scanned(TOKEN)
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            assertEquals(
                JoinFamilyState.Error(UiText(R.string.join_error_invalid_code), previous = JoinFamilyState.Editing),
                awaitItem(),
            )
        }
    }

    @Test fun typedCodePreviewsBeforeClaimingAndRejectsForeignQr() = runTest {
        val repository = FakeInvites()
        repository.claimResult = ApiResult.Success(MyFamily("family-c", "Family C", FamilyRole.MEMBER))
        val vm = JoinFamilyViewModel(repository, FakePendingInvites())
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.updateToken(TOKEN)
            vm.scanned("https://example.test")
            assertEquals(
                JoinFamilyState.Error(UiText(R.string.join_error_invalid_qr), previous = JoinFamilyState.Editing),
                awaitItem(),
            )
            assertEquals("", vm.token.value)
            assertTrue(repository.claimed.isEmpty() && repository.previewed.isEmpty())
            vm.updateToken(" o123-4567-89ab-cdef ")
            assertEquals(JoinFamilyState.Editing, awaitItem())
            assertTrue(repository.claimed.isEmpty())
            vm.preview()
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            val ready = awaitItem() as JoinFamilyState.PreviewReady
            assertEquals(TOKEN, ready.token)
            vm.join()
            assertEquals(JoinFamilyState.Joining(ready), awaitItem())
            assertEquals(JoinFamilyState.Joined("family-c"), awaitItem())
        }
        assertEquals(listOf(TOKEN), repository.claimed)
        assertEquals(listOf(TOKEN), repository.previewed)
    }

    @Test fun pendingTokenFromLinkAutoPreviewsAndTapClaimsOnce() = runTest {
        val repository = FakeInvites().apply { previewResult = fakePreview("Family B") }
        repository.claimResult = ApiResult.Success(MyFamily("family-b", "Family B", FamilyRole.MEMBER))
        val pending = FakePendingInvites(TOKEN)
        val vm = JoinFamilyViewModel(repository, pending)
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            val ready = awaitItem() as JoinFamilyState.PreviewReady
            assertEquals("Family B", ready.familyName)
            assertTrue(repository.claimed.isEmpty())
            assertEquals(null, pending.token.value)
            vm.join()
            assertEquals(JoinFamilyState.Joining(ready), awaitItem())
            assertEquals(JoinFamilyState.Joined("family-b"), awaitItem())
        }
        assertEquals(listOf(TOKEN), repository.previewed)
        assertEquals(listOf(TOKEN), repository.claimed)
        assertEquals(0, pending.clearCalls)

        // Re-entering the join screen must not replay the consumed pending token.
        val again = JoinFamilyViewModel(repository, pending)
        runCurrent()
        assertEquals(JoinFamilyState.Editing, again.state.value)
        assertEquals(listOf(TOKEN), repository.previewed)
    }

    @Test fun newestPendingLinkOverwritesTheOlderOne() = runTest {
        val repository = FakeInvites()
        val pending = FakePendingInvites()
        pending.save("1111111111111111")
        pending.save(TOKEN)
        JoinFamilyViewModel(repository, pending)
        runCurrent()
        // No Turbine here: the VM auto-previews from the fake store on the test clock.
        assertEquals(listOf(TOKEN), repository.previewed)
    }

    @Test fun terminalPreviewErrorsClearPendingAndNeverClaim() = runTest {
        val cases = listOf(
            ApiError.Unexpected(410, "INVITE_UNAVAILABLE") to
                UiText(R.string.join_error_unavailable),
            ApiError.Unexpected(404, "NOT_FOUND") to
                UiText(R.string.join_error_not_found),
            ApiError.Unexpected(409, "INVITE_ALREADY_USED") to
                UiText(R.string.join_error_already_used),
        )
        for ((error, message) in cases) {
            val repository = FakeInvites().apply { previewResult = ApiResult.Failure(error) }
            val pending = FakePendingInvites(TOKEN)
            val vm = JoinFamilyViewModel(repository, pending)
            vm.state.test {
                assertEquals(JoinFamilyState.Editing, awaitItem())
                assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
                assertEquals(JoinFamilyState.Error(message, previous = JoinFamilyState.Editing), awaitItem())
            }
            assertEquals(listOf(TOKEN), repository.previewed)
            assertTrue(repository.claimed.isEmpty())
            assertEquals(null, pending.token.value)
            assertEquals("", vm.token.value)
            // take() already consumed the pending token; terminal handling must not clear again,
            // or it would delete a newer link saved while this preview was in flight.
            assertEquals(0, pending.clearCalls)
        }
    }

    @Test fun newerLinkSavedDuringPreviewSurvivesTerminalErrorOfOlderLink() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeInvites().apply {
            previewGate = gate
            previewResult = ApiResult.Failure(ApiError.Unexpected(410, "INVITE_UNAVAILABLE"))
        }
        val pending = FakePendingInvites(TOKEN)
        JoinFamilyViewModel(repository, pending)
        runCurrent()
        assertEquals(listOf(TOKEN), repository.previewed)
        pending.save("AAAAAAAAAAAAAAAA")
        gate.complete(Unit)
        runCurrent()
        // The terminal error belongs to the older link's preview; the newer pending
        // link saved mid-flight must not be cleared before it gets consumed.
        assertEquals("AAAAAAAAAAAAAAAA", pending.token.value)
        assertEquals(0, pending.clearCalls)
    }

    @Test fun alreadyInFamilyExplainsThatTheExistingFamilyMustBeOpened() = runTest {
        val repository = FakeInvites().apply {
            claimResult = ApiResult.Failure(ApiError.Unexpected(409, "ALREADY_IN_FAMILY"))
        }
        val pending = FakePendingInvites(TOKEN)
        val vm = JoinFamilyViewModel(repository, pending)
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
            val ready = awaitItem() as JoinFamilyState.PreviewReady
            vm.join()
            assertEquals(JoinFamilyState.Joining(ready), awaitItem())
            assertEquals(
                JoinFamilyState.Error(
                    UiText(R.string.join_error_already_in_family),
                    returnToFamily = true,
                    previous = ready,
                ),
                awaitItem(),
            )
        }
        assertEquals(null, pending.token.value)
        // ALREADY_IN_FAMILY is not terminal for the invite: it stays unused server-side,
        // so the previewed token is retained for a retry after leaving the other Family.
        assertEquals(0, pending.clearCalls)
        assertEquals(TOKEN, vm.token.value)
    }

    @Test fun firstClaimAndHttpRetryBothOpenTheReturnedFamily() = runTest {
        val hints = FakeRealtimeHints()
        MockWebServer().use { server ->
            val retrofit = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                .build()
            val repository = com.familyconnect.app.core.cache.FakeCacheDao().let { dao ->
                val policy = com.familyconnect.app.core.cache.CachePolicy(com.familyconnect.app.core.cache.MutableClock())
                RetrofitFamilyInviteRepository(retrofit, Json, dao, com.familyconnect.app.core.cache.FakeCachePurger(dao, policy), hints)
            }

            for (status in listOf(201, 200)) {
                server.enqueue(
                    MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
                        .setBody("""{"familyName":"Family B","inviterName":"Ana","expiresAt":"2099-01-01T00:00:00.000Z"}"""),
                )
                server.enqueue(
                    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
                        .setBody("""{"id":"family-b","name":"Family B","role":"MEMBER"}"""),
                )
                val pending = FakePendingInvites()
                val vm = JoinFamilyViewModel(repository, pending)
                vm.state.test {
                    assertEquals(JoinFamilyState.Editing, awaitItem())
                    vm.scanned(TOKEN)
                    assertEquals(JoinFamilyState.Previewing(JoinFamilyState.Editing), awaitItem())
                    val ready = awaitItem() as JoinFamilyState.PreviewReady
                    vm.join()
                    assertEquals(JoinFamilyState.Joining(ready), awaitItem())
                    assertEquals(JoinFamilyState.Joined("family-b"), awaitItem())
                }
                val previewRequest = server.takeRequest()
                assertEquals("POST", previewRequest.method)
                assertEquals("/v1/invites/preview", previewRequest.path)
                assertEquals("""{"token":"$TOKEN"}""", previewRequest.body.readUtf8())
                val claimRequest = server.takeRequest()
                assertEquals("POST", claimRequest.method)
                assertEquals("/v1/invites/claim", claimRequest.path)
                assertEquals("""{"token":"$TOKEN"}""", claimRequest.body.readUtf8())
            }
            assertEquals("each join opens a new socket", 2, hints.reconnects)
        }
    }

    private class FakeInvites : FamilyInviteRepository {
        val invited = mutableListOf<String>()
        val claimed = mutableListOf<String>()
        val previewed = mutableListOf<String>()
        var claimResult: ApiResult<MyFamily> = ApiResult.Failure(ApiError.Network)
        var previewResult: ApiResult<InvitePreview> = fakePreview("Family B")
        var previewGate: CompletableDeferred<Unit>? = null
        var createResult: ApiResult<FamilyInvite> =
            ApiResult.Success(FamilyInvite(TOKEN, "2099-01-01T00:00:00.000Z"))

        override suspend fun createInvite(familyId: String): ApiResult<FamilyInvite> {
            invited += familyId
            return createResult
        }

        override suspend fun preview(token: String): ApiResult<InvitePreview> {
            previewed += token
            previewGate?.await()
            return previewResult
        }

        override suspend fun claim(token: String): ApiResult<MyFamily> {
            claimed += token
            return claimResult
        }
    }

    internal class FakePendingInvites(initial: String? = null) : PendingInviteStore {
        private val _token = MutableStateFlow(initial)
        override val token: StateFlow<String?> = _token
        var clearCalls = 0

        override suspend fun save(token: String) { _token.value = token }
        override suspend fun clear() {
            clearCalls++
            _token.value = null
        }
        override suspend fun take(): String? {
            val value = _token.value
            _token.value = null
            return value
        }
    }

    private companion object {
        const val TOKEN = "0123456789ABCDEF"
        fun fakePreview(familyName: String): ApiResult<InvitePreview> =
            ApiResult.Success(InvitePreview(familyName, "Ana", "2099-01-01T00:00:00.000Z"))
    }
}
