package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.drafts.FakeDraftStore
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.OutboxMessage
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.core.outbox.isRetryable
import com.familyconnect.app.model.MessageStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ME = "user-me"
private const val OTHER = "user-other"

private fun message(id: String, sender: String, at: String, clientId: String = "c-$id", body: String = "text $id") =
    MessageDto(id, "conv-1", sender, clientId, "TEXT", body, at)

private class FakeChatRepository : ChatRepository {
    var conversation: ApiResult<ConversationDto> =
        ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-01T00:00:00Z"))
    val pages = mutableMapOf<String?, ApiResult<MessagePageDto>>(null to ApiResult.Success(MessagePageDto(emptyList(), null)))
    val sends = mutableListOf<Pair<String, String>>()
    var sendResult: () -> CompletableDeferred<ApiResult<MessageDto>> = { CompletableDeferred() }
    val pendingSends = mutableListOf<CompletableDeferred<ApiResult<MessageDto>>>()
    val requestedFamilies = mutableListOf<String>()
    var refreshResult: (suspend () -> ApiResult<MessagePageDto>)? = null

    override suspend fun myUserId(): ApiResult<String> = ApiResult.Success(ME)

    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> {
        requestedFamilies += familyId
        return conversation
    }

    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean) =
        if (refresh && refreshResult != null) refreshResult!!.invoke() else pages.getValue(cursor)

    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> {
        sends += clientMessageId to body
        val result = sendResult()
        pendingSends += result
        return result.await()
    }
}

private class FakeOutbox(private val repo: FakeChatRepository) : MessageOutbox {
    val items = MutableStateFlow<List<OutboxMessage>>(emptyList())
    var whenRetryable: SendOutcome = SendOutcome.Queued
    var failureReason: String? = null

    override suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String): SendOutcome =
        when (val result = repo.send(conversationId, clientMessageId, body)) {
            is ApiResult.Success -> SendOutcome.Sent(result.value)
            is ApiResult.Failure -> if (result.error.isRetryable) whenRetryable else SendOutcome.Rejected(result.error)
        }.also { outcome ->
            val state = when (outcome) {
                SendOutcome.Queued -> OutboxState.QUEUED
                SendOutcome.Failed -> OutboxState.FAILED
                else -> null
            }
            if (state != null) items.value = items.value.filterNot { it.clientMessageId == clientMessageId } +
                OutboxMessage(clientMessageId, body, state, failureReason = failureReason)
            yield()
        }

    override fun messages(conversationId: String) = items
}

private class FakeMembers : FamilyRepository {
    var members: ApiResult<List<FamilyMember>> = ApiResult.Success(
        listOf(FamilyMember(ME, "Văn Bảo", FamilyRole.OWNER), FamilyMember(OTHER, "Ngọc Anh", FamilyRole.MEMBER)),
    )
    val requested = mutableListOf<String>()

    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> = error("unused")
    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
        requested += familyId
        return members
    }
    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = FakeChatRepository()
    private val family = FakeMembers()
    private val outbox = FakeOutbox(repo)
    private val drafts = FakeDraftStore()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = ChatViewModel(SavedStateHandle(mapOf("familyId" to "family-1", "name" to "Home")), repo, family, outbox, drafts)

    private fun ChatViewModel.content() = state.value as ChatUiState.Content

    @Test
    fun opensTheFamilyGroupAndShowsTheNewestPageOldestFirst() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(
                listOf(message("2", ME, "2026-12-01T10:01:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z")),
                nextCursor = "older",
            ),
        )
        val vm = viewModel()

        vm.state.test {
            assertEquals(ChatUiState.Loading, awaitItem())
            val content = awaitItem() as ChatUiState.Content
            assertEquals(listOf("1", "2"), content.messages.map { it.id })
            assertEquals(listOf(false, true), content.messages.map { it.isMine })
            assertTrue(content.canLoadMore)
            cancelAndIgnoreRemainingEvents() // the member names follow; other tests cover them
        }
        assertEquals(listOf("family-1"), repo.requestedFamilies)
        assertEquals("Home", vm.title)
    }

    @Test
    fun aFailedOpenShowsAnErrorAndRetryRecovers() = runTest(dispatcher) {
        repo.conversation = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value is ChatUiState.Error)

        repo.conversation = ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-01T00:00:00Z"))
        vm.retry()
        advanceUntilIdle()

        assertTrue(vm.state.value is ChatUiState.Content)
    }

    @Test
    fun theMessageDraftSurvivesAKilledApp() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.updateDraft("Half a thought")
        assertEquals("Half a thought", drafts.messages["conv-1"])

        val restored = viewModel()
        advanceUntilIdle()
        assertEquals("Half a thought", restored.draft.value)

        restored.send()
        advanceUntilIdle()
        assertEquals(null, drafts.messages["conv-1"])
    }

    @Test
    fun textTypedBeforeTheChatOpensIsSavedAsTheDraft() = runTest(dispatcher) {
        drafts.messages["conv-1"] = "Old"
        val vm = viewModel()
        vm.updateDraft("New")
        advanceUntilIdle()
        assertEquals("New", vm.draft.value)
        assertEquals("New", drafts.messages["conv-1"])
    }

    @Test
    fun sendShowsAPendingMessageUntilTheServerStoresIt() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.updateDraft("  Dinner at 7?  ")
        vm.send()
        advanceUntilIdle()

        val pending = vm.content().messages.single()
        assertEquals(MessageStatus.PENDING, pending.status)
        assertEquals("Dinner at 7?", pending.text)
        assertEquals("", vm.draft.value)
        val (clientId, body) = repo.sends.single()
        assertEquals(pending.clientMessageId, clientId)
        assertEquals("Dinner at 7?", body)

        repo.pendingSends.single().complete(ApiResult.Success(message("s1", ME, "2026-12-01T10:00:00Z", clientId, body)))
        advanceUntilIdle()

        val stored = vm.content().messages.single()
        assertEquals("s1", stored.id)
        assertEquals(MessageStatus.SENT, stored.status)
    }

    @Test
    fun aBlankDraftIsNotSent() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.updateDraft(" \n ")
        vm.send()
        advanceUntilIdle()

        assertTrue(repo.sends.isEmpty())
        assertTrue(vm.content().messages.isEmpty())
    }

    @Test
    fun anOfflineSendWaitsInTheOutboxAndShowsOneMessageOnceTheWorkerSendsIt() = runTest(dispatcher) {
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Network)) }
        val vm = viewModel()
        advanceUntilIdle()

        vm.updateDraft("hello")
        vm.send()
        advanceUntilIdle()
        val queued = vm.content().messages.single()
        assertEquals(MessageStatus.QUEUED, queued.status)

        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(message("s1", ME, "2026-12-01T10:00:00Z", queued.clientMessageId, "hello")), null),
        )
        outbox.items.value = listOf(OutboxMessage(queued.clientMessageId, "hello", OutboxState.SENT, message("s1", ME, "2026-12-01T10:00:00Z", queued.clientMessageId, "hello")))
        advanceUntilIdle()

        val stored = vm.content().messages.single()
        assertEquals("s1", stored.id)
        assertEquals(MessageStatus.SENT, stored.status)
    }

    @Test
    fun removingQueuedRowsRemovesTheirBubbles() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMessage("c-queued", "queued", OutboxState.QUEUED))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(1, vm.content().messages.size)
        outbox.items.value = emptyList()
        advanceUntilIdle()
        assertTrue(vm.content().messages.isEmpty())
    }

    @Test
    fun sentOutboxResponseIsReadableWhenReopenedOffline() = runTest(dispatcher) {
        val delivered = message("s1", ME, "2026-12-01T10:00:00Z", "c-1", "hello")
        outbox.items.value = listOf(OutboxMessage("c-1", "hello", OutboxState.SENT, delivered))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals("s1", vm.content().messages.single().id)
        assertEquals(MessageStatus.SENT, vm.content().messages.single().status)
    }

    @Test
    fun workerSuccessUpdatesTheBubbleEvenWhenRefreshingThePageFails() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMessage("c-1", "hello", OutboxState.QUEUED))
        val vm = viewModel()
        advanceUntilIdle()
        repo.pages[null] = ApiResult.Failure(ApiError.Network)
        val delivered = message("s1", ME, "2026-12-01T10:00:00Z", "c-1", "hello")
        outbox.items.value = listOf(OutboxMessage("c-1", "hello", OutboxState.SENT, delivered))
        advanceUntilIdle()
        assertEquals("s1", vm.content().messages.single().id)
        assertEquals(MessageStatus.SENT, vm.content().messages.single().status)
    }

    @Test
    fun retryingTheLoadKeepsAlreadyObservedQueuedMessages() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMessage("c-1", "hello", OutboxState.QUEUED))
        val vm = viewModel()
        advanceUntilIdle()
        vm.retry()
        advanceUntilIdle()
        assertEquals(MessageStatus.QUEUED, vm.content().messages.single().status)
    }

    @Test
    fun aForegroundFailedOutcomeKeepsTheDurableFailureReason() = runTest(dispatcher) {
        outbox.whenRetryable = SendOutcome.Failed
        outbox.failureReason = "Update the app before retrying this message."
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Network)) }
        val vm = viewModel()
        advanceUntilIdle()
        vm.updateDraft("hello")
        vm.send()
        advanceUntilIdle()
        assertEquals(outbox.failureReason, vm.content().messages.single().failureReason)
    }

    @Test
    fun aNewerWorkerRefreshCancelsTheOlderPageBeforeItCanHideDeliveredMessages() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMessage("c-a", "A", OutboxState.QUEUED), OutboxMessage("c-b", "B", OutboxState.QUEUED))
        val vm = viewModel()
        advanceUntilIdle()
        val older = CompletableDeferred<ApiResult<MessagePageDto>>()
        val newer = CompletableDeferred<ApiResult<MessagePageDto>>()
        val responses = ArrayDeque(listOf(older, newer))
        repo.refreshResult = { responses.removeFirst().await() }
        val a = message("s-a", ME, "2026-12-01T10:00:00Z", "c-a", "A")
        val b = message("s-b", ME, "2026-12-01T10:01:00Z", "c-b", "B")
        outbox.items.value = listOf(OutboxMessage("c-a", "A", OutboxState.SENT, a), OutboxMessage("c-b", "B", OutboxState.QUEUED))
        runCurrent()
        outbox.items.value = listOf(OutboxMessage("c-a", "A", OutboxState.SENT, a), OutboxMessage("c-b", "B", OutboxState.SENT, b))
        runCurrent()
        newer.complete(ApiResult.Success(MessagePageDto(listOf(b), "newer-history")))
        runCurrent()
        older.complete(ApiResult.Success(MessagePageDto(listOf(a), "older-history")))
        advanceUntilIdle()
        assertEquals(listOf("s-b"), vm.content().messages.map { it.id })
    }

    @Test
    fun messagesLeftInTheOutboxShowWhenTheChatOpens() = runTest(dispatcher) {
        outbox.items.value = listOf(
            OutboxMessage("c-queued", "queued", OutboxState.QUEUED),
            OutboxMessage("c-failed", "failed", OutboxState.FAILED),
        )
        val vm = viewModel()
        advanceUntilIdle()

        val statuses = vm.content().messages.associate { it.clientMessageId to it.status }
        assertEquals(mapOf("c-queued" to MessageStatus.QUEUED, "c-failed" to MessageStatus.FAILED), statuses)
    }

    @Test
    fun aFailedSendIsMarkedAndRetryReusesTheSameClientMessageId() = runTest(dispatcher) {
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Network)) }
        outbox.whenRetryable = SendOutcome.Failed
        val vm = viewModel()
        advanceUntilIdle()

        vm.updateDraft("hello")
        vm.send()
        advanceUntilIdle()
        val failed = vm.content().messages.single()
        assertEquals(MessageStatus.FAILED, failed.status)

        repo.sendResult = { CompletableDeferred(ApiResult.Success(message("s1", ME, "2026-12-01T10:00:00Z", failed.clientMessageId, "hello"))) }
        vm.retrySend(failed.clientMessageId)
        advanceUntilIdle()

        assertEquals(listOf(failed.clientMessageId, failed.clientMessageId), repo.sends.map { it.first })
        assertEquals(MessageStatus.SENT, vm.content().messages.single().status)
    }

    @Test
    fun loadOlderFollowsTheCursorAndMergesOlderMessagesFirst() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("2", OTHER, "2026-12-01T10:01:00Z")), "older"))
        repo.pages["older"] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()

        vm.loadOlder()
        advanceUntilIdle()

        assertEquals(listOf("1", "2"), vm.content().messages.map { it.id })
        assertFalse(vm.content().canLoadMore)
    }

    @Test
    fun refreshMergesNewMessagesWithoutDuplicatingOrReordering() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("2", OTHER, "2026-12-01T10:01:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()

        // A late message with an earlier server time arrives together with one already shown.
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(message("2", OTHER, "2026-12-01T10:01:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z")), null),
        )
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("1", "2"), vm.content().messages.map { it.id })
    }

    @Test
    fun refreshWithNoOverlapReplacesTheHistorySoNoGapIsLeft() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()

        // More than a page arrived while the screen was away: the newest page shares no id with what is shown.
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("90", OTHER, "2026-12-01T11:00:00Z")), "gap"))
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("90"), vm.content().messages.map { it.id })
        assertTrue(vm.content().canLoadMore)
    }

    @Test
    fun refreshOverlappingOnlyOnTheNewestMessageStillRestartsTheHistory() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(message("100", OTHER, "2026-12-01T12:00:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z")), null),
        )
        val vm = viewModel()
        advanceUntilIdle()

        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(message("100", OTHER, "2026-12-01T12:00:00Z"), message("71", OTHER, "2026-12-01T11:00:00Z")), "c71"),
        )
        vm.refresh()
        advanceUntilIdle()

        assertEquals(setOf("71", "100"), vm.content().messages.mapNotNull { it.id }.toSet())
        assertTrue(vm.content().canLoadMore)
    }

    @Test
    fun refreshWhoseOldestMessageWasSentHereStillRestartsTheHistory() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()
        repo.sendResult = { CompletableDeferred(ApiResult.Success(message("s1", ME, "2026-12-01T12:00:00Z", "c-s1", "hello"))) }
        vm.updateDraft("hello")
        vm.send()
        advanceUntilIdle()
        val sentId = "s1"
        assertTrue(vm.content().messages.any { it.id == sentId })

        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(message("130", OTHER, "2026-12-01T13:00:00Z"), message(sentId, ME, "2026-12-01T12:00:00Z")), "c-sent"),
        )
        vm.refresh()
        advanceUntilIdle()

        assertEquals(setOf("130", sentId), vm.content().messages.mapNotNull { it.id }.toSet())
        assertTrue(vm.content().canLoadMore)
    }

    @Test
    fun aSendTheServerRejectsIsDroppedWithANoticeInsteadOfAnEndlessRetry() = runTest(dispatcher) {
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))) }
        val vm = viewModel()
        advanceUntilIdle()

        vm.notices.test {
            vm.updateDraft("hello")
            vm.send()
            advanceUntilIdle()

            assertEquals(chatErrorMessage(ApiError.Unexpected(404, "NOT_FOUND")), awaitItem().text)
        }
        assertTrue(vm.content().messages.isEmpty())
    }

    @Test
    fun anUnreadableSendResponseIsNotOfferedForRetry() = runTest(dispatcher) {
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Unexpected(null, null))) }
        val vm = viewModel()
        advanceUntilIdle()
        val before = vm.content().messages

        vm.updateDraft("Hello")
        vm.send()
        advanceUntilIdle()

        assertEquals(before, vm.content().messages)
    }

    @Test
    fun aMessageOverTheServerLimitIsNotSentAndTheDraftIsKept() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        val tooLong = "a".repeat(MESSAGE_MAX_LENGTH + 1)

        vm.notices.test {
            vm.updateDraft(tooLong)
            vm.send()
            advanceUntilIdle()

            assertEquals(null, awaitItem().retry)
        }
        assertTrue(repo.sends.isEmpty())
        assertEquals(tooLong, vm.draft.value)
    }

    @Test
    fun aFailedOlderPageKeepsTheMessagesAndOffersRetry() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("2", OTHER, "2026-12-01T10:01:00Z")), "older"))
        repo.pages["older"] = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()

        vm.notices.test {
            vm.loadOlder()
            advanceUntilIdle()

            assertTrue(awaitItem().retry != null)
        }
        assertEquals(listOf("2"), vm.content().messages.map { it.id })
        assertTrue(vm.content().canLoadMore)
        assertFalse(vm.content().loadingOlder)
    }

    @Test
    fun theFirstMessageOfARunNamesItsSenderOnceTheMemberListArrives() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(
                listOf(message("2", OTHER, "2026-12-01T10:01:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z")),
                nextCursor = null,
            ),
        )
        val vm = viewModel()

        vm.state.test {
            assertEquals(ChatUiState.Loading, awaitItem())
            assertEquals(Sender("Family member", known = false), (awaitItem() as ChatUiState.Content).senderAt(0))
            val content = awaitItem() as ChatUiState.Content
            assertEquals(Sender("Ngọc Anh", known = true), content.senderAt(0))
            assertEquals(null, content.senderAt(1))
        }
        assertEquals(listOf("family-1"), family.requested)
    }

    @Test
    fun openingAndResumingFetchesTheMemberListOnce() = runTest(dispatcher) {
        val vm = viewModel()
        vm.refresh()
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("family-1"), family.requested)
    }

    @Test
    fun aSenderMissingFromTheListIsRefetchedOnRefreshAndThenAFormerMember() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", "user-new", "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(Sender("Former member", known = false), vm.content().senderAt(0))

        family.members = ApiResult.Success(listOf(FamilyMember("user-new", "Tuấn Anh", FamilyRole.MEMBER)))
        vm.refresh()
        advanceUntilIdle()

        assertEquals(Sender("Tuấn Anh", known = true), vm.content().senderAt(0))
    }

    @Test
    fun aMemberWhoJoinedWhileAwayIsNamedAfterRefreshMergesTheirMessage() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(Sender("Ngọc Anh", known = true), vm.content().senderAt(0))

        family.members = ApiResult.Success(
            listOf(
                FamilyMember(ME, "Văn Bảo", FamilyRole.OWNER),
                FamilyMember(OTHER, "Ngọc Anh", FamilyRole.MEMBER),
                FamilyMember("user-new", "Tuấn Anh", FamilyRole.MEMBER),
            ),
        )
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(
                listOf(message("2", "user-new", "2026-12-01T10:05:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z")),
                null,
            ),
        )
        vm.refresh()
        advanceUntilIdle()

        assertEquals(Sender("Tuấn Anh", known = true), vm.content().senderAt(1))
    }

    @Test
    fun aFailedMemberListKeepsTheChatUsableAndRetryOrRefreshTriesAgain() = runTest(dispatcher) {
        family.members = ApiResult.Failure(ApiError.Network)
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(Sender("Family member", known = false), vm.content().senderAt(0))

        family.members = ApiResult.Success(listOf(FamilyMember(OTHER, "Ngọc Anh", FamilyRole.MEMBER)))
        vm.retry()
        advanceUntilIdle()

        assertEquals(Sender("Ngọc Anh", known = true), vm.content().senderAt(0))
        assertEquals(2, family.requested.size)
    }

    @Test
    fun aPendingMessageIsSentAsMe() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.updateDraft("Hi")
        vm.send()
        advanceUntilIdle()

        assertEquals(ME, vm.content().messages.single().senderId)
    }
}
