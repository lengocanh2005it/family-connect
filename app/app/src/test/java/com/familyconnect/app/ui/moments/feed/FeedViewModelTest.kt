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
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import com.familyconnect.app.core.realtime.HINT_DEBOUNCE_MS
import com.familyconnect.app.core.realtime.RealtimeEvent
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
import com.familyconnect.app.core.outbox.MomentOutbox
import com.familyconnect.app.core.outbox.OutboxMoment
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.QueuedMoment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
    private val outbox = FakeOutbox()
    private val hints = FakeRealtimeHints()

    private class FakeOutbox : MomentOutbox {
        val items = MutableStateFlow<List<OutboxMoment>>(emptyList())
        val retries = mutableListOf<Pair<String, String>>()
        val discarded = mutableListOf<Pair<String, String>>()
        var gate: CompletableDeferred<Unit>? = null
        var succeeds = true
        override fun moments(familyId: String) = items
        override suspend fun enqueue(familyId: String, moment: QueuedMoment): Boolean = error("unused")
        override suspend fun retry(familyId: String, requestId: String): Boolean {
            retries += familyId to requestId
            gate?.await()
            if (succeeds) items.value = items.value.map { if (it.requestId == requestId) it.copy(state = OutboxState.QUEUED, failureReason = null, canRetry = false) else it }
            return succeeds
        }
        override suspend fun discard(familyId: String, requestId: String): Boolean {
            discarded += familyId to requestId
            if (succeeds) items.value = items.value.filterNot { it.requestId == requestId }
            return succeeds
        }
    }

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
    fun aFailedPostIsVisibleAfterReopeningTheFeedAndCanBeRetriedOnce() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMoment("r-1", "Saved caption", OutboxState.FAILED, "Update the app", true))
        val vm = FeedViewModel(saved, fakeRepo(), families, outbox, hints)
        advanceUntilIdle()
        assertEquals("Update the app", vm.pendingPosts.value.single().failureReason)
        assertTrue(vm.pendingPosts.value.single().canRetry)
        val gate = CompletableDeferred<Unit>().also { outbox.gate = it }
        vm.retryPendingPost("r-1")
        vm.retryPendingPost("r-1")
        runCurrent()
        assertEquals("r-1", vm.pendingActionId.value)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("family-1" to "r-1"), outbox.retries)
        assertEquals(OutboxState.QUEUED, vm.pendingPosts.value.single().state)
        assertNull(vm.pendingActionId.value)
    }

    @Test
    fun removingAFailedPostUpdatesTheListWithoutDeletingARemoteMoment() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMoment("r-1", null, OutboxState.FAILED, "Photo missing", false))
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()
        vm.retryPendingPost("r-1")
        vm.discardPendingPost("r-1")
        advanceUntilIdle()
        assertTrue(outbox.retries.isEmpty())
        assertEquals(listOf("family-1" to "r-1"), outbox.discarded)
        assertTrue(vm.pendingPosts.value.isEmpty())
        assertTrue(repo.deletedIds.isEmpty())
    }

    @Test
    fun workerDeliveryRemovesThePendingCardAndRefreshesTheFeed() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMoment("r-1", "Caption", OutboxState.QUEUED, null, false))
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()
        outbox.items.value = listOf(OutboxMoment("r-1", "Caption", OutboxState.SENT, null, false))
        advanceUntilIdle()
        assertTrue(vm.pendingPosts.value.isEmpty())
        assertEquals(2, repo.refreshCalls.size)
    }

    @Test
    fun failedPostsRemainAvailableWhenTheRemoteFeedCannotLoad() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMoment("r-1", "Offline", OutboxState.FAILED, "Try later", true))
        val repo = fakeRepo()
        repo.refreshError = ApiError.Network
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()
        assertTrue(vm.state.value is FeedUiState.Error)
        assertEquals("r-1", vm.pendingPosts.value.single().requestId)
        assertTrue(vm.pendingPosts.value.single().canRetry)
    }

    @Test
    fun aFailedRecoveryActionKeepsTheSavedPostAndExplainsTheFailure() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMoment("r-1", null, OutboxState.FAILED, "Try later", true))
        outbox.succeeds = false
        val vm = FeedViewModel(saved, fakeRepo(), families, outbox, hints)
        advanceUntilIdle()
        vm.messages.test {
            vm.retryPendingPost("r-1")
            advanceUntilIdle()
            assertTrue(awaitItem().isError)
        }
        assertEquals(OutboxState.FAILED, vm.pendingPosts.value.single().state)
        assertNull(vm.pendingActionId.value)
    }

    @Test
    fun initialLoadingTransitionsToContentWhenMomentsExist() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)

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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)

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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()

        val empty = vm.state.value as FeedUiState.Empty
        assertTrue(empty.noFamily)
        assertTrue(repo.refreshCalls.isEmpty())
    }

    @Test
    fun loadMoreAppendsOlderPageAndStopsWhenNextCursorIsNull() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)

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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()

        saved[FeedViewModel.REFRESH_ARG] = true
        advanceUntilIdle()

        assertEquals(2, repo.refreshCalls.size)
        assertEquals(false, saved.get<Boolean>(FeedViewModel.REFRESH_ARG))
        assertTrue(vm.state.value is FeedUiState.Content)
    }

    @Test
    fun toggleLikeAddsThenRemovesCallerReaction() = runTest(dispatcher) {
        val vm = FeedViewModel(saved, fakeRepo(), families, outbox, hints)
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
        val vm = FeedViewModel(saved, fakeRepo(), families, outbox, hints)
        advanceUntilIdle()

        assertEquals(ME, vm.state.value.myProfileId)
        assertTrue(vm.state.value.moments.first().isOwnedBy(vm.state.value.myProfileId))
    }

    @Test
    fun deleteRemovesTheMomentAndConfirms() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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
        val vm = FeedViewModel(saved, momentsRepository(service), families, outbox, hints)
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

        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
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

    @Test
    fun aMomentHintRefetchesTheFeedOncePerBurstAndShowsWhatTheServerLists() = runTest(dispatcher) {
        val repo = fakeRepo()
        val vm = FeedViewModel(saved, repo, families, outbox, hints)
        advanceUntilIdle()
        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS * 3)
        assertEquals(1, repo.refreshCalls.size)

        repo.pages = mapOf(null to (listOf(testMoment("newest"), testMoment("new"), testMoment("old")) to null))
        repeat(3) { hints.events.emit(RealtimeEvent.MomentCreated("family-1", "a-hint-id-that-is-not-in-the-feed")) }
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        advanceUntilIdle()

        assertEquals(2, repo.refreshCalls.size)
        assertEquals(listOf("newest", "new", "old"), (vm.state.value as FeedUiState.Content).moments.map { it.id })
    }
}
