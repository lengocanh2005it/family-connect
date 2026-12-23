package com.familyconnect.app.core.arrived

import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.location.PlaceVisibility
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.CountingScheduler
import com.familyconnect.app.core.outbox.FakeOutboxDao
import com.familyconnect.app.core.outbox.MomentDelivery
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.core.outbox.SendOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fake server: the network can be cut for chat and for check-ins separately. */
private class FakeServer : ChatRepository {
    var chatOnline = true
    var checkInOnline = true
    var conversation: ApiResult<ConversationDto> =
        ApiResult.Success(ConversationDto("conv-1", "family-1", "GROUP", "2026-12-11T08:00:00Z"))
    val posts = mutableListOf<Triple<String, String, String>>()
    val checkInRequests = mutableListOf<String>()

    var beforePost: suspend () -> Unit = {}
    var beforeLookup: () -> Unit = {}

    fun checkIn(requestId: String): Boolean {
        if (!checkInOnline) return false
        checkInRequests += requestId
        return true
    }

    override suspend fun myUserId(): ApiResult<String> = error("unused")
    override suspend fun markRead(conversationId: String): ApiResult<Unit> = error("unused")
    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> =
        if (chatOnline) conversation.also { beforeLookup() } else ApiResult.Failure(ApiError.Network)
    override suspend fun directConversation(familyId: String, peerUserId: String): ApiResult<DirectConversationDto> = error("unused")
    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> = error("unused")
    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> = error("unused")

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ): ApiResult<MessageDto> = error("unused")

    override suspend fun sendHelp(
        conversationId: String, clientMessageId: String, body: String,
        location: com.familyconnect.app.api.chat.LocationSnapshotDto?, session: AccessToken?,
    ): ApiResult<MessageDto> = error("an Arrived message is plain text")
    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> {
        if (!chatOnline) return ApiResult.Failure(ApiError.Network)
        beforePost()
        posts += Triple(conversationId, clientMessageId, body)
        return ApiResult.Success(MessageDto("s-$clientMessageId", conversationId, "me", clientMessageId, "TEXT", body, "2026-12-11T08:00:00Z"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ArrivedMessagesTest {
    private val dao = FakeOutboxDao()
    private val server = FakeServer()
    private val scheduler = CountingScheduler()
    private val clock = Clock.fixed(Instant.parse("2026-12-11T08:00:00Z"), ZoneOffset.UTC)
    private var token: AccessToken? = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
    private val tokens = object : AccessTokenProvider {
        override fun current() = token
        override suspend fun refresh(expired: AccessToken) = token
    }
    private val moments = object : MomentDelivery {
        override suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken) = false
    }
    private val outbox = RoomMessageOutbox(dao, server, scheduler, clock, CachePolicy(clock), tokens, Json, moments)
    private val arrived = OutboxArrivedMessages(outbox) { "Arrived at $it" }

    private val commandId = "3f0c2a52-5d0e-4c0b-9d3e-0f1a2b3c4d5e"
    private val messageId = ArrivedCommand.messageId(commandId)
    private val school = place("School", PlaceVisibility.SHARED)
    private val clinic = place("Clinic", PlaceVisibility.PRIVATE)

    private fun place(name: String, visibility: PlaceVisibility) =
        SavedPlace("place-1", "family-1", "me", "2026-12-10T08:00:00Z", name, null, 10.0, 106.0, 100, visibility)

    /** One Arrived tap, the way the caller runs it: both requests carry ids derived from one command id. */
    private suspend fun tapArrived(place: SavedPlace = school): ArrivedMessageOutcome {
        server.checkIn(ArrivedCommand.checkInRequestId(commandId))
        return arrived.send(commandId, place)
    }

    @Test
    fun theCheckInAndTheMessageGetStableDistinctUuidsFromOneCommandId() {
        val checkIn = ArrivedCommand.checkInRequestId(commandId)

        assertEquals(messageId, ArrivedCommand.messageId(commandId))
        assertNotEquals(checkIn, messageId)
        assertEquals(checkIn, UUID.fromString(checkIn).toString())
        assertEquals(messageId, UUID.fromString(messageId).toString())
        assertNotEquals(messageId, ArrivedCommand.messageId(ArrivedCommand.newId()))
    }

    @Test
    fun retryKeepsTheMessageTextStoredOnTheFirstTap() = runTest {
        arrived.send(commandId, school)
        OutboxArrivedMessages(outbox) { "Đã đến $it" }.send(commandId, school)

        assertEquals(listOf(Triple("conv-1", messageId, "Arrived at School")), server.posts)
    }

    @Test
    fun aDoubleTapPostsOneMessageAndOneCheckIn() = runTest {
        val first = tapArrived()
        val second = tapArrived()

        assertTrue((first as ArrivedMessageOutcome.Delivery).outcome is SendOutcome.Sent)
        assertEquals(first, second)
        assertEquals(listOf(Triple("conv-1", messageId, "Arrived at School")), server.posts)
        assertEquals(setOf(ArrivedCommand.checkInRequestId(commandId)), server.checkInRequests.toSet())
        assertEquals(1, dao.rows.value.size)
    }

    @Test
    fun aSecondTapWhileTheFirstIsStillSendingDoesNotPostAgain() = runTest {
        val gate = CompletableDeferred<Unit>()
        server.beforePost = { gate.await() }
        val first = async { arrived.send(commandId, school) }
        runCurrent()

        assertEquals(ArrivedMessageOutcome.Delivery(SendOutcome.Queued), arrived.send(commandId, school))
        gate.complete(Unit)

        assertTrue((first.await() as ArrivedMessageOutcome.Delivery).outcome is SendOutcome.Sent)
        assertEquals(1, server.posts.size)
    }

    @Test
    fun aLogoutWhileTheGroupIsLookedUpPostsNothing() = runTest {
        server.beforeLookup = { token = null }

        arrived.send(commandId, school)

        assertTrue(server.posts.isEmpty())
    }

    @Test
    fun anOfflineTapWaitsInTheOutboxAndIsSentOnceWhenTheNetworkReturns() = runTest {
        server.chatOnline = false
        server.checkInOnline = false

        assertEquals(ArrivedMessageOutcome.Delivery(SendOutcome.Queued), tapArrived())
        assertEquals(OutboxState.QUEUED, arrived.delivery(commandId).first()?.state)
        assertTrue(scheduler.scheduled > 0)

        server.chatOnline = true
        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertEquals(listOf(Triple("conv-1", messageId, "Arrived at School")), server.posts)
        assertEquals(OutboxState.SENT, arrived.delivery(commandId).first()?.state)
        assertEquals("conv-1", dao.rows.value.getValue(messageId).targetId)
    }

    @Test
    fun theCheckInSucceedsWhileTheMessageRetriesOnItsOwn() = runTest {
        server.chatOnline = false

        assertEquals(ArrivedMessageOutcome.Delivery(SendOutcome.Queued), tapArrived())
        assertEquals(1, server.checkInRequests.size)
        assertTrue(server.posts.isEmpty())

        server.chatOnline = true
        assertTrue(outbox.flush())

        assertEquals(1, server.posts.size)
        assertEquals(1, server.checkInRequests.size)
    }

    @Test
    fun theMessageIsSentWhileTheCheckInFailsAndRetryingTheCommandPostsNothingTwice() = runTest {
        server.checkInOnline = false

        assertTrue((tapArrived() as ArrivedMessageOutcome.Delivery).outcome is SendOutcome.Sent)
        assertTrue(server.checkInRequests.isEmpty())

        server.checkInOnline = true
        assertTrue((tapArrived() as ArrivedMessageOutcome.Delivery).outcome is SendOutcome.Sent)

        assertEquals(1, server.posts.size)
        assertEquals(listOf(ArrivedCommand.checkInRequestId(commandId)), server.checkInRequests)
    }

    @Test
    fun aPrivatePlaceNameIsNotPostedOrQueuedWithoutConfirmation() = runTest {
        assertEquals(ArrivedMessageOutcome.NeedsConfirmation, arrived.send(commandId, clinic))

        assertTrue(dao.rows.value.isEmpty())
        assertTrue(server.posts.isEmpty())
        assertNull(arrived.delivery(commandId).first())
    }

    @Test
    fun aConfirmedPrivatePlaceIsPostedWithItsName() = runTest {
        arrived.send(commandId, clinic, privateNameConfirmed = true)

        assertEquals(listOf("Arrived at Clinic"), server.posts.map { it.third })
    }

    @Test
    fun aMemberWhoLostAccessHasTheMessageDroppedInsteadOfRetried() = runTest {
        server.conversation = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))

        val outcome = arrived.send(commandId, school)

        assertEquals(ArrivedMessageOutcome.Delivery(SendOutcome.Rejected(ApiError.Unexpected(404, "NOT_FOUND"))), outcome)
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(server.posts.isEmpty())
    }
}
