package com.familyconnect.app.ui.chat.thread

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.dto.SyncTombstone
import com.familyconnect.app.model.ChatContent
import com.familyconnect.app.model.ChatLocation
import com.familyconnect.app.testing.CONVERSATION
import com.familyconnect.app.testing.FakeChatRepository
import com.familyconnect.app.testing.FakeRealtimeEvents
import com.familyconnect.app.testing.InMemoryDraftDao
import com.familyconnect.app.testing.testDrafts
import com.familyconnect.app.testing.messageHint
import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.TestChatOutbox
import com.familyconnect.app.testing.message
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ChatThreadViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private fun page(vararg items: MessageResponse, next: String? = null): suspend () -> ApiResult<MessagePageResponse> =
        { ApiResult.Success(MessagePageResponse(items.toList(), next)) }

    private val realtime = FakeRealtimeEvents()

    @get:Rule val tmp = TemporaryFolder()

    /** The real outbox over an in-memory table; set by [viewModel]. */
    private lateinit var outbox: TestChatOutbox

    /** The drafts table; it outlives each ViewModel, as Room outlives the process. */
    private val draftRows = InMemoryDraftDao()

    private fun viewModel(repository: FakeChatRepository, conversationId: String = CONVERSATION): ChatThreadViewModel {
        outbox = TestChatOutbox(repository, tmp.root, dispatcher)
        return ChatThreadViewModel(
            SavedStateHandle(mapOf(ChatThreadViewModel.CONVERSATION_ID to conversationId)), repository, outbox.chat, realtime.dispatcher,
            testDrafts(draftRows),
        )
    }

    /** A refusal the outbox does not retry on its own (any 4xx but 408/429). */
    private val refused = ApiResult.Failure(ApiError.Unexpected(403, "FORBIDDEN"))

    private val ChatThreadViewModel.ready get() = state.value as ChatThreadUiState.Ready

    @Test fun loadsNewestPageOldestFirstWithCursorForOlder() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"), next = "cursor-1")
        }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(ChatThreadUiState.Loading, awaitItem())
            val ready = awaitItem() as ChatThreadUiState.Ready
            assertEquals(CONVERSATION, ready.conversationId)
            assertEquals(ME, ready.myUserId)
            assertEquals(listOf("a", "b"), ready.messages.map { it.serverId })
            assertEquals("cursor-1", ready.olderCursor)
        }
    }

    @Test fun titleComesFromTheNavArgumentOrDefaults() {
        val repository = FakeChatRepository()
        val titled = SavedStateHandle(mapOf(ChatThreadViewModel.CONVERSATION_ID to CONVERSATION, ChatThreadViewModel.TITLE to "Mom"))
        assertEquals("Mom", ChatThreadViewModel(titled, repository, TestChatOutbox(repository, tmp.root, dispatcher).chat, realtime.dispatcher, testDrafts()).title)
        assertEquals("Chat", viewModel(repository).title)
    }

    @Test fun initialFailureCanBeRetried() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { me = ApiResult.Failure(ApiError.Network) }
        val vm = viewModel(repository)
        runCurrent()
        assertEquals(ChatThreadUiState.Failed(ApiError.Network), vm.state.value)
        repository.me = ApiResult.Success(ME)
        vm.load()
        runCurrent()
        assertEquals(emptyList<ChatItem>(), vm.ready.messages)
    }

    @Test fun sendShowsPendingThenTheStoredMessage() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<MessageResponse>>()
        val repository = FakeChatRepository().apply { sendResult = { response.await() } }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("  Dinner at 7?  ")
        vm.send()
        runCurrent()

        val pending = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Pending, pending.status)
        assertEquals(ChatContent.Text("Dinner at 7?"), pending.content)
        assertEquals("", vm.draft.value)
        val request = repository.sent.single()
        assertEquals(FakeChatRepository.Sent(CONVERSATION, pending.clientMessageId, "Dinner at 7?"), request)

        response.complete(ApiResult.Success(message("s1", "2026-12-01T10:00:00Z", ME, request.clientMessageId, request.body)))
        runCurrent()
        val stored = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Sent, stored.status)
        assertEquals("s1", stored.serverId)
    }

    @Test fun blankOrTooLongDraftsAreNotSent() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("   \n ")
        vm.send()
        vm.updateDraft("x".repeat(ChatThreadViewModel.MAX_BODY + 1))
        vm.send()
        runCurrent()
        assertEquals(0, repository.sent.size)
        assertEquals(emptyList<ChatItem>(), vm.ready.messages)
    }

    @Test fun aRefusedMessageIsFailedAndRetriedWithTheSameClientMessageId() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val succeed = repository.sendResult
        repository.sendResult = { refused }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("hello")
        vm.send()
        runCurrent()
        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)

        repository.sendResult = succeed
        vm.retry(failed.clientMessageId)
        runCurrent()

        assertEquals(listOf(failed.clientMessageId, failed.clientMessageId), repository.sent.map { it.clientMessageId })
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.single().status)
    }

    @Test fun anOfflineMessageStaysPendingAndGoesOutOnceWhenTheNetworkReturns() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val succeed = repository.sendResult
        repository.sendResult = { ApiResult.Failure(ApiError.Network) }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("hello")
        vm.send()
        runCurrent()
        assertEquals(DeliveryStatus.Pending, vm.ready.messages.single().status)
        assertTrue(outbox.wantsRetry)

        repository.sendResult = succeed
        outbox.drainAgain()
        runCurrent()

        assertEquals(1, repository.sent.map { it.clientMessageId }.distinct().size)
        assertEquals(listOf("server-${repository.sent.first().clientMessageId}"), vm.ready.messages.map { it.serverId })
    }

    @Test fun aFailedMessageCarriesTheReasonForItsChip() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { sendResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) } }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("hello")
        vm.send()
        runCurrent()

        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)
        assertEquals("NOT_FOUND", failed.error)
    }

    @Test fun theThreadSaysWhenTheServerLastAnswered() = runTest(dispatcher) {
        val saved = Instant.parse("2026-12-01T09:00:00Z")
        val repository = FakeChatRepository().apply { savedAt = saved }
        val vm = viewModel(repository)
        runCurrent()
        assertEquals(saved, vm.ready.savedAt)
    }

    @Test fun aFailedMessageCanBeDiscarded() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { sendResult = { refused } }
        val vm = viewModel(repository)
        runCurrent()
        vm.sendPhoto(byteArrayOf(7))
        runCurrent()
        val failed = vm.ready.messages.single()

        vm.discard(failed.clientMessageId)
        runCurrent()

        assertTrue(vm.ready.messages.isEmpty())
        assertTrue(tmp.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun sendLocationShowsPendingThenTheStoredLocationMessage() = runTest(dispatcher) {
        val response = CompletableDeferred<ApiResult<MessageResponse>>()
        val succeed = FakeChatRepository().sendResult
        val repository = FakeChatRepository().apply { sendResult = { response.await() } }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("draft stays")

        vm.sendLocation(12.5, 100.25, 15.0, capturedAt)
        runCurrent()
        val pending = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Pending, pending.status)
        assertEquals(ChatContent.Location(snapshot), pending.content)
        assertEquals(listOf(FakeChatRepository.Sent(CONVERSATION, pending.clientMessageId, null, snapshot)), repository.sent)

        response.complete(succeed(repository.sent.single()))
        runCurrent()
        val stored = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Sent, stored.status)
        assertEquals("server-${pending.clientMessageId}", stored.serverId)
        assertEquals(ChatContent.Location(snapshot), stored.content)
        assertEquals("draft stays", vm.draft.value)
    }

    @Test fun failedLocationIsRetriedWithTheSameClientMessageIdAndSnapshot() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val succeed = repository.sendResult
        repository.sendResult = { refused }
        val vm = viewModel(repository)
        runCurrent()
        vm.sendLocation(12.5, 100.25, 15.0, capturedAt)
        runCurrent()
        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)

        repository.sendResult = succeed
        vm.retry(failed.clientMessageId)
        runCurrent()

        assertEquals(2, repository.sent.size)
        assertEquals(1, repository.sent.distinct().size)
        assertEquals(snapshot, repository.sent.last().location)
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.single().status)
    }

    @Test fun sendPhotoUploadsThenSendsAPhotoMessageWithTheMediaId() = runTest(dispatcher) {
        val upload = CompletableDeferred<ApiResult<String>>()
        val repository = FakeChatRepository().apply { uploadResult = { upload.await() } }
        val vm = viewModel(repository)
        runCurrent()
        val jpeg = byteArrayOf(1, 2, 3)

        vm.sendPhoto(jpeg)
        runCurrent()
        val pending = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Pending, pending.status)
        assertEquals(ChatContent.Photo(null), pending.content)

        upload.complete(ApiResult.Success("media-1"))
        runCurrent()
        assertEquals(listOf(jpeg.toList()), repository.uploads.map { it.toList() })
        val sent = repository.sent.single()
        assertEquals("media-1", sent.mediaId)
        val stored = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Sent, stored.status)
        assertEquals(ChatContent.Photo("media-1"), stored.content)
        assertEquals(sent.clientMessageId, stored.clientMessageId)
        // The queued JPEG is deleted once the message is stored.
        assertTrue(tmp.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun failedUploadIsRetriedWithTheSameClientMessageId() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { uploadResult = { refused } }
        val vm = viewModel(repository)
        runCurrent()
        vm.sendPhoto(byteArrayOf(7))
        runCurrent()
        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)
        assertTrue(repository.sent.isEmpty())

        repository.uploadResult = { n -> ApiResult.Success("media-$n") }
        vm.retry(failed.clientMessageId)
        runCurrent()

        assertEquals(2, repository.uploads.size)
        assertEquals(listOf(failed.clientMessageId), repository.sent.map { it.clientMessageId })
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.single().status)
    }

    @Test fun failedPhotoSendIsRetriedWithoutUploadingAgain() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val succeed = repository.sendResult
        repository.sendResult = { refused }
        val vm = viewModel(repository)
        runCurrent()
        vm.sendPhoto(byteArrayOf(7))
        runCurrent()
        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)
        assertEquals(ChatContent.Photo("media-1"), failed.content)

        repository.sendResult = succeed
        vm.retry(failed.clientMessageId)
        runCurrent()

        assertEquals(1, repository.uploads.size)
        assertEquals(listOf("media-1", "media-1"), repository.sent.map { it.mediaId })
        assertEquals(1, repository.sent.distinct().size)
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.single().status)
    }

    @Test fun anEmptyOrOversizePhotoIsNotSent() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        runCurrent()
        vm.sendPhoto(ByteArray(0))
        vm.sendPhoto(ByteArray(ChatThreadViewModel.MAX_PHOTO_BYTES + 1))
        runCurrent()
        assertTrue(vm.ready.messages.isEmpty())
        assertTrue(repository.uploads.isEmpty())
    }

    @Test fun photosAreFetchedOnceAndAFailedFetchCanBeRetried() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { photoResult = { ApiResult.Failure(ApiError.Network) } }
        val vm = viewModel(repository)
        runCurrent()

        vm.photos.test {
            assertEquals(emptyMap<String, PhotoLoad>(), awaitItem())
            vm.loadPhoto("media-9")
            assertEquals(PhotoLoad.Loading, awaitItem()["media-9"])
            runCurrent()
            assertEquals(PhotoLoad.Failed, awaitItem()["media-9"])

            repository.photoResult = { ApiResult.Success(byteArrayOf(4, 2)) }
            vm.loadPhoto("media-9")
            assertEquals(PhotoLoad.Loading, awaitItem()["media-9"])
            runCurrent()
            val loaded = awaitItem()["media-9"] as PhotoLoad.Loaded
            assertEquals(listOf<Byte>(4, 2), loaded.bytes.toList())

            vm.loadPhoto("media-9")
            runCurrent()
            expectNoEvents()
        }
        assertEquals(listOf("media-9", "media-9"), repository.photoFetches)
    }

    @Test fun locationOutsideTheContractRangesIsNotSent() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        runCurrent()
        vm.sendLocation(90.1, 0.0, 5.0, capturedAt)
        vm.sendLocation(0.0, -180.5, 5.0, capturedAt)
        vm.sendLocation(0.0, 0.0, -1.0, capturedAt)
        vm.sendLocation(Double.NaN, 0.0, 5.0, capturedAt)
        vm.sendLocation(0.0, 0.0, Double.POSITIVE_INFINITY, capturedAt)
        runCurrent()
        assertTrue(vm.ready.messages.isEmpty())
        assertTrue(repository.sent.isEmpty())

        vm.sendLocation(-90.0, 180.0, 0.0, capturedAt)
        runCurrent()
        assertEquals(1, repository.sent.size)
    }

    private val capturedAt = Instant.parse("2026-12-01T08:59:00Z")
    private val snapshot = ChatLocation(12.5, 100.25, 15.0, capturedAt)

    @Test fun loadOlderFollowsTheCursorAndStopsAtTheEnd() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("c", "2026-12-01T10:00:03Z"), next = "cursor-1")
            pages["cursor-1"] = page(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"))
        }
        val vm = viewModel(repository)
        runCurrent()
        vm.loadOlder()
        assertEquals(true, vm.ready.loadingOlder)
        vm.loadOlder()
        runCurrent()

        assertEquals(listOf(null, "cursor-1"), repository.cursors)
        assertEquals(listOf("a", "b", "c"), vm.ready.messages.map { it.serverId })
        assertNull(vm.ready.olderCursor)
        vm.loadOlder()
        runCurrent()
        assertEquals(2, repository.cursors.size)
    }

    @Test fun failedOlderPageKeepsTheCursorForRetry() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(next = "cursor-1")
            pages["cursor-1"] = { ApiResult.Failure(ApiError.Network) }
        }
        val vm = viewModel(repository)
        runCurrent()
        vm.loadOlder()
        runCurrent()
        assertEquals(true, vm.ready.olderFailed)
        assertEquals("cursor-1", vm.ready.olderCursor)
    }

    private fun changes(
        vararg items: MessageResponse,
        gone: List<String> = emptyList(),
        next: String,
        more: Boolean = false,
    ): suspend () -> ApiResult<MessageChangesResponse> = {
        ApiResult.Success(MessageChangesResponse(items.toList(), gone.map { SyncTombstone(it, "2026-12-01T11:00:00Z") }, next, more))
    }

    /** Opens the thread on [history], follows realtime, and runs the first sync (a snapshot) up to cursor "s1". */
    private fun TestScope.syncedThread(
        repository: FakeChatRepository,
        vararg snapshot: MessageResponse,
    ): ChatThreadViewModel {
        repository.changes[null] = changes(*snapshot, next = "s1")
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        realtime.hint(messageHint(CONVERSATION, "sync"))
        runCurrent()
        return vm
    }

    @Test fun cachedMessagesShowFirstThenTheNewestPageIsMergedIn() = runTest(dispatcher) {
        val newest = CompletableDeferred<ApiResult<MessagePageResponse>>()
        val repository = FakeChatRepository().apply {
            cachedById["a"] = message("a", "2026-12-01T10:00:01Z")
            pages[null] = { newest.await() }
        }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(ChatThreadUiState.Loading, awaitItem())
            val cached = awaitItem() as ChatThreadUiState.Ready
            assertEquals(listOf("a"), cached.messages.map { it.serverId })
            assertNull(cached.olderCursor)

            newest.complete(ApiResult.Success(MessagePageResponse(listOf(message("b", "2026-12-01T10:00:02Z")), "old-1")))
            val fresh = awaitItem() as ChatThreadUiState.Ready
            assertEquals(listOf("a", "b"), fresh.messages.map { it.serverId })
            assertEquals("old-1", fresh.olderCursor)
        }
    }

    @Test fun offlineWithCachedMessagesShowsThemInsteadOfAnError() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            cachedById["a"] = message("a", "2026-12-01T10:00:01Z")
            pages[null] = { ApiResult.Failure(ApiError.Network) }
        }
        val vm = viewModel(repository)
        runCurrent()
        assertEquals(listOf("a"), vm.ready.messages.map { it.serverId })
    }

    @Test fun catchUpStartsFromTheCursorSavedByAnEarlierVisit() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            savedCursor = "saved"
            changes["saved"] = changes(message("b", "2026-12-01T10:00:02Z"), gone = listOf("a"), next = "s2")
        }
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        realtime.hint(messageHint(CONVERSATION, "b"))
        runCurrent()

        assertEquals(listOf<String?>("saved"), repository.sinces)
        assertEquals("s2", repository.savedCursor)
        assertEquals(listOf("b"), repository.cachedById.keys.toList())
    }

    @Test fun aSnapshotReplacesTheCachedRowsAndSavesItsCursor() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"))
            changes[null] = changes(message("a", "2026-12-01T10:00:01Z"), next = "s1")
        }
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        repository.cachedById["b"] = message("b", "2026-12-01T10:00:02Z")
        realtime.hint(messageHint(CONVERSATION, "c"))
        runCurrent()

        assertEquals(listOf("a"), repository.cachedById.keys.toList())
        assertEquals("s1", repository.savedCursor)
    }

    @Test fun firstCatchUpTakesASnapshotThatReplacesTheTimeline() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"), next = "old-1")
            // "b" was deleted after the page was read: a snapshot only lists live messages.
            changes[null] = changes(message("a", "2026-12-01T10:00:01Z"), message("c", "2026-12-01T10:00:03Z"), next = "s1", more = true)
            changes["s1"] = changes(message("d", "2026-12-01T10:00:04Z"), next = "s2")
        }
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        realtime.hint(messageHint(CONVERSATION, "d"))
        runCurrent()

        assertEquals(listOf(null, "s1"), repository.sinces)
        assertEquals(listOf("a", "c", "d"), vm.ready.messages.map { it.serverId })
        // The snapshot holds every message, so there is nothing older to load.
        assertNull(vm.ready.olderCursor)
    }

    @Test fun laterCatchUpsApplyChangesAndTombstonesFromTheStoredCursor() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = syncedThread(repository, message("a", "2026-12-01T10:00:01Z"), message("b", "2026-12-01T10:00:02Z"))
        repository.changes["s1"] = changes(message("c", "2026-12-01T10:00:03Z"), gone = listOf("a", "unknown"), next = "s2", more = true)
        repository.changes["s2"] = changes(message("d", "2026-12-01T10:00:04Z"), next = "s3")
        repository.changes["s3"] = changes(message("e", "2026-12-01T10:00:05Z"), next = "s4")

        vm.state.test {
            skipItems(1)
            realtime.hint(messageHint(CONVERSATION, "c"))
            runCurrent()
            // One state per page: the cursor loop applies each page as it arrives.
            assertEquals(listOf("b", "c"), (awaitItem() as ChatThreadUiState.Ready).messages.map { it.serverId })
            assertEquals(listOf("b", "c", "d"), (awaitItem() as ChatThreadUiState.Ready).messages.map { it.serverId })
            realtime.hint(messageHint(CONVERSATION, "e"))
            runCurrent()
            assertEquals(listOf("b", "c", "d", "e"), (awaitItem() as ChatThreadUiState.Ready).messages.map { it.serverId })
        }
        assertEquals(listOf(null, "s1", "s2", "s3"), repository.sinces)
    }

    @Test fun invalidCursorIsDroppedAndTheFirstPageReloaded() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = syncedThread(repository, message("a", "2026-12-01T10:00:01Z"))
        repository.changes["s1"] = { ApiResult.Failure(ApiError.Unexpected(400, "SYNC_CURSOR_INVALID")) }
        repository.pages[null] = page(message("x", "2026-12-01T10:00:09Z"), next = "old-9")

        realtime.hint(messageHint(CONVERSATION, "x"))
        runCurrent()
        assertEquals(listOf(null, null), repository.cursors)
        assertEquals(listOf("x"), vm.ready.messages.map { it.serverId })
        assertEquals("old-9", vm.ready.olderCursor)

        // The next catch-up starts over with a snapshot.
        repository.changes[null] = changes(message("x", "2026-12-01T10:00:09Z"), message("y", "2026-12-01T10:00:10Z"), next = "t1")
        realtime.hint(messageHint(CONVERSATION, "y"))
        runCurrent()
        assertEquals(listOf(null, "s1", null), repository.sinces)
        assertEquals(listOf("x", "y"), vm.ready.messages.map { it.serverId })
    }

    @Test fun failedCatchUpKeepsTheCursorForTheNextTry() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = syncedThread(repository, message("a", "2026-12-01T10:00:01Z"))
        repository.changes["s1"] = { ApiResult.Failure(ApiError.Network) }
        realtime.hint(messageHint(CONVERSATION, "b"))
        runCurrent()
        assertEquals(listOf("a"), vm.ready.messages.map { it.serverId })

        repository.changes["s1"] = changes(message("b", "2026-12-01T10:00:02Z"), next = "s2")
        vm.refresh()
        runCurrent()
        assertEquals(listOf(null, "s1", "s1"), repository.sinces)
        assertEquals(listOf("a", "b"), vm.ready.messages.map { it.serverId })
    }

    @Test fun catchUpKeepsLocalPendingMessages() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { sendResult = { CompletableDeferred<ApiResult<MessageResponse>>().await() } }
        val vm = syncedThread(repository, message("a", "2026-12-01T10:00:01Z"))
        vm.updateDraft("on my way")
        vm.send()
        repository.changes["s1"] = changes(message("b", "2026-12-01T10:00:02Z"), gone = listOf("a"), next = "s2")
        realtime.hint(messageHint(CONVERSATION, "b"))
        runCurrent()
        assertEquals(listOf("b", null), vm.ready.messages.map { it.serverId })
        assertEquals(DeliveryStatus.Pending, vm.ready.messages.last().status)
    }

    @Test fun ownMessageConfirmedWhileTheFirstSnapshotIsInFlightNeverDisappears() = runTest(dispatcher) {
        val sendResponse = CompletableDeferred<ApiResult<MessageResponse>>()
        val snapshotResponse = CompletableDeferred<ApiResult<MessageChangesResponse>>()
        val repository = FakeChatRepository().apply {
            // "b" is deleted on the server before the snapshot: it must go, the own message must stay.
            pages[null] = page(message("b", "2026-12-01T10:00:02Z"), message("a", "2026-12-01T10:00:01Z"))
            sendResult = { sendResponse.await() }
            changes[null] = { snapshotResponse.await() }
        }
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()

        vm.state.test {
            skipItems(1)
            vm.updateDraft("on my way")
            vm.send()
            val own = (awaitItem() as ChatThreadUiState.Ready).messages.last().clientMessageId
            realtime.hint(messageHint(CONVERSATION, "other"))
            runCurrent()
            assertEquals(listOf<String?>(null), repository.sinces)

            sendResponse.complete(ApiResult.Success(message("mine", "2026-12-01T10:00:05Z", ME, own, "on my way")))
            runCurrent()
            snapshotResponse.complete(changes(message("a", "2026-12-01T10:00:01Z"), next = "s1")())
            runCurrent()

            val states = cancelAndConsumeRemainingEvents()
                .filterIsInstance<app.cash.turbine.Event.Item<ChatThreadUiState>>()
                .map { it.value as ChatThreadUiState.Ready }
            assertTrue(states.isNotEmpty())
            states.forEach { state -> assertTrue(state.messages.any { it.clientMessageId == own }) }
            assertEquals(listOf("a", "mine"), states.last().messages.map { it.serverId })
        }
        assertEquals(listOf("a", "mine"), vm.ready.messages.map { it.serverId })
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.last().status)
    }

    @Test fun hintForAShownMessageFetchesNothing() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = syncedThread(repository, message("a", "2026-12-01T10:00:01Z"))
        realtime.hint(messageHint(CONVERSATION, "a"))
        runCurrent()
        assertEquals(listOf<String?>(null), repository.sinces)
        assertEquals(listOf("a"), vm.ready.messages.map { it.serverId })
    }

    @Test fun messageHintForAnotherConversationFetchesNothing() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        realtime.hint(messageHint("other-conversation", "x"))
        runCurrent()
        assertEquals(emptyList<String?>(), repository.sinces)
    }

    @Test fun refetchEverythingCatchesUpAndRetriesAFailedLoad() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply { me = ApiResult.Failure(ApiError.Network) }
        val vm = viewModel(repository)
        backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        assertEquals(ChatThreadUiState.Failed(ApiError.Network), vm.state.value)
        repository.me = ApiResult.Success(ME)
        repository.pages[null] = page(message("a", "2026-12-01T10:00:01Z"))
        realtime.ready()
        runCurrent()
        assertEquals(listOf("a"), vm.ready.messages.map { it.serverId })
        repository.changes[null] = changes(message("a", "2026-12-01T10:00:01Z"), message("b", "2026-12-01T10:00:02Z"), next = "s1")
        realtime.ready()
        runCurrent()
        assertEquals(listOf("a", "b"), vm.ready.messages.map { it.serverId })
    }

    @Test fun stopsListeningWhenTheScreenStopsCollecting() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        val following = backgroundScope.launch { vm.followRealtime() }
        runCurrent()
        following.cancel()
        runCurrent()
        assertFalse(realtime.hasSubscribers)
        realtime.hint(messageHint(CONVERSATION, "x"))
        runCurrent()
        assertEquals(emptyList<String?>(), repository.sinces)
    }

    @Test fun groupChatLabelsTheFirstBubbleOfEachRunFromAnotherMember() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            groupNames = { ApiResult.Success(mapOf(ME to "Me", "anh" to "Anh", "bao" to "Bảo")) }
            pages[null] = page(
                message("e", "2026-12-01T10:00:05Z", senderId = "anh"),
                message("d", "2026-12-01T10:00:04Z", senderId = ME),
                message("c", "2026-12-01T10:00:03Z", senderId = "bao"),
                message("b", "2026-12-01T10:00:02Z", senderId = "anh"),
                message("a", "2026-12-01T10:00:01Z", senderId = "anh"),
            )
        }
        val vm = viewModel(repository)
        vm.state.test {
            assertEquals(ChatThreadUiState.Loading, awaitItem())
            assertNull((awaitItem() as ChatThreadUiState.Ready).senderNames)
            val named = awaitItem() as ChatThreadUiState.Ready
            assertEquals(listOf("Anh", null, "Bảo", null, "Anh"), named.senderLabels)
        }
        assertEquals(listOf(false), repository.nameLoads)
    }

    @Test fun directChatShowsNoSenderLabels() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("a", "2026-12-01T10:00:01Z", senderId = "anh"))
        }
        val vm = viewModel(repository)
        runCurrent()
        assertEquals(listOf<String?>(null), vm.ready.senderLabels)
    }

    @Test fun anUnknownSenderRefetchesTheMembersOnceThenIsAFormerMember() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            // "chi" joined after the cached list was read.
            groupNames = { refresh -> ApiResult.Success(if (refresh) mapOf("anh" to "Anh", "chi" to "Chi") else mapOf("anh" to "Anh")) }
            pages[null] = page(message("a", "2026-12-01T10:00:01Z", senderId = "anh"))
        }
        val vm = syncedThread(
            repository,
            message("a", "2026-12-01T10:00:01Z", senderId = "anh"),
            message("b", "2026-12-01T10:00:02Z", senderId = "chi"),
        )
        assertEquals(listOf(false, true), repository.nameLoads)
        assertEquals(listOf("Anh", "Chi"), vm.ready.senderLabels)

        repository.changes["s1"] = changes(message("c", "2026-12-01T10:00:03Z", senderId = "gone"), next = "s2")
        realtime.hint(messageHint(CONVERSATION, "c"))
        runCurrent()
        assertEquals(listOf(false, true), repository.nameLoads)
        assertEquals(listOf("Anh", "Chi", ChatTimeline.FORMER_MEMBER), vm.ready.senderLabels)
    }

    // F21 drafts (W3-H2)

    @Test fun aDraftIsRestoredAfterTheAppIsKilled() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val first = viewModel(repository)
        runCurrent()
        first.updateDraft("half written")
        runCurrent()

        // A killed process loses the SavedStateHandle; only the drafts table is left.
        val reopened = viewModel(repository)
        reopened.draft.test {
            assertEquals("", awaitItem())
            assertEquals("half written", awaitItem())
        }
    }

    @Test fun sendingClearsTheSavedDraft() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("on my way")
        runCurrent()
        assertEquals("on my way", draftRows.rows["message:$CONVERSATION"])

        vm.send()
        runCurrent()
        assertNull(draftRows.rows["message:$CONVERSATION"])
        assertEquals("", viewModel(repository).also { runCurrent() }.draft.value)
    }

    @Test fun eachConversationKeepsItsOwnDraft() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val a = viewModel(repository)
        runCurrent()
        a.updateDraft("for A")
        runCurrent()

        val b = viewModel(repository, conversationId = "other-conversation")
        runCurrent()
        assertEquals("", b.draft.value)
        b.updateDraft("for B")
        runCurrent()
        assertEquals(mapOf("message:$CONVERSATION" to "for A", "message:other-conversation" to "for B"), draftRows.rows)
    }

    @Test fun textTypedBeforeTheDraftLoadsIsNotOverwritten() = runTest(dispatcher) {
        draftRows.rows["message:$CONVERSATION"] = "old draft"
        val vm = viewModel(FakeChatRepository())
        vm.updateDraft("typed now")
        runCurrent()
        assertEquals("typed now", vm.draft.value)
        assertEquals("typed now", draftRows.rows["message:$CONVERSATION"])
    }
}
