package com.familyconnect.app.ui.moments.detail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.moments.CommentPageDto
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.FakeMomentsService
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import com.familyconnect.app.repository.momentsrepository.OTHER
import com.familyconnect.app.repository.momentsrepository.commentDto
import com.familyconnect.app.repository.momentsrepository.momentDto
import com.familyconnect.app.repository.momentsrepository.momentsRepository
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MomentDetailViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val service = FakeMomentsService(
        pages = mapOf(null to MomentPageDto(listOf(momentDto("m1", commentCount = 2), momentDto("m2", authorId = OTHER)), nextCursor = null)),
        commentPages = mapOf(
            null to CommentPageDto(listOf(commentDto("c1", momentId = "m1"), commentDto("c2", momentId = "m1", authorId = OTHER)), nextCursor = "k1"),
            "k1" to CommentPageDto(listOf(commentDto("c3", momentId = "m1"))),
        ),
    )

    private suspend fun loadedRepository(): MomentsRepositoryImpl = momentsRepository(service).also { it.refresh("family-1") }

    private fun vm(repository: MomentsRepositoryImpl, id: String = "m1", saved: Map<String, Any?> = emptyMap()) =
        MomentDetailViewModel(SavedStateHandle(saved + (MomentDetailViewModel.MOMENT_ID_ARG to id)), repository)

    @Test
    fun showsTheRequestedMomentAndLoadsItsComments() = runTest {
        val vm = vm(loadedRepository())

        assertEquals("m1", vm.moment.value?.id)
        assertEquals(CommentsLoad.Loaded, vm.state.value.load)
        assertEquals(listOf("c1", "c2"), vm.state.value.comments.map { it.id })
        assertTrue(vm.state.value.canLoadMore)
        assertEquals(listOf("m1" to null), service.commentCalls)
    }

    @Test
    fun unknownMomentClosesTheScreen() = runTest {
        val vm = vm(loadedRepository(), id = "missing")

        assertNull(vm.moment.value)
        vm.eventFlow.test { assertEquals(MomentDetailEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)), awaitItem()) }
    }

    @Test
    fun openingDeletedPostClosesDetailAndRemovesItFromTheFeed() = runTest {
        val repository = loadedRepository()
        service.commentsStatus = 404
        val vm = vm(repository)

        vm.eventFlow.test {
            assertEquals(MomentDetailEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)), awaitItem())
            expectNoEvents()
        }
        assertEquals(listOf("m2"), repository.moments.value.map { it.id })
    }

    @Test
    fun loadMoreAppendsTheNextPage() = runTest {
        val vm = vm(loadedRepository())

        vm.loadMoreComments()

        assertEquals(listOf("c1", "c2", "c3"), vm.state.value.comments.map { it.id })
        assertFalse(vm.state.value.canLoadMore)
    }

    @Test
    fun failedLoadCanBeRetried() = runTest {
        val repository = loadedRepository()
        service.commentsStatus = 500
        val vm = vm(repository)
        assertTrue(vm.state.value.load is CommentsLoad.Failed)

        service.commentsStatus = 200
        vm.retryComments()

        assertEquals(CommentsLoad.Loaded, vm.state.value.load)
    }

    @Test
    fun sentCommentShowsAtOnceThenBecomesTheServerOne() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)
        val gate = CompletableDeferred<Unit>().also { service.addGate = it }

        vm.updateDraft("  hello  ")
        vm.submit()
        vm.submit()

        val pending = vm.state.value.comments.last()
        assertTrue(pending.pending)
        assertEquals("hello", pending.text)
        assertEquals("", vm.draft.value)
        assertTrue(vm.state.value.sending)

        gate.complete(Unit)

        val sent = vm.state.value.comments.last()
        assertFalse(sent.pending)
        assertEquals("server-1", sent.id)
        assertEquals(3, vm.state.value.comments.size)
        assertEquals(1, service.addedComments.size)
        assertEquals(3, repository.moments.value.first { it.id == "m1" }.commentCount)
    }

    @Test
    fun anOlderLoadKeepsACommentWhosePostHasAlreadySucceeded() = runTest {
        val repository = loadedRepository()
        val gate = CompletableDeferred<Unit>().also { service.commentsGate = it }
        val vm = vm(repository)

        vm.state.test {
            assertEquals(CommentsLoad.Loading, awaitItem().load)
            vm.updateDraft("hello")
            vm.submit()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("server-1", vm.state.value.comments.single().id)
        assertFalse(vm.state.value.comments.single().pending)

        gate.complete(Unit)

        assertEquals(CommentsLoad.Loaded, vm.state.value.load)
        assertEquals(listOf("c1", "c2", "server-1"), vm.state.value.comments.map { it.id })
        assertEquals("hello", vm.state.value.comments.last().text)
        assertEquals(3, repository.moments.value.first { it.id == "m1" }.commentCount)
    }

    @Test
    fun blankCommentIsNotSent() = runTest {
        val vm = vm(loadedRepository())

        vm.updateDraft("   ")
        vm.submit()

        assertTrue(service.addedComments.isEmpty())
    }

    @Test
    fun failedSendRollsBackAndGivesTheTextBack() = runTest {
        val vm = vm(loadedRepository())
        service.addStatus = 500

        vm.eventFlow.test {
            vm.updateDraft("hello")
            vm.submit()

            assertEquals(listOf("c1", "c2"), vm.state.value.comments.map { it.id })
            assertEquals("hello", vm.draft.value)
            assertFalse(vm.state.value.sending)
            assertTrue((awaitItem() as MomentDetailEvent.Show).message.isError)
        }
    }

    @Test
    fun aResendOfTheSameTextReusesTheCommentIdButNewTextGetsAnother() = runTest {
        val vm = vm(loadedRepository())
        service.addStatus = 500
        vm.updateDraft("hello")
        vm.submit()
        advanceUntilIdle()
        vm.submit()
        advanceUntilIdle()
        vm.updateDraft("changed")
        vm.submit()
        advanceUntilIdle()

        val ids = service.addedCommentIds
        assertEquals(3, ids.size)
        assertEquals(ids[0], ids[1])
        assertNotEquals(ids[1], ids[2])
        assertTrue(ids.all { it != null })
    }

    @Test
    fun onlyOwnCommentsCanBeChanged() = runTest {
        val vm = vm(loadedRepository())
        val (mine, theirs) = vm.state.value.comments

        assertTrue(vm.isMine(mine))
        assertFalse(vm.isMine(theirs))
        vm.startEditing(theirs)
        vm.deleteComment(theirs)

        assertNull(vm.state.value.editing)
        assertTrue(service.deletedComments.isEmpty())
    }

    @Test
    fun editSavesOptimisticallyAndKeepsTheServerVersion() = runTest {
        val vm = vm(loadedRepository())
        val mine = vm.state.value.comments.first()
        val gate = CompletableDeferred<Unit>().also { service.editGate = it }

        vm.startEditing(mine)
        assertEquals(mine.text, vm.draft.value)
        vm.updateDraft("Changed")
        vm.submit()

        val pending = vm.state.value.comments.first()
        assertEquals("Changed", pending.text)
        assertTrue(pending.pending)
        assertNull(vm.state.value.editing)
        gate.complete(Unit)

        val saved = vm.state.value.comments.first()
        assertFalse(saved.pending)
        assertTrue(saved.isEdited)
        assertEquals(listOf("c1" to "Changed"), service.editedComments)
    }

    @Test
    fun failedEditRestoresTheOldText() = runTest {
        val vm = vm(loadedRepository())
        val mine = vm.state.value.comments.first()
        service.editStatus = 500

        vm.startEditing(mine)
        vm.updateDraft("Changed")
        vm.submit()

        assertEquals(mine, vm.state.value.comments.first())
    }

    @Test
    fun unchangedEditSendsNothing() = runTest {
        val vm = vm(loadedRepository())

        vm.startEditing(vm.state.value.comments.first())
        vm.submit()

        assertTrue(service.editedComments.isEmpty())
        assertNull(vm.state.value.editing)
    }

    @Test
    fun cancelEditingClearsTheInput() = runTest {
        val vm = vm(loadedRepository())

        vm.startEditing(vm.state.value.comments.first())
        vm.cancelEditing()

        assertNull(vm.state.value.editing)
        assertEquals("", vm.draft.value)
    }

    @Test
    fun editInProgressSurvivesProcessDeath() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository, saved = mapOf("commentDraft" to "half done", "editingCommentId" to "c1"))

        assertEquals("c1", vm.state.value.editing?.id)
        assertEquals("half done", vm.draft.value)
    }

    @Test
    fun lostEditIsDroppedInsteadOfPostedAsNew() = runTest {
        val vm = vm(loadedRepository(), saved = mapOf("commentDraft" to "half done", "editingCommentId" to "gone"))

        assertNull(vm.state.value.editing)
        assertEquals("", vm.draft.value)
    }

    @Test
    fun deleteRemovesAtOnceAndRestoresInPlaceOnFailure() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)
        val mine = vm.state.value.comments.first()
        val gate = CompletableDeferred<Unit>().also { service.deleteCommentGate = it }
        service.deleteCommentStatus = 500

        vm.deleteComment(mine)
        assertEquals(listOf("c2"), vm.state.value.comments.map { it.id })
        gate.complete(Unit)

        assertEquals(listOf("c1", "c2"), vm.state.value.comments.map { it.id })
        assertEquals(2, repository.moments.value.first { it.id == "m1" }.commentCount)
    }

    @Test
    fun deletedCommentLowersTheCount() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)

        vm.deleteComment(vm.state.value.comments.first())

        assertEquals(listOf("c2"), vm.state.value.comments.map { it.id })
        assertEquals(1, repository.moments.value.first { it.id == "m1" }.commentCount)
    }

    @Test
    fun deletingTheMomentClosesWithOneMessage() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)

        vm.eventFlow.test {
            vm.deleteMoment()
            assertEquals(MomentDetailEvent.Close(MomentMessage(com.familyconnect.app.ui.common.model.UiText(com.familyconnect.app.R.string.moments_deleted), isError = false)), awaitItem())
            expectNoEvents()
        }
        assertTrue(repository.moments.value.none { it.id == "m1" })
    }

    @Test
    fun failedMomentDeleteStaysOnScreen() = runTest {
        val vm = vm(loadedRepository())
        service.deleteStatus = 500

        vm.eventFlow.test {
            vm.deleteMoment()
            assertTrue(awaitItem() is MomentDetailEvent.Show)
        }
        assertFalse(vm.state.value.deletingMoment)
        assertNotNull(vm.moment.value)
    }

    @Test
    fun momentGoneWhileCommentingClosesTheScreen() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)
        service.addStatus = 404

        vm.eventFlow.test {
            vm.updateDraft("hi")
            vm.submit()
            assertEquals(MomentDetailEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun aDeletedCommentReplayReportsTheErrorWithoutClosingTheMoment() = runTest {
        val repository = loadedRepository()
        val vm = vm(repository)
        service.addStatus = 410 // the comment was deleted; the Moment is still there

        vm.eventFlow.test {
            vm.updateDraft("hi")
            vm.submit()

            val shown = awaitItem() as MomentDetailEvent.Show
            assertTrue(shown.message.isError)
            expectNoEvents()
        }
        assertNotNull(vm.moment.value)
    }

    @Test
    fun likeIsSharedWithTheFeed() = runTest {
        val repository = loadedRepository()
        vm(repository).toggleReaction(ReactionType.LIKE)
        advanceUntilIdle()
        assertNotNull(repository.moments.value.first { it.id == "m1" }.reactions.myReaction)
    }
    @Test
    fun restoresFromAnEmptyRepositoryAfterProcessDeath() = runTest {
        val repository = momentsRepository(service)
        val vm = vm(repository, saved = mapOf("familyId" to "family-1", "caption" to "Half typed"))
        assertEquals("m1", vm.moment.value?.id)
        vm.eventFlow.test { expectNoEvents() }
        assertEquals(listOf("family-1" to null), service.calls)
    }

    @Test
    fun restorationFailureCanBeRetriedWithoutClaimingDeletion() = runTest {
        service.status = 503
        val vm = vm(momentsRepository(service), saved = mapOf("familyId" to "family-1"))
        vm.eventFlow.test { expectNoEvents() }
        service.status = 200
        vm.retryComments()
        assertEquals("m1", vm.moment.value?.id)
    }

}
