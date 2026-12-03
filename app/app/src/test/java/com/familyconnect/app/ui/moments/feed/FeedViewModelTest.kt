package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.ReactionType
import app.cash.turbine.test
import com.familyconnect.app.repository.momentsrepository.FakeMomentsService
import com.familyconnect.app.repository.momentsrepository.ME
import com.familyconnect.app.repository.momentsrepository.momentDto
import com.familyconnect.app.repository.momentsrepository.momentsRepository
import com.familyconnect.app.ui.moments.MomentMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list() = result
        override suspend fun members(familyId: String): ApiResult<List<FamilyMember>> = error("unused")
    }

    private val service = FakeMomentsService(
        mapOf(
            null to MomentPageDto(listOf(momentDto("new", "2026-12-02T09:00:00Z"), momentDto("old", "2026-12-01T09:00:00Z")), "c1"),
            "c1" to MomentPageDto(listOf(momentDto("oldest", "2026-11-30T09:00:00Z"))),
        ),
    )
    private val families = FakeFamilies(ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER))))
    private val saved = SavedStateHandle()

    private fun viewModel() = FeedViewModel(saved, momentsRepository(service), families)

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }

    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun loadsFirstFamilyFeedNewestFirst() = runTest(dispatcher) {
        val vm = viewModel()
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.loading)
        assertEquals(listOf("new", "old"), state.moments.map { it.id })
        assertTrue(state.canLoadMore)
        assertEquals(listOf("family-1" to null), service.calls)
    }

    @Test
    fun loadMoreAppendsOlderPage() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()

        assertEquals(listOf("new", "old", "oldest"), vm.state.value.moments.map { it.id })
        assertFalse(vm.state.value.canLoadMore)
    }

    @Test
    fun noFamilyShowsNoticeWithoutCallingMoments() = runTest(dispatcher) {
        families.result = ApiResult.Success(emptyList())
        val vm = viewModel()
        advanceUntilIdle()

        assertTrue(vm.state.value.noFamily)
        assertTrue(service.calls.isEmpty())
    }

    @Test
    fun networkErrorThenRetrySucceeds() = runTest(dispatcher) {
        families.result = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        families.result = ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.MEMBER)))
        vm.refresh()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertEquals(2, vm.state.value.moments.size)
    }

    @Test
    fun postedMomentRequestTriggersReload() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        saved[FeedViewModel.REFRESH_ARG] = true
        advanceUntilIdle()

        assertEquals(2, service.calls.size)
        assertEquals(false, saved.get<Boolean>(FeedViewModel.REFRESH_ARG))
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun toggleLikeAddsThenRemovesCallerReaction() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        val target = vm.state.value.moments.first()
        val before = target.reactions.total

        vm.toggleLike(target.id)
        advanceUntilIdle()
        val liked = vm.state.value.moments.first { it.id == target.id }.reactions
        assertEquals(ReactionType.LIKE, liked.myReaction)
        assertEquals(before + 1, liked.total)

        vm.toggleLike(target.id)
        advanceUntilIdle()
        assertNull(vm.state.value.moments.first { it.id == target.id }.reactions.myReaction)
    }

    @Test
    fun exposesMyProfileIdForOwnerMenus() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(ME, vm.state.value.myProfileId)
        assertTrue(vm.state.value.moments.first().isOwnedBy(vm.state.value.myProfileId))
    }

    @Test
    fun deleteRemovesTheMomentAndConfirms() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.messages.test {
            vm.deleteMoment("new")
            vm.deleteMoment("old")
            advanceUntilIdle()

            assertEquals(MomentMessage("Moment deleted.", isError = false), awaitItem())
        }
        assertEquals(listOf("old"), vm.state.value.moments.map { it.id })
        assertNull(vm.state.value.deletingId)
        assertEquals(listOf("new"), service.deletedMoments)
    }

    @Test
    fun failedDeleteKeepsTheMomentAndExplains() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        service.deleteStatus = 403

        vm.messages.test {
            vm.deleteMoment("new")
            advanceUntilIdle()

            val message = awaitItem()
            assertTrue(message.isError)
            assertEquals("Only the author can change this.", message.text)
        }
        assertEquals(listOf("new", "old"), vm.state.value.moments.map { it.id })
    }
    @Test
    fun noMembershipsClearsThePreviouslyLoadedFeed() = runTest(dispatcher) {
        val repository = momentsRepository(service)
        repository.refresh("family-1")
        families.result = ApiResult.Success(emptyList())

        val vm = FeedViewModel(saved, repository, families)
        advanceUntilIdle()

        assertTrue(vm.state.value.noFamily)
        assertTrue(vm.state.value.moments.isEmpty())
        assertNull(vm.state.value.myProfileId)
        assertFalse(repository.hasMore)
    }

    @Test
    fun revokedFamilyIsClearedAndTheNextRefreshChecksMembershipsAgain() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        service.status = 404
        vm.refresh()
        advanceUntilIdle()

        assertTrue(vm.state.value.moments.isEmpty())
        assertFalse(vm.state.value.canLoadMore)

        families.result = ApiResult.Success(emptyList())
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.state.value.noFamily)
    }

}
