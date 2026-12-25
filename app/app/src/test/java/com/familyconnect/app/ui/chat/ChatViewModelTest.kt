package com.familyconnect.app.ui.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.drafts.FakeDraftStore
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.location.LocationFixSource
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.moments.UploadedMedia
import com.familyconnect.app.api.moments.CreateMomentRequest
import com.familyconnect.app.api.moments.CreatedMoment
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.MessageOutbox
import com.familyconnect.app.core.outbox.OutboxMessage
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.SendOutcome
import com.familyconnect.app.core.outbox.isRetryable
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.core.realtime.RealtimeHints
import com.familyconnect.app.model.MessageStatus
import com.familyconnect.app.ui.common.model.UiText
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.yield
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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

private val CLOSED_DIRECT = UiText(R.string.chat_closed_direct, UiText(R.string.chat_person_title, "Ngọc Anh"))
private val NOT_FOUND = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))

private val OFFLINE = ApiResult.Failure(ApiError.Network)

private class FakeChatRepository : ChatRepository {
    var conversation: ApiResult<ConversationDto> =
        ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-01T00:00:00Z"))
    val pages = mutableMapOf<String?, ApiResult<MessagePageDto>>(null to ApiResult.Success(MessagePageDto(emptyList(), null)))
    val sends = mutableListOf<Pair<String, String>>()
    var sendResult: () -> CompletableDeferred<ApiResult<MessageDto>> = { CompletableDeferred() }
    val pendingSends = mutableListOf<CompletableDeferred<ApiResult<MessageDto>>>()
    val requestedFamilies = mutableListOf<String>()
    var refreshResult: (suspend () -> ApiResult<MessagePageDto>)? = null
    val openedDirect = mutableListOf<Pair<String, String>>()
    var direct: ((String, String) -> ApiResult<DirectConversationDto>) = { familyId, peer ->
        ApiResult.Success(DirectConversationDto("dm-1", familyId, "DIRECT", "2026-12-01T00:00:00Z", peer))
    }

    val snapshots = mutableListOf<Triple<String, String, LocationSnapshotDto>>()
    var snapshotResult: ApiResult<MessageDto> = ApiResult.Failure(ApiError.Network)

    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> {
        snapshots += Triple(conversationId, clientMessageId, location)
        return snapshotResult
    }

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ): ApiResult<MessageDto> = error("unused")

    override suspend fun myUserId(): ApiResult<String> = ApiResult.Success(ME)

    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> {
        requestedFamilies += familyId
        return conversation
    }

    override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean): ApiResult<DirectConversationDto> {
        openedDirect += familyId to peerUserId
        val result = direct(familyId, peerUserId)
        return cachedDirect?.takeIf { orCached && result == OFFLINE }?.let { ApiResult.Success(it) } ?: result
    }

    var cachedDirect: DirectConversationDto? = null

    val pagesOf = mutableMapOf<String, ApiResult<MessagePageDto>>()
    val sentTo = mutableListOf<String>()

    var newestPageFetches = 0

    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> {
        if (cursor == null) newestPageFetches += 1
        return if (refresh && refreshResult != null) refreshResult!!.invoke() else pagesOf[conversationId] ?: pages.getValue(cursor)
    }

    override suspend fun sendHelp(

        conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?, session: AccessToken?,

    ): ApiResult<MessageDto> = error("unused")
    val markedRead = mutableListOf<String>()
    var markReadResult: ApiResult<Unit> = ApiResult.Success(Unit)

    override suspend fun markRead(conversationId: String): ApiResult<Unit> {
        markedRead += conversationId
        return markReadResult
    }

    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> {
        sentTo += conversationId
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
    var photoResults: ArrayDeque<SendOutcome> = ArrayDeque()
    val photoTargets = mutableListOf<String>()
    val photoMediaIds = mutableListOf<String>()

    private val conversationOf = mutableMapOf<String, String>()
    val helpRetries = mutableListOf<Triple<String, String, LocationSnapshotDto?>>()

    override suspend fun sendHelp(
        familyId: String, conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?,
    ): SendOutcome {
        helpRetries += Triple(clientMessageId, body, location)
        items.value = items.value.map { if (it.clientMessageId == clientMessageId) it.copy(state = OutboxState.QUEUED) else it }
        return SendOutcome.Queued
    }

    override suspend fun sendPhoto(
        familyId: String, conversationId: String, clientMessageId: String, mediaId: String,
    ): SendOutcome {
        lastPhotoMediaId = mediaId
        photoTargets += conversationId
        photoMediaIds += mediaId
        photoResults.removeFirstOrNull()?.let { return it }
        items.value = items.value.filterNot { it.clientMessageId == clientMessageId } +
            OutboxMessage(clientMessageId, "📷 Photo", OutboxState.QUEUED, mediaId = mediaId)
        return SendOutcome.Queued
    }

    var lastPhotoMediaId: String? = null

    override suspend fun send(familyId: String, conversationId: String, clientMessageId: String, body: String): SendOutcome =
        when (val result = repo.send(conversationId, clientMessageId, body)) {
            is ApiResult.Success -> SendOutcome.Sent(result.value)
            is ApiResult.Failure -> if (result.error.isRetryable) whenRetryable else SendOutcome.Rejected(result.error)
        }.also { outcome ->
            conversationOf[clientMessageId] = conversationId
            val state = when (outcome) {
                SendOutcome.Queued -> OutboxState.QUEUED
                SendOutcome.Failed -> OutboxState.FAILED
                else -> null
            }
            if (state != null) items.value = items.value.filterNot { it.clientMessageId == clientMessageId } +
                OutboxMessage(clientMessageId, body, state, failureReason = failureReason)
            yield()
        }

    override fun messages(conversationId: String) =
        items.map { all -> all.filter { (conversationOf[it.clientMessageId] ?: conversationId) == conversationId } }
}

private class FakeHints : RealtimeHints {
    override val events = MutableSharedFlow<RealtimeEvent>()
    override fun reconnect() = Unit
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
    private val hints = FakeHints()
    private val uploads = FakeUploads()
    private val encoder = FakeEncoder()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(
        saved: SavedStateHandle = SavedStateHandle(mapOf("familyId" to "family-1", "name" to "Home")),
        fixes: LocationFixSource = LocationFixSource { error("Unexpected location request") },
    ) = ChatViewModel(saved, repo, family, outbox, hints, fixes, drafts, uploads, encoder)

    @Test
    fun aSnapshotRetriesWithTheSameFixAndIdThenAppearsOnceInChat() = runTest(dispatcher) {
        val captured = Instant.parse("2026-12-01T09:00:00Z")
        val location = LocationSnapshotDto(12.5, 45.5, 8.0, "2026-12-01T09:00:00Z")
        val fix = CompletableDeferred<LocationFix>()
        var captures = 0
        val vm = viewModel { captures++; fix.await() }
        advanceUntilIdle()

        vm.state.test {
            awaitItem()
            vm.sendSnapshot(precise = true)
            assertTrue((awaitItem() as ChatUiState.Content).capturingSnapshot)
            vm.sendSnapshot(precise = true)
            fix.complete(LocationFix(12.5, 45.5, 8f, captured))
            advanceUntilIdle()
            val (conversation, id, payload) = repo.snapshots.single()
            assertEquals("conv-1", conversation)
            assertEquals(UUID.fromString(id).toString(), id)
            assertEquals(location, payload)
            assertEquals(MessageStatus.FAILED, vm.content().messages.single().status)
            assertEquals(UiText(R.string.chat_location_message), vm.content().messages.single().placeholder)

            repo.snapshotResult = ApiResult.Success(
                message("1", ME, "2026-12-01T09:01:00Z", id)
                    .copy(type = "LOCATION", body = null, location = location),
            )
            vm.retrySend(id)
            advanceUntilIdle()

            assertEquals(List(2) { Triple(conversation, id, location) }, repo.snapshots)
            assertEquals(1, captures)
            val sent = vm.content().messages.single()
            assertEquals(MessageStatus.SENT, sent.status)
            assertEquals(location, sent.location)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aPickedPhotoIsEncodedUploadedOnceAndQueuedWithItsMediaId() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        vm.sendPhoto("content://photo/1")
        advanceUntilIdle()

        assertEquals(
            listOf("family-1" to byteArrayOf(1, 2, 3).toList()),
            uploads.uploaded.map { it.first to it.second.toList() },
        )
        assertEquals("media-1", outbox.lastPhotoMediaId)
        assertEquals("📷 Photo", outbox.items.value.single().body)
        assertEquals(UiText(R.string.chat_photo_message), vm.content().messages.single().placeholder)
    }

    @Test
    fun retryingAFailedPhotoResendsThePhotoAndNeverPostsItsText() = runTest(dispatcher) {
        outbox.lastPhotoMediaId = null
        outbox.items.value = listOf(OutboxMessage("c-photo", "📷 Photo", OutboxState.FAILED, mediaId = "media-1"))
        val vm = viewModel()
        advanceUntilIdle()
        val uploadsBefore = uploads.uploaded.size

        vm.retrySend("c-photo")
        advanceUntilIdle()

        assertEquals("media-1", outbox.lastPhotoMediaId)
        assertTrue(repo.sends.isEmpty())
        assertEquals(uploadsBefore, uploads.uploaded.size)
    }

    @Test
    fun aPhotoSentToAnArchivedDirectChatKeepsItsMediaIdOnThePairsNewConversation() = runTest(dispatcher) {
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = dm2
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(emptyList(), null))
        outbox.photoResults = ArrayDeque(listOf(SendOutcome.Rejected(ApiError.Unexpected(404, null)), SendOutcome.Queued))

        vm.sendPhoto("content://photo/1")
        advanceUntilIdle()

        assertEquals(listOf("dm-1", "dm-2"), outbox.photoTargets)
        assertEquals(listOf("media-1", "media-1"), outbox.photoMediaIds)
    }

    @Test
    fun aRefusedPhotoStaysFailedWhenTheServerCannotSayWhichDirectChatIsCurrent() = runTest(dispatcher) {
        val vm = directViewModel()
        advanceUntilIdle()
        repo.cachedDirect = DirectConversationDto("dm-1", "family-1", "DIRECT", "2026-12-01T00:00:00Z", OTHER)
        repo.direct = { _, _ -> OFFLINE }
        outbox.photoResults = ArrayDeque(listOf(SendOutcome.Rejected(ApiError.Unexpected(404, null))))

        vm.sendPhoto("content://photo/1")
        advanceUntilIdle()

        assertEquals(MessageStatus.FAILED, vm.content().messages.single().status)
    }

    @Test
    fun aDirectChatOpensFromTheCacheWhenTheServerCannotBeReached() = runTest(dispatcher) {
        repo.cachedDirect = DirectConversationDto("dm-1", "family-1", "DIRECT", "2026-12-01T00:00:00Z", OTHER)
        repo.direct = { _, _ -> OFFLINE }

        val vm = directViewModel()
        advanceUntilIdle()

        assertTrue(vm.content().isDirect)
    }


    @Test
    fun deniedLocationPermissionPromptsWithoutReadingGpsOrSending() = runTest(dispatcher) {
        var requestedFix = false
        val vm = viewModel { requestedFix = true; error("Unexpected location request") }
        advanceUntilIdle()
        vm.notices.test {
            vm.sendSnapshot(precise = null)
            assertEquals(UiText(R.string.chat_location_permission), awaitItem().text)
        }
        assertFalse(requestedFix)
        assertTrue(repo.snapshots.isEmpty())
        assertTrue(vm.content().messages.isEmpty())
    }

    @Test
    fun aFailedLocationFixPromptsWithoutSending() = runTest(dispatcher) {
        val vm = viewModel { throw IllegalStateException("Location disabled") }
        advanceUntilIdle()
        vm.notices.test {
            vm.sendSnapshot(precise = true)
            assertEquals(UiText(R.string.chat_location_unavailable), awaitItem().text)
        }
        assertFalse(vm.content().capturingSnapshot)
        assertTrue(repo.snapshots.isEmpty())
    }

    @Test
    fun aSlowLocationFixTimesOutAndReenablesTheActionWithoutSending() = runTest(dispatcher) {
        val vm = viewModel { awaitCancellation() }
        advanceUntilIdle()
        vm.notices.test {
            vm.sendSnapshot(precise = false)
            assertTrue(vm.content().capturingSnapshot)
            advanceUntilIdle()
            assertEquals(UiText(R.string.chat_location_unavailable), awaitItem().text)
        }
        assertFalse(vm.content().capturingSnapshot)
        assertTrue(repo.snapshots.isEmpty())
    }

    @Test
    fun tappingASnapshotInMixedHistoryOpensItsOriginalCoordinates() = runTest(dispatcher) {
        val location = LocationSnapshotDto(-12.5, 45.5, 175.0, "2026-12-01T09:00:00Z")
        val text = message("1", ME, "2026-12-01T09:01:00Z", body = "Meet here?")
        val snapshot = message("2", OTHER, "2026-12-01T09:02:00Z")
            .copy(type = "LOCATION", body = null, location = location)
        newestIs(snapshot, text)
        val vm = viewModel()
        advanceUntilIdle()

        vm.state.test {
            val content = awaitItem() as ChatUiState.Content
            assertEquals("Meet here?", content.messages[0].text)
            assertEquals(null, content.messages[0].location)
            assertEquals(location, content.messages[1].location)
            vm.openSnapshot(text.clientMessageId)
            expectNoEvents()
            vm.openSnapshot(snapshot.clientMessageId)
            assertEquals(location, (awaitItem() as ChatUiState.Content).mapSnapshot)
            vm.closeSnapshot()
            assertEquals(null, (awaitItem() as ChatUiState.Content).mapSnapshot)
        }
    }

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
        assertEquals(UiText(R.string.chat_person_title, "Home"), vm.title)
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
    fun anOlderHandleDoesNotOverwriteTheNewerMessageDraft() = runTest(dispatcher) {
        val saved = SavedStateHandle(mapOf("familyId" to "family-1", "name" to "Home"))
        val vm = viewModel(saved)
        advanceUntilIdle()
        vm.updateDraft("Before background")
        val oldHandle = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        vm.updateDraft("Latest durable edit")

        val restored = viewModel(oldHandle)
        advanceUntilIdle()

        assertEquals("Latest durable edit", restored.draft.value)
        assertEquals("Latest durable edit", drafts.messages["conv-1"])
    }

    @Test
    fun clearingTheDraftWhileItLoadsDoesNotRestoreOldText() = runTest(dispatcher) {
        drafts.messages["conv-1"] = "Stored text"
        val gate = CompletableDeferred<Unit>()
        drafts.messageReadGate = gate
        val vm = viewModel()
        runCurrent()
        vm.updateDraft("New text")
        vm.updateDraft("")
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("", vm.draft.value)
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

            assertEquals(UiText(R.string.chat_error_unavailable), awaitItem().text)
        }
        assertTrue(vm.content().messages.isEmpty())
    }

    @Test
    fun validationErrorsUseTheAppMessageInsteadOfServerText() {
        assertEquals(UiText(R.string.chat_error_validation), chatErrorMessage(ApiError.Validation("private server detail")))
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

            val notice = awaitItem()
            assertEquals(UiText(R.string.chat_message_too_long, MESSAGE_MAX_LENGTH), notice.text)
            assertEquals(null, notice.retry)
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
            assertEquals(Sender(null, known = false, placeholder = UiText(R.string.chat_family_member)), (awaitItem() as ChatUiState.Content).senderAt(0))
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
        assertEquals(Sender(null, known = false, placeholder = UiText(R.string.chat_former_member)), vm.content().senderAt(0))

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

        assertEquals(Sender(null, known = false, placeholder = UiText(R.string.chat_family_member)), vm.content().senderAt(0))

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

    @Test
    fun aDirectChatOpensThePairsConversationAndNamesNoSenders() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()

        vm.state.test {
            assertEquals(ChatUiState.Loading, awaitItem())
            val content = awaitItem() as ChatUiState.Content
            assertEquals(listOf("1"), content.messages.map { it.id })
            assertEquals(null, content.senderAt(0))
            assertTrue(content.isDirect)
        }
        assertEquals(listOf("family-1" to OTHER), repo.openedDirect)
        assertTrue(repo.requestedFamilies.isEmpty())
        assertTrue(family.requested.isEmpty())
        assertEquals(UiText(R.string.chat_person_title, "Ngọc Anh"), vm.title)
    }

    @Test
    fun aDirectChatWithSomeoneWhoLeftTheFamilySaysSoAndOffersNoRetry() = runTest(dispatcher) {
        repo.direct = { _, _ -> ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        val vm = directViewModel()
        advanceUntilIdle()

        assertEquals(
            ChatUiState.Error(CLOSED_DIRECT, canRetry = false),
            vm.state.value,
        )
    }

    @Test
    fun aGroupChatThatFailsToOpenCanBeRetried() = runTest(dispatcher) {
        repo.conversation = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(true, (vm.state.value as ChatUiState.Error).canRetry)
    }

    @Test
    fun sendingToADirectChatArchivedByARejoinMovesToThePairsNewConversation() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = { familyId, peer -> ApiResult.Success(DirectConversationDto("dm-2", familyId, "DIRECT", "2026-12-02T00:00:00Z", peer)) }
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(emptyList(), null))
        repo.sendResult = {
            CompletableDeferred(
                if (repo.sentTo.last() == "dm-1") NOT_FOUND
                else ApiResult.Success(MessageDto("9", "dm-2", ME, repo.sends.last().first, "TEXT", "Hi again", "2026-12-02T10:00:00Z")),
            )
        }

        vm.updateDraft("Hi again")
        vm.send()
        advanceUntilIdle()

        assertEquals(listOf("dm-1", "dm-2"), repo.sentTo)
        assertEquals(1, repo.sends.map { it.first }.distinct().size)
        assertEquals(listOf("9" to MessageStatus.SENT), vm.content().messages.map { it.id to it.status })
    }

    @Test
    fun sendingToADirectChatClosedByARemovalKeepsTheHistoryAndSaysWhy() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = { _, _ -> NOT_FOUND } // the peer was removed and has not rejoined
        repo.sendResult = { CompletableDeferred(NOT_FOUND) }

        vm.notices.test {
            vm.updateDraft("Still there?")
            vm.send()
            advanceUntilIdle()

            val notice = awaitItem()
            assertEquals(CLOSED_DIRECT, notice.text)
            assertEquals(null, notice.retry)
        }
        assertEquals(listOf("dm-1"), repo.sentTo)
        assertEquals(listOf("1"), vm.content().messages.map { it.id })
    }

    @Test
    fun refreshingADirectChatArchivedByARejoinShowsThePairsNewConversation() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.pagesOf["dm-1"] = NOT_FOUND
        repo.direct = { familyId, peer -> ApiResult.Success(DirectConversationDto("dm-2", familyId, "DIRECT", "2026-12-02T00:00:00Z", peer)) }
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(listOf(message("7", OTHER, "2026-12-02T10:00:00Z")), null))

        vm.notices.test {
            vm.refresh()
            advanceUntilIdle()
            expectNoEvents()
        }
        assertEquals(listOf("7"), vm.content().messages.map { it.id })
    }

    @Test
    fun readingADirectChatTheCallerWasRemovedFromClosesItWithoutARetry() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), "older"))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.pagesOf["dm-1"] = NOT_FOUND
        repo.direct = { _, _ -> NOT_FOUND }

        vm.loadOlder()
        advanceUntilIdle()

        assertEquals(ChatUiState.Error(CLOSED_DIRECT, canRetry = false), vm.state.value)
    }

    @Test
    fun retryingADirectChatAsksForThePairsConversationAgain() = runTest(dispatcher) {
        repo.pagesOf["dm-1"] = ApiResult.Failure(ApiError.Network)
        val vm = directViewModel()
        advanceUntilIdle()
        repo.pagesOf["dm-1"] = NOT_FOUND
        repo.direct = { familyId, peer -> ApiResult.Success(DirectConversationDto("dm-2", familyId, "DIRECT", "2026-12-02T00:00:00Z", peer)) }

        vm.retry()
        advanceUntilIdle()

        assertTrue(vm.content().messages.isEmpty())
        assertEquals(2, repo.openedDirect.size)
    }

    private val dm2 = { familyId: String, peer: String ->
        ApiResult.Success(DirectConversationDto("dm-2", familyId, "DIRECT", "2026-12-02T00:00:00Z", peer))
    }

    @Test
    fun refreshMovesTheMemberWhoStayedToThePairsNewConversation() = runTest(dispatcher) {
        repo.pagesOf["dm-1"] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = dm2
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(listOf(message("7", OTHER, "2026-12-02T10:00:00Z")), null))

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("7"), vm.content().messages.map { it.id })
    }

    @Test
    fun refreshKeepsTheArchivedHistoryWhileThePeerIsOutOfTheFamily() = runTest(dispatcher) {
        repo.pagesOf["dm-1"] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = { _, _ -> NOT_FOUND }

        vm.notices.test {
            vm.refresh()
            advanceUntilIdle()
            expectNoEvents()
        }
        assertEquals(listOf("1"), vm.content().messages.map { it.id })
    }

    @Test
    fun movingToThePairsNewConversationKeepsMessagesNotYetSent() = runTest(dispatcher) {
        val vm = directViewModel()
        advanceUntilIdle()
        repo.sendResult = { CompletableDeferred(ApiResult.Failure(ApiError.Network)) }
        vm.updateDraft("first")
        vm.send()
        advanceUntilIdle()
        repo.direct = dm2
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(emptyList(), null))
        repo.sendResult = {
            CompletableDeferred(
                if (repo.sentTo.last() == "dm-1") NOT_FOUND
                else ApiResult.Success(MessageDto("9", "dm-2", ME, repo.sends.last().first, "TEXT", "second", "2026-12-02T10:00:00Z")),
            )
        }

        vm.updateDraft("second")
        vm.send()
        advanceUntilIdle()

        assertEquals(
            setOf("first" to MessageStatus.FAILED, "second" to MessageStatus.SENT),
            vm.content().messages.map { it.text to it.status }.toSet(),
        )
        vm.retrySend(vm.content().messages.first { it.text == "first" }.clientMessageId)
        advanceUntilIdle()
        assertEquals("dm-2", repo.sentTo.last())
    }

    @Test
    fun aSendToAnArchivedDirectChatStaysRetryableWhenTheNewConversationCannotBeReached() = runTest(dispatcher) {
        val vm = directViewModel()
        advanceUntilIdle()
        repo.direct = { _, _ -> ApiResult.Failure(ApiError.Network) }
        repo.sendResult = { CompletableDeferred(NOT_FOUND) }

        vm.updateDraft("hello")
        vm.send()
        advanceUntilIdle()

        assertEquals(listOf("hello" to MessageStatus.FAILED), vm.content().messages.map { it.text to it.status })
    }

    private fun directViewModel() = ChatViewModel(
        SavedStateHandle(mapOf("familyId" to "family-1", "name" to "Ngọc Anh", "peer" to OTHER)),
        repo,
        family,
        outbox,
        hints,
        LocationFixSource { error("Unexpected location request") },
        drafts,
        uploads,
        encoder,
    )

    @Test
    fun aHelpMessageShowsItsTextMarkedAsARequestForHelp() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(MessageDto("1", "conv-1", OTHER, "c-1", "HELP", "Please call me", "2026-12-01T10:00:00Z")), nextCursor = null),
        )
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(listOf("Please call me"), vm.content().messages.map { it.text })
    }

    @Test
    fun aHelpMessageStillWaitingInTheOutboxIsMarkedTheSameWay() = runTest(dispatcher) {
        outbox.items.value = listOf(OutboxMessage("c-help", "Please call me", OutboxState.QUEUED, isHelp = true))
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(listOf("Please call me"), vm.content().messages.map { it.text })
    }

    @Test
    fun aHelpSnapshotIsVisibleToTheRecipientAndOpensLikeOtherSnapshots() = runTest(dispatcher) {
        val snapshot = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-01T09:00:00Z")
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(
            MessageDto("1", "conv-1", OTHER, "help-id", "HELP", "Please call me", "2026-12-01T10:00:00Z", snapshot),
        ), null))
        val vm = viewModel(); advanceUntilIdle()
        val message = vm.content().messages.single()
        assertTrue(message.isHelp)
        assertEquals("Please call me", message.text)
        assertEquals(snapshot, message.location)
        vm.openSnapshot("help-id")
        assertEquals(snapshot, vm.content().mapSnapshot)
    }

    @Test
    fun aFailedHelpRetryKeepsItsTypeOriginalTextAndOptionalSnapshot() = runTest(dispatcher) {
        val snapshot = LocationSnapshotDto(10.5, 106.5, 12.0, "2026-12-01T09:00:00Z")
        outbox.items.value = listOf(
            OutboxMessage("help-location", "Please call me", OutboxState.FAILED, isHelp = true, location = snapshot),
            OutboxMessage("help-text", "Still here", OutboxState.FAILED, isHelp = true),
        )
        val vm = viewModel(); advanceUntilIdle()
        vm.retrySend("help-location"); advanceUntilIdle()
        vm.retrySend("help-text"); advanceUntilIdle()
        assertEquals(listOf(Triple("help-location", "Please call me", snapshot), Triple("help-text", "Still here", null)), outbox.helpRetries)
        assertTrue(repo.sends.isEmpty())
        assertTrue(repo.snapshots.isEmpty())
    }

    @Test
    fun aMessageTypeThisVersionCannotShowGetsAPlaceholderInsteadOfAnEmptyBubble() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(
                listOf(
                    MessageDto("4", "conv-1", OTHER, "c-4", "FUTURE_TYPE", null, "2026-12-01T10:03:00Z"),
                    MessageDto("3", "conv-1", OTHER, "c-3", "TEXT", "still readable", "2026-12-01T10:02:00Z"),
                    MessageDto("2", "conv-1", OTHER, "c-2", "PHOTO", null, "2026-12-01T10:01:00Z", mediaId = "m-2"),
                    MessageDto("1", "conv-1", OTHER, "c-1", "LOCATION", null, "2026-12-01T10:00:00Z"),
                ),
                nextCursor = null,
            ),
        )
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(
            listOf(
                UiText(R.string.chat_location_message),
                UiText(R.string.chat_photo_message),
                null,
                UiText(R.string.chat_unsupported_message),
            ),
            vm.content().messages.map { it.placeholder },
        )
        assertEquals(listOf("", "", "still readable", ""), vm.content().messages.map { it.text })
    }

    @Test
    fun aTextMessageThatMatchesTheOldLocationPhraseKeepsItsBody() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Success(
            MessagePageDto(listOf(MessageDto("1", "conv-1", OTHER, "c-1", "TEXT", "Shared a location", "2026-12-01T10:00:00Z")), null),
        )
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals("Shared a location", vm.content().messages.single().text)
        assertEquals(null, vm.content().messages.single().placeholder)
    }

    @Test
    fun aHintForThisChatFetchesTheNewMessageWithoutARefresh() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "1"))
        advanceUntilIdle()

        assertEquals(listOf("1"), vm.content().messages.map { it.id })
    }

    @Test
    fun hintsForOtherConversationsAndOtherKindsAreIgnored() = runTest(dispatcher) {
        viewModel()
        advanceUntilIdle()
        val fetches = repo.newestPageFetches

        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-other", "9"))
        hints.events.emit(RealtimeEvent.MomentCreated("family-1", "moment-1"))
        advanceUntilIdle()

        assertEquals(fetches, repo.newestPageFetches)
    }

    @Test
    fun aReconnectRefetchesBecauseHintsMayHaveBeenMissed() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        hints.events.emit(RealtimeEvent.Resync)
        advanceUntilIdle()

        assertEquals(listOf("1"), vm.content().messages.map { it.id })
    }

    @Test
    fun aChatThatFailedToOpenOfflineLoadsOnReconnect() = runTest(dispatcher) {
        repo.conversation = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value is ChatUiState.Error)

        repo.conversation = ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-01T00:00:00Z"))
        repo.pages[null] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        hints.events.emit(RealtimeEvent.Resync)
        advanceUntilIdle()

        assertEquals(listOf("1"), vm.content().messages.map { it.id })
    }

    @Test
    fun aClosedDirectChatIsNotReopenedOnReconnect() = runTest(dispatcher) {
        repo.direct = { _, _ -> ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        val vm = directViewModel()
        advanceUntilIdle()
        val closed = vm.state.value

        hints.events.emit(RealtimeEvent.Resync)
        advanceUntilIdle()

        assertEquals(closed, vm.state.value)
        assertEquals(false, (closed as ChatUiState.Error).canRetry)
    }

    private fun newestIs(vararg messages: MessageDto) {
        repo.pages[null] = ApiResult.Success(MessagePageDto(messages.toList(), null))
    }

    @Test
    fun openingTheChatOnScreenMarksItReadOnce() = runTest(dispatcher) {
        newestIs(message("1", OTHER, "2026-12-01T10:00:00Z"))
        val vm = viewModel()
        vm.setVisible(true)
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("conv-1"), repo.markedRead)
    }

    @Test
    fun aMessageArrivingWhileOnScreenMarksTheChatReadAgain() = runTest(dispatcher) {
        newestIs(message("1", OTHER, "2026-12-01T10:00:00Z"))
        val vm = viewModel()
        vm.setVisible(true)
        advanceUntilIdle()

        newestIs(message("2", OTHER, "2026-12-01T10:01:00Z"), message("1", OTHER, "2026-12-01T10:00:00Z"))
        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "2"))
        advanceUntilIdle()

        assertEquals(listOf("conv-1", "conv-1"), repo.markedRead)
    }

    @Test
    fun aMessageArrivingWhileOffScreenIsReadOnlyWhenTheChatComesBack() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        newestIs(message("1", OTHER, "2026-12-01T10:00:00Z"))
        hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "1"))
        advanceUntilIdle()
        assertEquals(emptyList<String>(), repo.markedRead)

        vm.setVisible(true)
        advanceUntilIdle()

        assertEquals(listOf("conv-1"), repo.markedRead)
    }

    @Test
    fun openingAChatWithNoMessageFromOthersStillReportsItOnce() = runTest(dispatcher) {
        newestIs(message("1", ME, "2026-12-01T10:00:00Z"))
        val vm = viewModel()
        vm.setVisible(true)
        advanceUntilIdle()
        newestIs(message("2", ME, "2026-12-01T10:01:00Z"), message("1", ME, "2026-12-01T10:00:00Z"))
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("conv-1"), repo.markedRead)
    }

    @Test
    fun aFetchStillRunningForADirectConversationThatMovedDoesNotMarkTheNewOneRead() = runTest(dispatcher) {
        repo.pagesOf["dm-1"] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        vm.setVisible(true)
        advanceUntilIdle()
        val slowFetch = CompletableDeferred<ApiResult<MessagePageDto>>()
        repo.refreshResult = { slowFetch.await() }
        vm.refresh()
        advanceUntilIdle()

        repo.direct = { familyId, peer -> ApiResult.Success(DirectConversationDto("dm-2", familyId, "DIRECT", "2026-12-02T00:00:00Z", peer)) }
        repo.pagesOf["dm-2"] = ApiResult.Success(MessagePageDto(emptyList(), null))
        vm.refresh()
        advanceUntilIdle()
        val readBeforeTheOldFetchAnswers = repo.markedRead.toList()
        slowFetch.complete(ApiResult.Success(MessagePageDto(listOf(message("2", OTHER, "2026-12-01T10:01:00Z")), null)))
        advanceUntilIdle()

        assertEquals(listOf("dm-1", "dm-2"), readBeforeTheOldFetchAnswers)
        assertEquals(readBeforeTheOldFetchAnswers, repo.markedRead)
    }

    @Test
    fun aFailedMarkReadIsSilentAndTriedAgainOnTheNextFetch() = runTest(dispatcher) {
        newestIs(message("1", OTHER, "2026-12-01T10:00:00Z"))
        repo.markReadResult = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.notices.test {
            vm.setVisible(true)
            advanceUntilIdle()
            repo.markReadResult = ApiResult.Success(Unit)
            vm.refresh()
            advanceUntilIdle()
            vm.refresh()
            advanceUntilIdle()

            expectNoEvents()
        }
        assertEquals(listOf("1"), vm.content().messages.map { it.id })
        assertEquals(listOf("conv-1", "conv-1"), repo.markedRead)
    }

    @Test
    fun aDirectConversationIsMarkedReadByItsOwnId() = runTest(dispatcher) {
        repo.pagesOf["dm-1"] = ApiResult.Success(MessagePageDto(listOf(message("1", OTHER, "2026-12-01T10:00:00Z")), null))
        val vm = directViewModel()
        vm.setVisible(true)
        advanceUntilIdle()

        assertEquals(listOf("dm-1"), repo.markedRead)
    }
}

private class FakeUploads : MomentUploadRepository {
    val uploaded = mutableListOf<Pair<String, ByteArray>>()
    var result: ApiResult<UploadedMedia> = ApiResult.Success(UploadedMedia("media-1"))

    override suspend fun uploadPhoto(
        familyId: String,
        jpeg: ByteArray,
        session: AccessToken?,
        onProgress: (Float) -> Unit,
    ): ApiResult<UploadedMedia> {
        uploaded += familyId to jpeg
        return result
    }

    override suspend fun createMoment(
        familyId: String,
        request: CreateMomentRequest,
        session: AccessToken?,
    ): ApiResult<CreatedMoment> = error("unused")
}

private class FakeEncoder : UploadPhotoEncoder {
    var bytes = byteArrayOf(1, 2, 3)

    override suspend fun encode(uri: String, rotation: Int, crop: PhotoCrop?): ByteArray = bytes
}
