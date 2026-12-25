package com.familyconnect.app.core.help

import app.cash.turbine.test
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.ui.home.places.FakePlacesRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.CountingScheduler
import com.familyconnect.app.core.outbox.FakeOutboxDao
import com.familyconnect.app.core.outbox.MomentDelivery
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.SendOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeChat : ChatRepository {
    var online = true
    var conversation: ApiResult<ConversationDto> =
        ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-11T08:00:00Z"))
    var rejection: ApiError? = null
    val posts = mutableListOf<Triple<String, String, LocationSnapshotDto?>>()

    override suspend fun markRead(conversationId: String): ApiResult<Unit> = error("unused")

    override suspend fun myUserId(): ApiResult<String> = error("unused")
    /** True when the group chat was opened before: the real repository then answers from its cache offline. */
    var groupCached = false

    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> =
        if (online || groupCached) conversation else ApiResult.Failure(ApiError.Network)
    override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean): ApiResult<DirectConversationDto> = error("unused")
    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> = error("unused")
    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> =
        error("a help message is never posted as plain text")
    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> = error("unused")

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ): ApiResult<MessageDto> = error("unused")

    override suspend fun sendHelp(
        conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?, session: AccessToken?,
    ): ApiResult<MessageDto> {
        if (!online) return ApiResult.Failure(ApiError.Network)
        rejection?.let { return ApiResult.Failure(it) }
        posts += Triple(clientMessageId, body, location)
        return ApiResult.Success(
            MessageDto("s-$clientMessageId", conversationId, "me", clientMessageId, "HELP", body, "2026-12-11T08:00:00Z", location = location),
        )
    }
}

class HelpMessagesTest {
    private val dao = FakeOutboxDao()
    private val chat = FakeChat()
    private val clock = Clock.fixed(Instant.parse("2026-12-11T08:00:00Z"), ZoneOffset.UTC)
    private val token = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
    private val tokens = object : AccessTokenProvider {
        override fun current() = token
        override suspend fun refresh(expired: AccessToken) = token
    }
    private val moments = object : MomentDelivery {
        override suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken) = false
    }
    private val outbox = RoomMessageOutbox(dao, chat, CountingScheduler(), clock, CachePolicy(clock), tokens, Json, moments, FakePlacesRepository())
    private val help = OutboxHelpMessages(outbox, chat)
    private val here = LocationSnapshotDto(10.5, 106.5, 12.5, "2026-12-11T07:59:00Z")

    @Test
    fun aHelpMessageIsStoredWithItsLocationAndTheStateSaysSo() = runTest {
        val outcome = help.send("family-1", "h-1", "Please call me", here)

        assertTrue(outcome is SendOutcome.Sent)
        assertEquals(listOf(Triple("h-1", "Please call me", here)), chat.posts)
        assertEquals(HelpDelivery.STORED, help.delivery("h-1").first())
    }

    @Test
    fun withoutNetworkTheMessageWaitsAndIsStoredOnceAfterReconnecting() = runTest {
        help.send("family-1", "h-1", "Please call me", null)
        chat.online = false
        help.delivery("h-2").test {
            assertNull(awaitItem())

            assertEquals(SendOutcome.Queued, help.send("family-1", "h-2", "Still here", null))
            assertEquals(HelpDelivery.WAITING, expectMostRecentItem())

            chat.online = true
            assertTrue(outbox.flush())
            assertEquals(HelpDelivery.STORED, expectMostRecentItem())
        }
        assertEquals(listOf("h-1", "h-2"), chat.posts.map { it.first })
    }

    @Test
    fun offlineBeforeTheGroupChatWasEverLoadedTheMessageWaitsAndIsStoredOnceAfterReconnecting() = runTest {
        chat.online = false

        assertEquals(SendOutcome.Queued, help.send("family-1", "h-1", "Please call me", here))
        assertEquals(SendOutcome.Queued, help.send("family-1", "h-1", "Please call me", here))
        assertEquals(HelpDelivery.WAITING, help.delivery("h-1").first())
        assertEquals(1, dao.rows.value.size)

        chat.online = true
        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertEquals(listOf(Triple("h-1", "Please call me", here)), chat.posts)
        assertEquals(HelpDelivery.STORED, help.delivery("h-1").first())
        assertEquals("conv-1", dao.rows.value.getValue("h-1").targetId)
    }

    @Test
    fun offlineWithTheGroupChatAlreadyKnownTheWaitingMessageShowsInThatChat() = runTest {
        chat.online = false
        chat.groupCached = true

        assertEquals(SendOutcome.Queued, help.send("family-1", "h-1", "Please call me", null))

        val pending = outbox.messages("conv-1").first().single()
        assertEquals("Please call me" to true, pending.body to pending.isHelp)
        assertEquals(HelpDelivery.WAITING, help.delivery("h-1").first())
    }

    @Test
    fun aMemberWithoutAccessToTheFamilyIsToldAtOnceAndNothingIsKept() = runTest {
        chat.conversation = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))

        assertEquals(SendOutcome.Rejected(ApiError.Unexpected(404, "NOT_FOUND")), help.send("family-1", "h-1", "Please call me", null))
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(chat.posts.isEmpty())
    }

    @Test
    fun aMemberRemovedWhileTheMessageWaitedHasItDroppedNotPosted() = runTest {
        chat.online = false
        help.send("family-1", "h-1", "Please call me", null)
        chat.online = true
        chat.conversation = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))

        assertTrue(outbox.flush())

        assertTrue(chat.posts.isEmpty())
        assertNull(help.delivery("h-1").first())
    }

    @Test
    fun aDuplicateSendStoresOneMessage() = runTest {
        help.send("family-1", "h-0", "Earlier", null)
        chat.online = false
        help.send("family-1", "h-1", "Please call me", here)
        help.send("family-1", "h-1", "Please call me", here)
        chat.online = true
        outbox.flush()
        help.send("family-1", "h-1", "Please call me", here)

        assertEquals(listOf("h-0", "h-1"), chat.posts.map { it.first })
        assertEquals(2, dao.rows.value.size)
    }

    @Test
    fun retriesThatRunOutLeaveTheMessageFailedAndASendWithTheSameIdStartsAgain() = runTest {
        help.send("family-1", "h-0", "Earlier", null)
        chat.online = false
        help.send("family-1", "h-1", "Please call me", null)
        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }
        assertEquals(HelpDelivery.FAILED, help.delivery("h-1").first())

        chat.online = true
        assertTrue(help.send("family-1", "h-1", "Please call me", null) is SendOutcome.Sent)
        assertEquals(HelpDelivery.STORED, help.delivery("h-1").first())
    }

    @Test
    fun aResendWithOtherTextOrLocationUnderTheSameIdIsRefusedAndTheStoredOneIsKept() = runTest {
        help.send("family-1", "h-0", "Earlier", null)
        chat.online = false
        help.send("family-1", "h-1", "Please call me", null)
        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }
        val stored = dao.rows.value.getValue("h-1")
        chat.online = true

        val otherText = help.send("family-1", "h-1", "Never mind", null)
        val otherLocation = help.send("family-1", "h-1", "Please call me", here)

        assertTrue(otherText is SendOutcome.Rejected && otherText.error is ApiError.Validation)
        assertTrue(otherLocation is SendOutcome.Rejected && otherLocation.error is ApiError.Validation)
        assertEquals(stored, dao.rows.value.getValue("h-1"))
        assertEquals(listOf("h-0"), chat.posts.map { it.first })
        assertEquals(HelpDelivery.FAILED, help.delivery("h-1").first())
    }

    @Test
    fun aMemberWhoLostAccessGetsARejectionAndNothingIsKept() = runTest {
        chat.rejection = ApiError.Unexpected(404, "NOT_FOUND")

        assertEquals(SendOutcome.Rejected(ApiError.Unexpected(404, "NOT_FOUND")), help.send("family-1", "h-1", "Please call me", here))
        assertTrue(dao.rows.value.isEmpty())
        assertNull(help.delivery("h-1").first())
    }

    @Test
    fun aFixWithoutAKnownAccuracyIsNotAttached() {
        val at = Instant.parse("2026-12-11T07:59:00Z")

        assertEquals(here, LocationFix(10.5, 106.5, 12.5f).toHelpSnapshot(at))
        assertNull(LocationFix(10.5, 106.5, null).toHelpSnapshot(at))
    }

    @Test
    fun requestsSurviveReopeningBeforeChatIsKnownAndKeepTheExactRetryPayload() = runTest {
        chat.online = false
        help.send("family-1", "h-1", "Please call me", here)
        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }
        val reopened = OutboxHelpMessages(outbox, chat)
        assertEquals(listOf(HelpRequest("h-1", "Please call me", here, HelpDelivery.FAILED)), reopened.requests("family-1").first())
        chat.online = true
        reopened.send("family-1", "h-1", "Please call me", here)
        assertEquals(HelpDelivery.STORED, reopened.requests("family-1").first().single().delivery)
        assertEquals(listOf(Triple("h-1", "Please call me", here)), chat.posts)
    }

    @Test
    fun requestsExcludeOtherOwnersFamiliesAndUnreadablePayloads() = runTest {
        chat.online = false
        help.send("family-1", "mine", "Please call me", here)
        val row = dao.rows.value.getValue("mine")
        dao.insert(row.copy(idempotencyKey = "other-owner", ownerUserId = "another-profile"))
        dao.insert(row.copy(idempotencyKey = "other-family", familyId = "family-2"))
        dao.insert(row.copy(idempotencyKey = "invalid", payload = "broken"))
        dao.insert(row.copy(idempotencyKey = "text", kind = OutboxEntity.KIND_MESSAGE, payload = "ordinary text"))
        assertEquals(listOf(HelpRequest("mine", "Please call me", here, HelpDelivery.WAITING)), help.requests("family-1").first())
        dao.deleteFamily("family-1")
        assertTrue(help.requests("family-1").first().isEmpty())
    }
}
