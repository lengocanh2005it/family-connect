package com.familyconnect.app.ui.family.join

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.network.apiError
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.dto.CreatedInvite
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.repository.inviterepository.InviteRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class JoinFamilyViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val family = ClaimedFamily("family-id", "Test family", "MEMBER")
    private val payload = InviteQrPayload("api.example.com")

    private class FakeInviteRepository : InviteRepository {
        val claimed = mutableListOf<String>()
        var result: suspend () -> ApiResult<ClaimedFamily> = { error("not set") }
        override suspend fun claim(token: String): ApiResult<ClaimedFamily> {
            claimed += token
            return result()
        }
        override suspend fun myFamilies(): ApiResult<List<ClaimedFamily>> = error("not used when joining")
        override suspend fun createInvite(familyId: String): ApiResult<CreatedInvite> = error("not used when joining")
    }

    @Test
    fun typedCodeIsNormalizedAndJoinNavigatesWithServerFamily() = runTest(dispatcher) {
        val repository = FakeInviteRepository().apply { result = { ApiResult.Success(family) } }
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        vm.state.test {
            assertEquals(JoinFamilyUiState.Idle, awaitItem())
            vm.updateCode(" o123-4567 89ab-cdel ")
            vm.join()
            assertEquals(JoinFamilyUiState.Submitting, awaitItem())
            assertEquals(JoinFamilyUiState.Joined(family), awaitItem())
        }
        assertEquals(listOf("0123456789ABCDE1"), repository.claimed)
    }

    @Test
    fun unavailableInviteBecomesFailureAndClearsAfterShown() = runTest(dispatcher) {
        val repository = FakeInviteRepository().apply { result = { ApiResult.Failure(ApiError.InviteUnavailable) } }
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        vm.updateCode("0123456789ABCDEF")
        vm.join()
        advanceUntilIdle()
        assertEquals(JoinFamilyUiState.Failed(ApiError.InviteUnavailable), vm.state.value)
        vm.errorShown()
        assertEquals(JoinFamilyUiState.Idle, vm.state.value)
    }

    @Test
    fun malformedCodeFailsLocallyWithoutCallingTheServer() = runTest(dispatcher) {
        val repository = FakeInviteRepository()
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        for (typed in listOf("", "0123", "0123456789ABCDEU", "0123456789ABCDEF0")) {
            vm.updateCode(typed)
            vm.join()
            assertEquals(JoinFamilyUiState.Failed(ApiError.Validation(null)), vm.state.value)
            vm.errorShown()
        }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), repository.claimed)
    }

    @Test
    fun repeatedTapsWhileSubmittingSendOneClaim() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<ClaimedFamily>>()
        val repository = FakeInviteRepository().apply { result = { response.await() } }
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        vm.updateCode("0123456789ABCDEF")
        repeat(3) { vm.join() }
        advanceUntilIdle()
        response.complete(ApiResult.Success(family))
        advanceUntilIdle()
        vm.join()
        advanceUntilIdle()
        assertEquals(JoinFamilyUiState.Joined(family), vm.state.value)
        assertEquals(1, repository.claimed.size)
    }

    @Test
    fun recreationKeepsTheTypedCode() {
        val saved = SavedStateHandle()
        JoinFamilyViewModel(saved, FakeInviteRepository(), payload).updateCode("0123-4567")
        assertEquals("0123-4567", JoinFamilyViewModel(saved, FakeInviteRepository(), payload).code.value)
    }

    @Test
    fun goneInviteResponseMapsToInviteUnavailable() {
        val body = """{"code":"INVITE_UNAVAILABLE","message":"Invite is invalid or has expired"}"""
        assertEquals(ApiError.InviteUnavailable, Json.apiError(410, body))
        assertEquals(ApiError.Unexpected(410, null), Json.apiError(410, null))
    }

    @Test
    fun errorsMapToUserMessages() {
        assertEquals(
            "This code is invalid or has expired. Ask the family owner for a new one.",
            ApiError.InviteUnavailable.joinMessage(),
        )
        assertEquals("Check the code. It has 16 letters and numbers.", ApiError.Validation(null).joinMessage())
        assertEquals("Unable to join the family. Please try again.", ApiError.Unexpected(500, null).joinMessage())
        assertEquals("Too many attempts. Try again in 2 minutes.", ApiError.RateLimited(120).joinMessage())
        assertNull(canonicalInviteCode("0123456789ABCDEU"))
    }

    @Test
    fun scannedInviteQrTakesTheSameClaimPath() = runTest(dispatcher) {
        val repository = FakeInviteRepository().apply { result = { ApiResult.Success(family) } }
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        vm.state.test {
            assertEquals(JoinFamilyUiState.Idle, awaitItem())
            vm.onScanned("https://API.Example.com/join#0123456789ABCDEF")
            assertEquals(JoinFamilyUiState.Submitting, awaitItem())
            assertEquals(JoinFamilyUiState.Joined(family), awaitItem())
        }
        assertEquals(listOf("0123456789ABCDEF"), repository.claimed)
    }

    @Test
    fun foreignQrCodesAreRejectedWithoutCallingTheServer() = runTest(dispatcher) {
        val repository = FakeInviteRepository()
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        val foreign = listOf(
            null,
            "",
            "0123456789ABCDEF",
            "familyconnect://join?code=0123456789ABCDEF",
            "http://api.example.com/join#0123456789ABCDEF",
            "https://evil.example.com/join#0123456789ABCDEF",
            "https://api.example.com.evil.test/join#0123456789ABCDEF",
            "https://api.example.com:8443/join#0123456789ABCDEF",
            "https://user@api.example.com/join#0123456789ABCDEF",
            "https://api.example.com/leave#0123456789ABCDEF",
            "https://api.example.com/join/#0123456789ABCDEF",
            "https://api.example.com/join?code=0123456789ABCDEF",
            "https://api.example.com/join?x=1#0123456789ABCDEF",
            "https://api.example.com/join#0123456789abcdef",
            "https://api.example.com/join#0123456789ABCDEU",
            "https://api.example.com/join#0123456789ABCDEF0",
            "https://api.example.com/join#0123456789ABCDEF&next=x",
            "https://api.example.com/join#0123456789ABCDEF junk",
        )
        for (raw in foreign) {
            vm.onScanned(raw)
            assertEquals(raw, JoinFamilyUiState.NotAnInviteQr, vm.state.value)
            vm.errorShown()
            assertEquals(JoinFamilyUiState.Idle, vm.state.value)
        }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), repository.claimed)
    }

    @Test
    fun scanWhileSubmittingIsIgnored() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<ClaimedFamily>>()
        val repository = FakeInviteRepository().apply { result = { response.await() } }
        val vm = JoinFamilyViewModel(SavedStateHandle(), repository, payload)
        vm.onScanned(payload.encode("0123456789ABCDEF"))
        vm.onScanned(payload.encode("FEDCBA9876543210"))
        vm.onScanned("not an invite")
        advanceUntilIdle()
        assertEquals(JoinFamilyUiState.Submitting, vm.state.value)
        response.complete(ApiResult.Failure(ApiError.InviteUnavailable))
        advanceUntilIdle()
        assertEquals(JoinFamilyUiState.Failed(ApiError.InviteUnavailable), vm.state.value)
        assertEquals(listOf("0123456789ABCDEF"), repository.claimed)
    }

    @Test
    fun payloadIsTheSpecJoinLinkOnTheConfiguredHost() {
        assertEquals("https://api.example.com/join#0123456789ABCDEF", payload.encode("0123456789ABCDEF"))
        assertEquals("https://api.example.com/join#0123456789ABCDEF", InviteQrPayload("API.Example.COM").encode("0123456789ABCDEF"))
        assertEquals("0123456789ABCDEF", payload.decode(" https://api.example.com/join#0123456789ABCDEF\n"))
        assertEquals("0123456789ABCDEF", payload.decode("https://API.EXAMPLE.COM/join#0123456789ABCDEF"))
        assertThrows(IllegalArgumentException::class.java) { payload.encode("0123-4567") }
        assertThrows(IllegalArgumentException::class.java) { InviteQrPayload("api.example.com:3000") }
    }

    @Test
    fun codeFromAnInviteLinkIsPrefilledButNotClaimedUntilTapped() = runTest(dispatcher) {
        // The join route's "code" argument lands in the SavedStateHandle.
        val repository = FakeInviteRepository().apply { result = { ApiResult.Success(family) } }
        val vm = JoinFamilyViewModel(SavedStateHandle(mapOf("code" to "7K3M9QX2ABCDEFGH")), repository, payload)
        advanceUntilIdle()
        assertEquals("7K3M9QX2ABCDEFGH", vm.code.value)
        assertEquals(emptyList<String>(), repository.claimed)

        vm.join()
        advanceUntilIdle()
        assertEquals(listOf("7K3M9QX2ABCDEFGH"), repository.claimed)
    }
}
