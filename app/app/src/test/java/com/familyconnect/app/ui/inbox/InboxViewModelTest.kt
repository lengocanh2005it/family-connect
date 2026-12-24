package com.familyconnect.app.ui.inbox

import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.notifications.NotificationDto
import com.familyconnect.app.api.notifications.NotificationPageDto
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.realtime.FakeRealtimeHints
import com.familyconnect.app.core.realtime.HINT_DEBOUNCE_MS
import com.familyconnect.app.core.realtime.RealtimeEvent
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal fun notification(
    id: String,
    type: String = "COMMENT_ADDED",
    at: String = "2026-12-08T08:00:00.000Z",
    actor: String? = "Ngọc Anh",
    count: Int = 1,
    readAt: String? = null,
    entityId: String = "entity-$id",
    parentId: String? = "moment-$id",
) = NotificationDto(
    id = id,
    familyId = "family-1",
    type = type,
    entityType = "COMMENT",
    entityId = entityId,
    parentId = parentId,
    actorId = actor?.let { "user-$it" },
    actorDisplayName = actor,
    count = count,
    latestAt = at,
    readAt = readAt,
    createdAt = at,
)

@OptIn(ExperimentalCoroutinesApi::class)
class InboxViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = FakeNotificationsRepository()
    private val hints = FakeRealtimeHints()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun InboxViewModel.content() = state.value as InboxUiState.Content

    @Test
    fun showsTheNewestPageWithATitlePerEventType() = runTest(dispatcher) {
        repo.firstPage(
            notification("g", type = "GROUP_MESSAGES", count = 5, actor = "Văn Bảo"),
            notification("c", type = "COMMENT_ADDED", readAt = "2026-12-08T09:00:00.000Z"),
            notification("m", type = "MEMBER_JOINED", actor = "Tuấn Anh"),
            notification("k", type = "CHECKIN_CREATED", actor = "Huy"),
            notification("d", type = "DM_RECEIVED", actor = null),
        )
        val vm = InboxViewModel(repo, hints)

        vm.state.test {
            assertEquals(InboxUiState.Loading, awaitItem())
            val content = awaitItem() as InboxUiState.Content
            assertEquals(
                listOf(
                    UiText.plural(R.plurals.inbox_new_family_messages, 5, 5),
                    UiText(R.string.inbox_commented_on_moment, "Ngọc Anh"),
                    UiText(R.string.inbox_joined_family, "Tuấn Anh"),
                    UiText(R.string.inbox_checked_in, "Huy"),
                    UiText(R.string.inbox_sent_message, UiText(R.string.inbox_former_member)),
                ),
                content.items.map { it.title },
            )
            assertEquals(listOf(UiText(R.string.inbox_latest_from, "Văn Bảo"), null, null, null, null), content.items.map { it.detail })
            assertEquals(listOf(true, false, true, true, true), content.items.map { it.unread })
            assertEquals(false, content.canLoadMore)
        }
    }

    @Test
    fun anEmptyInboxIsEmpty() = runTest(dispatcher) {
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        assertEquals(InboxUiState.Empty, vm.state.value)
    }

    @Test
    fun aFailedLoadShowsAnErrorAndRetryRecovers() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Failure(ApiError.Network)
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        assertEquals(
            InboxUiState.Error(UiText(R.string.chat_error_network)),
            vm.state.value,
        )

        repo.firstPage(notification("a"))
        vm.state.test {
            awaitItem()
            vm.retry()
            assertEquals(InboxUiState.Loading, awaitItem())
            assertEquals(listOf("a"), (awaitItem() as InboxUiState.Content).items.map { it.id })
        }
    }

    @Test
    fun validationErrorsUseTheAppMessageInsteadOfServerText() = runTest(dispatcher) {
        repo.pages[null] = ApiResult.Failure(ApiError.Validation("private server detail"))
        val vm = InboxViewModel(repo, hints)

        advanceUntilIdle()

        assertEquals(InboxUiState.Error(UiText(R.string.chat_error_general)), vm.state.value)
    }

    @Test
    fun refreshDuringTheFirstLoadDoesNotRestartIt() = runTest(dispatcher) {
        repo.firstPage(notification("a"))
        val vm = InboxViewModel(repo, hints)
        vm.state.test {
            assertEquals(InboxUiState.Loading, awaitItem())
            vm.refresh()
            assertEquals(listOf("a"), (awaitItem() as InboxUiState.Content).items.map { it.id })
            expectNoEvents()
        }
        assertEquals(1, repo.listCalls)
    }

    @Test
    fun loadMoreAppendsTheNextPageWithoutDuplicates() = runTest(dispatcher) {
        repo.firstPage(notification("b", at = "2026-12-08T08:00:02.000Z"), notification("a", at = "2026-12-08T08:00:01.000Z"), next = "p2")
        repo.pages["p2"] = ApiResult.Success(
            NotificationPageDto(listOf(notification("a", at = "2026-12-08T08:00:01.000Z"), notification("z", at = "2026-12-07T08:00:00.000Z")), null),
        )
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        assertTrue(vm.content().canLoadMore)

        vm.loadMore()
        advanceUntilIdle()

        assertEquals(listOf("b", "a", "z"), vm.content().items.map { it.id })
        assertFalse(vm.content().canLoadMore)
    }

    @Test
    fun refreshMovesAnUpdatedGroupRowToTheTopAndKeepsOlderRows() = runTest(dispatcher) {
        repo.firstPage(
            notification("other", at = "2026-12-08T08:00:02.000Z"),
            notification("group", type = "GROUP_MESSAGES", count = 2, at = "2026-12-08T08:00:01.000Z"),
            next = "p2",
        )
        repo.pages["p2"] = ApiResult.Success(NotificationPageDto(listOf(notification("old", at = "2026-12-01T08:00:00.000Z")), null))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()

        repo.firstPage(
            notification("group", type = "GROUP_MESSAGES", count = 3, at = "2026-12-08T08:00:09.000Z"),
            notification("other", at = "2026-12-08T08:00:02.000Z"),
            next = "p2-new",
        )
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("group", "other", "old"), vm.content().items.map { it.id })
        assertEquals(UiText.plural(R.plurals.inbox_new_family_messages, 3, 3), vm.content().items.first().title)
        assertFalse("the older pages are already loaded to the end", vm.content().canLoadMore)
    }

    @Test
    fun openingARowMarksItReadAndOpensItsTarget() = runTest(dispatcher) {
        repo.firstPage(notification("c", type = "COMMENT_ADDED", entityId = "comment-1", parentId = "moment-1"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.openEvents.test {
            vm.open("c")
            assertEquals(InboxTarget.Moment(momentId = "moment-1", familyId = "family-1"), awaitItem())
        }
        assertEquals(listOf("c"), repo.reads)
        assertEquals(listOf(false), vm.content().items.map { it.unread })
    }

    @Test
    fun everyHelpRequestIsItsOwnMarkedRowAndOpensTheFamilyChat() = runTest(dispatcher) {
        repo.firstPage(
            notification("h2", type = "HELP_REQUESTED", actor = "Huy", entityId = "message-2", parentId = "conversation-1", at = "2026-12-08T08:00:03.000Z"),
            notification("g", type = "GROUP_MESSAGES", count = 4, at = "2026-12-08T08:00:02.000Z"),
            notification("h1", type = "HELP_REQUESTED", actor = null, entityId = "message-1", parentId = "conversation-1", at = "2026-12-08T08:00:01.000Z"),
        )
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        val items = vm.content().items
        assertEquals(
            listOf(
                UiText(R.string.inbox_asked_for_help, "Huy"),
                UiText.plural(R.plurals.inbox_new_family_messages, 4, 4),
                UiText(R.string.inbox_asked_for_help, UiText(R.string.inbox_former_member)),
            ),
            items.map { it.title },
        )
        assertEquals(
            listOf(UiText(R.string.inbox_in_family_chat), UiText(R.string.inbox_latest_from, "Ngọc Anh"), UiText(R.string.inbox_in_family_chat)),
            items.map { it.detail },
        )
        assertEquals(listOf(true, false, true), items.map { it.isHelp })
        vm.openEvents.test {
            vm.open("h2")
            assertEquals(InboxTarget.GroupChat("family-1"), awaitItem())
        }
        assertEquals(listOf("h2"), repo.reads)
    }

    @Test
    fun eachEventTypeOpensTheScreenThatShowsIt() = runTest(dispatcher) {
        repo.firstPage(
            notification("m", type = "MEMBER_JOINED", entityId = "user-x", parentId = null),
            notification("g", type = "GROUP_MESSAGES", entityId = "conversation-1", parentId = null),
            notification("d", type = "DM_RECEIVED", entityId = "message-1", parentId = "conversation-2"),
            notification("k", type = "CHECKIN_CREATED", entityId = "checkin-1", parentId = null),
        )
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.openEvents.test {
            vm.open("m")
            assertEquals(InboxTarget.FamilyMembers("family-1"), awaitItem())
            vm.open("g")
            assertEquals(InboxTarget.GroupChat("family-1"), awaitItem())
            vm.open("d")
            assertEquals(InboxTarget.DirectChat("family-1", peerUserId = "user-Ngọc Anh", peerName = "Ngọc Anh"), awaitItem())
            vm.open("k")
            assertEquals(InboxTarget.CheckIns("family-1"), awaitItem())
        }
    }

    @Test
    fun aDirectMessageFromADeletedProfileIsReadAndSaysNoLongerAvailable() = runTest(dispatcher) {
        repo.firstPage(notification("d", type = "DM_RECEIVED", actor = null, parentId = "conversation-2"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.notices.test {
            vm.open("d")
            assertEquals(UiText(R.string.inbox_no_longer_available), awaitItem().text)
        }
        assertEquals(listOf("d"), repo.reads)
        assertFalse(vm.content().items.single().unread)
        vm.openEvents.test { expectNoEvents() }
    }

    @Test
    fun aDeletedTargetIsRemovedWithAMessageAndNothingOpens() = runTest(dispatcher) {
        repo.firstPage(notification("gone"), notification("kept", at = "2026-12-07T08:00:00.000Z"))
        repo.readResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.notices.test {
            vm.open("gone")
            assertEquals(UiText(R.string.inbox_no_longer_available), awaitItem().text)
        }
        vm.openEvents.test { expectNoEvents() }
        assertEquals(listOf("kept"), vm.content().items.map { it.id })
    }

    @Test
    fun anUnreachableServerStillOpensTheTargetAndKeepsTheRowUnread() = runTest(dispatcher) {
        repo.firstPage(notification("g", type = "GROUP_MESSAGES"))
        repo.readResult = ApiResult.Failure(ApiError.Network)
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.openEvents.test {
            vm.open("g")
            assertEquals(InboxTarget.GroupChat("family-1"), awaitItem())
        }
        assertEquals(listOf(true), vm.content().items.map { it.unread })
    }

    @Test
    fun aSecondTapWhileOpeningIsIgnored() = runTest(dispatcher) {
        repo.firstPage(notification("c"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.openEvents.test {
            vm.open("c")
            vm.open("c")
            awaitItem()
            advanceUntilIdle()
            expectNoEvents()
        }
        assertEquals(listOf("c"), repo.reads)
    }

    @Test
    fun anUnknownTypeSaysToUpdateTheApp() = runTest(dispatcher) {
        repo.firstPage(notification("new", type = "SOMETHING_NEW"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.notices.test {
            vm.open("new")
            assertEquals(UiText(R.string.inbox_update_to_open), awaitItem().text)
        }
        assertEquals(UiText(R.string.inbox_new_activity), vm.content().items.single().title)
    }

    @Test
    fun markAllReadClearsEveryUnreadRow() = runTest(dispatcher) {
        repo.firstPage(notification("a"), notification("b", readAt = "2026-12-08T09:00:00.000Z"), notification("c"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        assertTrue(vm.content().hasUnread)

        vm.markAllRead()
        advanceUntilIdle()

        assertEquals(1, repo.readAllCalls)
        assertEquals(listOf(false, false, false), vm.content().items.map { it.unread })
        assertFalse(vm.content().hasUnread)
    }

    @Test
    fun aSecondMarkAllReadWhileOneIsInFlightIsIgnored() = runTest(dispatcher) {
        repo.firstPage(notification("a"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.markAllRead()
        vm.markAllRead()
        advanceUntilIdle()

        assertEquals(1, repo.readAllCalls)
    }

    @Test
    fun aFailedMarkAllReadKeepsTheRowsUnreadAndOffersRetry() = runTest(dispatcher) {
        repo.firstPage(notification("a"))
        repo.readAllResult = ApiResult.Failure(ApiError.Network)
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.notices.test {
            vm.markAllRead()
            val notice = awaitItem()
            assertEquals(UiText(R.string.chat_error_network), notice.text)
            assertEquals(listOf(true), vm.content().items.map { it.unread })

            repo.readAllResult = ApiResult.Success(Unit)
            notice.retry!!.invoke()
            advanceUntilIdle()
        }
        assertEquals(listOf(false), vm.content().items.map { it.unread })
    }

    @Test
    fun refreshDropsRowsTheServerNoLongerLists() = runTest(dispatcher) {
        repo.firstPage(notification("gone", at = "2026-12-08T08:00:02.000Z"), notification("kept", at = "2026-12-08T08:00:01.000Z"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        repo.firstPage(notification("kept", at = "2026-12-08T08:00:01.000Z"))
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("kept"), vm.content().items.map { it.id })
    }

    @Test
    fun refreshAfterPagingDropsStaleRowsInsideTheFirstPageAndKeepsOlderPages() = runTest(dispatcher) {
        repo.firstPage(notification("gone", at = "2026-12-08T08:00:03.000Z"), notification("b", at = "2026-12-08T08:00:02.000Z"), next = "p2")
        repo.pages["p2"] = ApiResult.Success(NotificationPageDto(listOf(notification("old", at = "2026-12-01T08:00:00.000Z")), null))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()

        repo.firstPage(notification("b", at = "2026-12-08T08:00:02.000Z"), next = "p2")
        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("b", "old"), vm.content().items.map { it.id })
    }

    @Test
    fun aRefreshThatStartedBeforeMarkAllReadDoesNotBringBackUnreadRows() = runTest(dispatcher) {
        repo.firstPage(notification("a"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        repo.listGate = gate
        vm.refresh() // holds the unread copy of "a"
        advanceUntilIdle()
        repo.firstPage(notification("a", readAt = "2026-12-08T09:00:00.000Z"))
        vm.markAllRead()
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(false), vm.content().items.map { it.unread })
    }

    @Test
    fun theOlderPageSpinnerSurvivesOpeningARow() = runTest(dispatcher) {
        repo.firstPage(notification("a"), next = "p2")
        repo.pages["p2"] = ApiResult.Success(NotificationPageDto(listOf(notification("z", at = "2026-12-01T08:00:00.000Z")), null))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        repo.listGate = gate
        vm.loadMore()
        vm.open("a")
        advanceUntilIdle()
        assertTrue(vm.content().loadingMore)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.content().loadingMore)
        assertEquals(listOf("a", "z"), vm.content().items.map { it.id })
    }

    @Test
    fun anExpiredSessionShowsAMessageInsteadOfOpening() = runTest(dispatcher) {
        repo.firstPage(notification("a"))
        repo.readResult = ApiResult.Failure(ApiError.Unauthorized)
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.notices.test {
            vm.open("a")
            assertEquals(UiText(R.string.chat_error_session), awaitItem().text)
        }
        vm.openEvents.test { expectNoEvents() }
    }

    @Test
    fun aHintRefetchesTheListInPlaceWithoutASpinner() = runTest(dispatcher) {
        repo.firstPage(notification("g", type = "GROUP_MESSAGES", count = 1))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()

        vm.state.test {
            assertEquals(UiText.plural(R.plurals.inbox_new_family_messages, 1, 1), (awaitItem() as InboxUiState.Content).items.single().title)
            repo.firstPage(notification("g", type = "GROUP_MESSAGES", count = 2))
            hints.events.emit(RealtimeEvent.NotificationCreated("a-hint-id-that-is-not-a-row"))
            advanceTimeBy(HINT_DEBOUNCE_MS + 1)
            assertEquals(UiText.plural(R.plurals.inbox_new_family_messages, 2, 2), (awaitItem() as InboxUiState.Content).items.single().title)

            repo.firstPage(notification("d", type = "DM_RECEIVED"), notification("g", type = "GROUP_MESSAGES", count = 2))
            hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-1"))
            advanceTimeBy(HINT_DEBOUNCE_MS + 1)
            assertEquals(listOf("d", "g"), (awaitItem() as InboxUiState.Content).items.map { it.id })
        }
    }

    @Test
    fun aBurstOfHintsIsOneListRequestAndOtherHintsAreNone() = runTest(dispatcher) {
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        val before = repo.listCalls

        hints.events.emit(RealtimeEvent.MomentCreated("family-1", "moment-1"))
        hints.events.emit(RealtimeEvent.LocationUpdated("family-1", "profile-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS * 3)
        assertEquals(before, repo.listCalls)

        repeat(5) {
            hints.events.emit(RealtimeEvent.MessageCreated("family-1", "conv-1", "m-$it"))
            hints.events.emit(RealtimeEvent.NotificationCreated("n-1"))
            advanceTimeBy(HINT_DEBOUNCE_MS / 10)
        }
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        assertEquals(before + 1, repo.listCalls)
        assertEquals(InboxUiState.Empty, vm.state.value)
    }

    @Test
    fun aHintDuringAListRequestRefetchesOnceThatRequestEnds() = runTest(dispatcher) {
        repo.firstPage(notification("old"))
        val vm = InboxViewModel(repo, hints)
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>().also { repo.listGate = it }
        vm.refresh()
        runCurrent()

        repo.firstPage(notification("new"), notification("old"))
        hints.events.emit(RealtimeEvent.NotificationCreated("n-1"))
        advanceTimeBy(HINT_DEBOUNCE_MS + 1)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("new", "old"), vm.content().items.map { it.id })
    }
}
