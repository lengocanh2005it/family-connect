package com.familyconnect.app.ui.chat.thread

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.MessageResponse
import com.familyconnect.app.testing.CONVERSATION
import com.familyconnect.app.testing.FakeChatRepository
import com.familyconnect.app.testing.ME
import com.familyconnect.app.testing.message
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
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

    private fun viewModel(repository: FakeChatRepository) =
        ChatThreadViewModel(SavedStateHandle(mapOf(ChatThreadViewModel.CONVERSATION_ID to CONVERSATION)), repository)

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
        assertEquals("Mom", ChatThreadViewModel(titled, repository).title)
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
        assertEquals("Dinner at 7?", pending.body)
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

    @Test fun retryResendsTheSameClientMessageId() = runTest(dispatcher) {
        val repository = FakeChatRepository()
        val succeed = repository.sendResult
        repository.sendResult = { ApiResult.Failure(ApiError.Network) }
        val vm = viewModel(repository)
        runCurrent()
        vm.updateDraft("hello")
        vm.send()
        runCurrent()
        val failed = vm.ready.messages.single()
        assertEquals(DeliveryStatus.Failed, failed.status)

        repository.sendResult = succeed
        vm.retry(failed.clientMessageId)
        assertEquals(DeliveryStatus.Pending, vm.ready.messages.single().status)
        runCurrent()

        assertEquals(listOf(failed.clientMessageId, failed.clientMessageId), repository.sent.map { it.clientMessageId })
        assertEquals(DeliveryStatus.Sent, vm.ready.messages.single().status)
    }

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

    @Test fun refreshMergesNewerMessagesWithoutDuplicatesOrLosingTheCursor() = runTest(dispatcher) {
        val repository = FakeChatRepository().apply {
            pages[null] = page(message("b", "2026-12-01T10:00:02Z"), next = "cursor-1")
        }
        val vm = viewModel(repository)
        runCurrent()
        repository.pages[null] = page(message("c", "2026-12-01T10:00:03Z"), message("b", "2026-12-01T10:00:02Z"), next = "cursor-x")
        vm.refresh()
        runCurrent()
        assertEquals(listOf("b", "c"), vm.ready.messages.map { it.serverId })
        assertEquals("cursor-1", vm.ready.olderCursor)
    }
}
