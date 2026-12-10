package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.FakeMomentsRepository
import com.familyconnect.app.repository.momentsrepository.FakeMomentsService
import com.familyconnect.app.repository.momentsrepository.ME
import com.familyconnect.app.repository.momentsrepository.momentDto
import com.familyconnect.app.repository.momentsrepository.momentsRepository
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import java.time.Instant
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
        override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
        override suspend fun list(networkOnly: Boolean) = result
        override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
    }

    private val families = FakeFamilies(ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER))))
    private val saved = SavedStateHandle()

    private fun testMoment(id: String, authorId: String = ME): Moment = Moment(
        id = id,
        familyId = "family-1",
        authorId = authorId,
        authorName = "Minh",
        caption = "Caption $id",
        place = MomentPlace("Da Lat", 11.9404, 108.4583),
        mediaIds = listOf("$id-media"),
        momentAt = Instant.parse("2026-12-02T09:00:00Z"),
        createdAt = Instant.parse("2026-12-02T09:00:00Z"),
        updatedAt = Instant.parse("2026-12-02T09:00:00Z"),
        reactions = ReactionSummary(),
        commentCount = 0,
    )

    private fun fakeRepo(
        pages: Map<String?, Pair<List<Moment>, String?>> = mapOf(
            null to (listOf(testMoment("new"), testMoment("old")) to "c1"),
            "c1" to (listOf(testMoment("oldest")) to null),
        ),
    ) = FakeMomentsRepository(initialPages = pages, profileId = ME)

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }

    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun initialLoadingTransitionsToContentWhenMomentsExist() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)

        vm.state.test {
            assertTrue(awaitItem() is FeedUiState.Loading)
            advanceUntilIdle()
            val content = awaitItem() as FeedUiState.Content
            assertEquals(listOf("new", "old"), content.moments.map { it.id })
            assertTrue(content.canLoadMore)
            assertEquals(listOf("family-1"), repo.refreshCalls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun initialLoadingTransitionsToEmptyWhenFamilyHasNoMoments() = runTest(dispatcher) {
        val repo = fakeRepo(pages = mapOf(null to (emptyList<Moment>() to null)))
        val vm = FeedViewModel(saved, repo, families)

        vm.state.test {
            assertTrue(awaitItem() is FeedUiState.Loading)
            advanceUntilIdle()
            val empty = awaitItem() as FeedUiState.Empty
            assertFalse(empty.noFamily)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun noFamilyShowsEmptyNoticeWithoutCallingMoments() = runTest(dispatcher) {
        families.result = ApiResult.Success(emptyList())
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        val empty = vm.state.value as FeedUiState.Empty
        assertTrue(empty.noFamily)
        assertTrue(repo.refreshCalls.isEmpty())
    }

    @Test
    fun loadMoreAppendsOlderPageAndStopsWhenNextCursorIsNull() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        vm.loadMore()
        advanceUntilIdle()

        val content = vm.state.value as FeedUiState.Content
        assertEquals(listOf("new", "old", "oldest"), content.moments.map { it.id })
        assertFalse(content.canLoadMore)
        assertEquals(listOf("c1"), repo.loadMoreCursors)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("c1"), repo.loadMoreCursors)
    }

    @Test
    fun networkErrorTransitionsToErrorAndRetryRecoversToContent() = runTest(dispatcher) {
        val repo = fakeRepo()
        repo.refreshError = ApiError.Network
        val vm = FeedViewModel(saved, repo, families)

        vm.state.test {
            assertTrue(awaitItem() is FeedUiState.Loading)
            advanceUntilIdle()
            val error = awaitItem() as FeedUiState.Error
            assertTrue(error.message.isNotBlank())

            repo.refreshError = null
            vm.retry()
            advanceUntilIdle()

            val recovered = awaitItem()
            val content = (if (recovered is FeedUiState.Loading) awaitItem() else recovered) as FeedUiState.Content
            assertEquals(2, content.moments.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun refreshRemovesMissingMomentAndExplainsWhenAllPostsWereFetched() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        vm.messages.test {
            repo.pages = mapOf(null to (listOf(testMoment("old")) to null))
            vm.refresh()
            advanceUntilIdle()

            assertEquals(listOf("old"), vm.state.value.moments.map { it.id })
            assertEquals(MOMENT_GONE_MESSAGE, awaitItem().text)
        }
    }

    @Test
    fun postedMomentRequestTriggersReload() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        saved[FeedViewModel.REFRESH_ARG] = true
        advanceUntilIdle()

        assertEquals(2, repo.refreshCalls.size)
        assertEquals(false, saved.get<Boolean>(FeedViewModel.REFRESH_ARG))
        assertTrue(vm.state.value is FeedUiState.Content)
    }

    @Test
    fun toggleLikeAddsThenRemovesCallerReaction() = runTest(dispatcher) {
        val vm = FeedViewModel(saved, fakeRepo(), families)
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
        val vm = FeedViewModel(saved, fakeRepo(), families)
        advanceUntilIdle()

        assertEquals(ME, vm.state.value.myProfileId)
        assertTrue(vm.state.value.moments.first().isOwnedBy(vm.state.value.myProfileId))
    }

    @Test
    fun deleteRemovesTheMomentAndConfirms() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        vm.messages.test {
            vm.deleteMoment("new")
            vm.deleteMoment("old")
            advanceUntilIdle()

            assertEquals(MomentMessage("Moment deleted.", isError = false), awaitItem())
        }
        assertEquals(listOf("old"), vm.state.value.moments.map { it.id })
        assertNull(vm.state.value.deletingId)
        assertEquals(listOf("new"), repo.deletedIds)
    }

    @Test
    fun deleteAlreadyGone404RemovesMomentAndNotifiesUser() = runTest(dispatcher) {
        val repo = fakeRepo()
        repo.deleteError = ApiError.Unexpected(404, null)
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        vm.messages.test {
            vm.deleteMoment("new")
            advanceUntilIdle()

            val message = awaitItem()
            assertTrue(message.isError)
            assertEquals(MOMENT_GONE_MESSAGE, message.text)
        }
        assertEquals(listOf("old"), vm.state.value.moments.map { it.id })
    }

    @Test
    fun failedDeleteKeepsTheMomentAndExplains() = runTest(dispatcher) {
        val service = FakeMomentsService(
            mapOf(null to MomentPageDto(listOf(momentDto("new"), momentDto("old")), nextCursor = null)),
        )
        service.deleteStatus = 403
        val vm = FeedViewModel(saved, momentsRepository(service), families)
        advanceUntilIdle()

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
        val repo = fakeRepo()
        repo.refresh("family-1")
        families.result = ApiResult.Success(emptyList())

        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()

        val empty = vm.state.value as FeedUiState.Empty
        assertTrue(empty.noFamily)
        assertTrue(vm.state.value.moments.isEmpty())
        assertNull(vm.state.value.myProfileId)
        assertFalse(repo.hasMore)
    }

    @Test
    fun revokedFamilyIsClearedAndTheNextRefreshChecksMembershipsAgain() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families)
        advanceUntilIdle()
        repo.refreshError = ApiError.Unexpected(404, null)
        vm.refresh()
        advanceUntilIdle()

        assertTrue(vm.state.value is FeedUiState.Error)
        assertTrue(vm.state.value.moments.isEmpty())

        families.result = ApiResult.Success(emptyList())
        vm.refresh()
        advanceUntilIdle()
        val empty = vm.state.value as FeedUiState.Empty
        assertTrue(empty.noFamily)
    }
}
