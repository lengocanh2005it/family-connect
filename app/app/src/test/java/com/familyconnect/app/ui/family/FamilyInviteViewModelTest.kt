package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.family.FamilyInvite
import com.familyconnect.app.api.family.FamilyInviteRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.family.RetrofitFamilyInviteRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.family.invite.InviteState
import com.familyconnect.app.ui.family.invite.InviteViewModel
import com.familyconnect.app.ui.family.invite.JoinFamilyState
import com.familyconnect.app.ui.family.invite.JoinFamilyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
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
            assertEquals(ready, (awaitItem() as InviteState.Error).previous)
        }
    }

    @Test fun scanningOnlyFillsTheFormAndTimeoutRetriesTheSameToken() = runTest {
        val repository = FakeInvites()
        val vm = JoinFamilyViewModel(repository)
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.scanned(TOKEN)
            assertEquals(TOKEN, vm.token.value)
            assertTrue(repository.claimed.isEmpty())
            vm.join()
            vm.join()
            assertEquals(JoinFamilyState.Joining, awaitItem())
            assertTrue(awaitItem() is JoinFamilyState.Error)
            repository.claimResult = ApiResult.Success(MyFamily("family-b", "Family B", FamilyRole.MEMBER))
            vm.join()
            assertEquals(JoinFamilyState.Joining, awaitItem())
            assertEquals(JoinFamilyState.Joined("family-b"), awaitItem())
        }
        assertEquals(listOf(TOKEN, TOKEN), repository.claimed)
        assertEquals("", vm.token.value)
    }

    @Test fun typedCodeUsesTheSameExplicitClaimAndRejectsForeignQr() = runTest {
        val repository = FakeInvites()
        repository.claimResult = ApiResult.Success(MyFamily("family-c", "Family C", FamilyRole.MEMBER))
        val vm = JoinFamilyViewModel(repository)
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.updateToken(TOKEN)
            vm.scanned("https://example.test")
            assertTrue(awaitItem() is JoinFamilyState.Error)
            assertEquals("", vm.token.value)
            assertTrue(repository.claimed.isEmpty())
            vm.updateToken(" o123-4567-89ab-cdef ")
            assertEquals(JoinFamilyState.Editing, awaitItem())
            assertTrue(repository.claimed.isEmpty())
            vm.join()
            assertEquals(JoinFamilyState.Joining, awaitItem())
            assertEquals(JoinFamilyState.Joined("family-c"), awaitItem())
        }
        assertEquals(listOf(TOKEN), repository.claimed)
    }

    @Test fun alreadyInFamilyExplainsThatTheExistingFamilyMustBeOpened() = runTest {
        val repository = FakeInvites().apply {
            claimResult = ApiResult.Failure(ApiError.Unexpected(409, "ALREADY_IN_FAMILY"))
        }
        val vm = JoinFamilyViewModel(repository)
        vm.updateToken(TOKEN)
        vm.state.test {
            assertEquals(JoinFamilyState.Editing, awaitItem())
            vm.join()
            assertEquals(JoinFamilyState.Joining, awaitItem())
            assertEquals(
                JoinFamilyState.Error(
                    "You already belong to a Family. Open it from your Family list.",
                    returnToFamily = true,
                ),
                awaitItem(),
            )
        }
    }

    @Test fun firstClaimAndHttpRetryBothOpenTheReturnedFamily() = runTest {
        MockWebServer().use { server ->
            val retrofit = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                .build()
            val repository = com.familyconnect.app.core.cache.FakeCacheDao().let { dao ->
                val policy = com.familyconnect.app.core.cache.CachePolicy(com.familyconnect.app.core.cache.MutableClock())
                RetrofitFamilyInviteRepository(retrofit, Json, dao, com.familyconnect.app.core.cache.FakeCachePurger(dao, policy))
            }

            for (status in listOf(201, 200)) {
                server.enqueue(
                    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
                        .setBody("""{"id":"family-b","name":"Family B","role":"MEMBER"}"""),
                )
                val vm = JoinFamilyViewModel(repository)
                vm.state.test {
                    assertEquals(JoinFamilyState.Editing, awaitItem())
                    vm.scanned(TOKEN)
                    vm.join()
                    assertEquals(JoinFamilyState.Joining, awaitItem())
                    assertEquals(JoinFamilyState.Joined("family-b"), awaitItem())
                }
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/v1/invites/claim", request.path)
                assertEquals("""{"token":"$TOKEN"}""", request.body.readUtf8())
            }
        }
    }

    private class FakeInvites : FamilyInviteRepository {
        val invited = mutableListOf<String>()
        val claimed = mutableListOf<String>()
        var claimResult: ApiResult<MyFamily> = ApiResult.Failure(ApiError.Network)
        var createResult: ApiResult<FamilyInvite> =
            ApiResult.Success(FamilyInvite(TOKEN, "2099-01-01T00:00:00.000Z"))

        override suspend fun createInvite(familyId: String): ApiResult<FamilyInvite> {
            invited += familyId
            return createResult
        }

        override suspend fun claim(token: String): ApiResult<MyFamily> {
            claimed += token
            return claimResult
        }
    }

    private companion object { const val TOKEN = "0123456789ABCDEF" }
}
