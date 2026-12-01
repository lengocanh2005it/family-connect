package com.familyconnect.app.ui.moments.detail

import app.cash.turbine.test
import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CommentPage
import com.familyconnect.app.dto.ReactionCounts
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import kotlinx.coroutines.CompletableDeferred
import com.familyconnect.app.testing.FakeMomentsRepository
import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.NOT_FOUND
import com.familyconnect.app.testing.OFFLINE
import com.familyconnect.app.testing.comment
import com.familyconnect.app.testing.moment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MomentDetailViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakeMomentsRepository()
    private fun vm() = MomentDetailViewModel(SavedStateHandle(mapOf(MomentDetailViewModel.MOMENT_ID to "m1")), repository)
    private fun ready(vm: MomentDetailViewModel) = vm.state.value as MomentDetailUiState.Ready
    private fun bodies(vm: MomentDetailViewModel) = ready(vm).comments.map { it.comment.body }

    @Test fun loadsMomentAndFirstCommentPage() = runTest(dispatcher) {
        repository.commentPages[null] = ApiResult.Success(CommentPage(listOf(comment("c1")), "k1"))
        val vm = vm()
        vm.state.test {
            assertEquals(MomentDetailUiState.Loading, awaitItem())
            val ready = awaitItem() as MomentDetailUiState.Ready
            assertEquals("m1", ready.moment.id)
            assertEquals(listOf("comment c1"), ready.comments.map { it.comment.body })
            assertEquals("k1", ready.nextCursor)
            assertFalse(ready.isMine)
        }
    }

    @Test fun aDeletedOrForeignMomentIsGone() = runTest(dispatcher) {
        repository.momentResult = NOT_FOUND
        val vm = vm()
        advanceUntilIdle()
        assertEquals(MomentDetailUiState.Gone, vm.state.value)
    }

    @Test fun loadMoreAppendsNewerComments() = runTest(dispatcher) {
        repository.commentPages[null] = ApiResult.Success(CommentPage(listOf(comment("c1")), "k1"))
        repository.commentPages["k1"] = ApiResult.Success(CommentPage(listOf(comment("c1"), comment("c2")), null))
        val vm = vm()
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("comment c1", "comment c2"), bodies(vm))
        assertEquals(null, ready(vm).nextCursor)
    }

    @Test fun addShowsPendingCommentThenTheServerOne() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.updateDraft("  Lovely!  ")
        vm.send()
        assertEquals(CommentStatus.Pending, ready(vm).comments.single().status)
        assertEquals("", vm.draft.value)
        advanceUntilIdle()
        val row = ready(vm).comments.single()
        assertEquals(CommentStatus.Sent, row.status)
        assertEquals("Lovely!", row.comment.body)
        assertEquals(ME, row.comment.authorId)
    }

    @Test fun aFailedCommentRetriesWithTheSameRequestId() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        repository.addCommentResult = { _, _ -> OFFLINE }
        vm.updateDraft("Hi")
        vm.send()
        advanceUntilIdle()
        val failed = ready(vm).comments.single()
        assertEquals(CommentStatus.Failed, failed.status)
        repository.addCommentResult = { requestId, body -> ApiResult.Success(comment("c-$requestId", body = body)) }
        vm.retry(failed.requestId!!)
        advanceUntilIdle()
        assertEquals(CommentStatus.Sent, ready(vm).comments.single().status)
        assertEquals(1, repository.addedRequestIds.distinct().size)
        assertEquals(2, repository.addedRequestIds.size)
    }

    @Test fun editIsOptimisticAndRolledBackOnFailure() = runTest(dispatcher) {
        repository.commentPages[null] = ApiResult.Success(CommentPage(listOf(comment("c1", body = "old")), null))
        val vm = vm()
        advanceUntilIdle()
        vm.startEdit("c1")
        assertEquals("old", vm.draft.value)
        vm.updateDraft("new")
        repository.editCommentResult = { _, _ -> OFFLINE }
        vm.notices.test {
            vm.send()
            assertEquals(listOf("new"), bodies(vm))
            assertEquals("Could not edit the comment.", awaitItem())
        }
        assertEquals(listOf("old"), bodies(vm))
        assertEquals(null, ready(vm).editingId)
    }

    @Test fun deleteRemovesAtOnceAndPutsBackOnFailure() = runTest(dispatcher) {
        repository.commentPages[null] = ApiResult.Success(CommentPage(listOf(comment("c1"), comment("c2")), null))
        val vm = vm()
        advanceUntilIdle()
        repository.deleteCommentResult = OFFLINE
        vm.deleteComment("c1")
        assertEquals(listOf("comment c2"), bodies(vm))
        advanceUntilIdle()
        assertEquals(listOf("comment c1", "comment c2"), bodies(vm))

        repository.deleteCommentResult = NOT_FOUND
        vm.deleteComment("c1")
        advanceUntilIdle()
        assertEquals("404: already gone, stays removed", listOf("comment c2"), bodies(vm))
    }

    @Test fun deletingMyMomentEndsGoneAndAFailureKeepsIt() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1", authorId = ME))
        val vm = vm()
        advanceUntilIdle()
        assertTrue(ready(vm).isMine)
        repository.deleteMomentResult = OFFLINE
        vm.deleteMoment()
        advanceUntilIdle()
        assertTrue(vm.state.value is MomentDetailUiState.Ready)
        repository.deleteMomentResult = ApiResult.Success(Unit)
        vm.deleteMoment()
        advanceUntilIdle()
        assertEquals(MomentDetailUiState.Gone, vm.state.value)
    }

    private fun reactions(vm: MomentDetailViewModel) = ready(vm).moment.reactions

    @Test fun reactingShowsMyReactionAtOnceThenTheServerCounts() = runTest(dispatcher) {
        val server = ReactionSummary(ReactionCounts(0, 3, 0, 0, 0), ReactionType.LOVE)
        repository.reactionResult = { _, _ -> ApiResult.Success(server) }
        val vm = vm()
        advanceUntilIdle()
        vm.state.test {
            awaitItem()
            vm.react(ReactionType.LOVE)
            assertEquals("optimistic", ReactionSummary(ReactionCounts(0, 1, 0, 0, 0), ReactionType.LOVE), (awaitItem() as MomentDetailUiState.Ready).moment.reactions)
            assertEquals(server, (awaitItem() as MomentDetailUiState.Ready).moment.reactions)
        }
        assertEquals(listOf("m1" to ReactionType.LOVE), repository.reactionCalls)
    }

    @Test fun tappingMyReactionAgainRemovesIt() = runTest(dispatcher) {
        repository.momentResult = ApiResult.Success(moment("m1").copy(reactions = ReactionSummary(ReactionCounts(1, 0, 0, 0, 0), ReactionType.LIKE)))
        val vm = vm()
        advanceUntilIdle()
        vm.react(ReactionType.LIKE)
        assertEquals(ReactionSummary.NONE, reactions(vm))
        advanceUntilIdle()
        assertEquals(listOf("m1" to null), repository.reactionCalls)
    }

    @Test fun aFailedReactionRollsBackAndTellsTheUser() = runTest(dispatcher) {
        repository.reactionResult = { _, _ -> OFFLINE }
        val vm = vm()
        advanceUntilIdle()
        vm.notices.test {
            vm.react(ReactionType.WOW)
            assertEquals(ReactionType.WOW, reactions(vm).myReaction)
            assertEquals("Could not save your reaction.", awaitItem())
            assertEquals(ReactionSummary.NONE, reactions(vm))
        }
    }

    @Test fun rapidTapsSendInOrderAndOnlyTheLastReplyIsShown() = runTest(dispatcher) {
        val first = CompletableDeferred<ApiResult<ReactionSummary>>()
        repository.reactionResult = { _, type ->
            if (type == ReactionType.LOVE) first.await()
            else ApiResult.Success(ReactionSummary(ReactionCounts(0, 0, 1, 0, 0), ReactionType.HAHA))
        }
        val vm = vm()
        advanceUntilIdle()
        vm.react(ReactionType.LOVE)
        vm.react(ReactionType.HAHA)
        assertEquals(ReactionType.HAHA, reactions(vm).myReaction)
        // The first call fails late, after the second tap: the second tap still wins.
        first.complete(OFFLINE)
        advanceUntilIdle()
        assertEquals(listOf("m1" to ReactionType.LOVE, "m1" to ReactionType.HAHA), repository.reactionCalls)
        assertEquals(ReactionSummary(ReactionCounts(0, 0, 1, 0, 0), ReactionType.HAHA), reactions(vm))
    }

    @Test fun reactingOnAMomentThatIsGoneClosesIt() = runTest(dispatcher) {
        repository.reactionResult = { _, _ -> NOT_FOUND }
        val vm = vm()
        advanceUntilIdle()
        vm.react(ReactionType.SAD)
        advanceUntilIdle()
        assertEquals(MomentDetailUiState.Gone, vm.state.value)
    }
}
