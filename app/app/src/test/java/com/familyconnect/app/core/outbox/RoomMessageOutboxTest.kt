package com.familyconnect.app.core.outbox

import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.ui.home.places.FakePlacesRepository
import kotlinx.serialization.json.Json
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class FakeOutboxDao : OutboxDao {
    val rows = MutableStateFlow<Map<String, OutboxEntity>>(emptyMap())

    private fun change(key: String, transform: (OutboxEntity) -> OutboxEntity?): Int {
        val row = rows.value[key] ?: return 0
        val updated = transform(row) ?: return 0
        rows.value = rows.value + (key to updated)
        return 1
    }

    override suspend fun find(key: String) = rows.value[key]
    override fun observe(key: String): Flow<OutboxEntity?> = rows.map { it[key] }
    override suspend fun updateTarget(key: String, targetId: String) {
        change(key) { if (it.state == OutboxState.SENDING) it.copy(targetId = targetId) else null }
    }
    override suspend fun insert(item: OutboxEntity) {
        if (item.idempotencyKey !in rows.value) rows.value = rows.value + (item.idempotencyKey to item)
    }
    override suspend fun insertAll(items: List<OutboxEntity>) = items.forEach { insert(it) }
    override fun arrivals(familyId: String): Flow<List<OutboxEntity>> = rows.map { all ->
        all.values.filter {
            it.kind in setOf(OutboxEntity.KIND_CHECKIN, OutboxEntity.KIND_ARRIVED) && it.familyId == familyId
        }.sortedWith(compareByDescending<OutboxEntity> { it.createdAtEpochMs }.thenBy { it.idempotencyKey })
    }
    override suspend fun queued() = rows.value.values.filter { it.state == OutboxState.QUEUED }.sortedBy { it.createdAtEpochMs }
    override fun messages(conversationId: String): Flow<List<OutboxEntity>> =
        rows.map { all ->
            all.values.filter {
                it.kind !in setOf(OutboxEntity.KIND_MOMENT, OutboxEntity.KIND_CHECKIN) && it.targetId == conversationId
            }
        }
    override fun moments(familyId: String): Flow<List<OutboxEntity>> = rows.map { all ->
        all.values.filter { it.kind == OutboxEntity.KIND_MOMENT && it.familyId == familyId }.sortedBy { it.createdAtEpochMs }
    }
    override fun helpMessages(familyId: String): Flow<List<OutboxEntity>> = rows.map { all ->
        all.values.filter { it.kind == OutboxEntity.KIND_HELP && it.familyId == familyId }
            .sortedWith(compareByDescending<OutboxEntity> { it.createdAtEpochMs }.thenBy { it.idempotencyKey })
    }
    override suspend fun updateFailure(key: String, reason: String, now: Long) {
        change(key) { if (it.state == OutboxState.FAILED) it.copy(lastError = reason, updatedAtEpochMs = now) else null }
    }
    override suspend fun claim(key: String, now: Long) = change(key) {
        if (it.state == OutboxState.QUEUED) it.copy(state = OutboxState.SENDING, attemptCount = it.attemptCount + 1, updatedAtEpochMs = now) else null
    }
    override suspend fun finish(key: String, state: OutboxState, error: String?, now: Long, messageJson: String?) {
        change(key) { if (it.state == OutboxState.SENDING) it.copy(state = state, lastError = error, updatedAtEpochMs = now, sentMessageJson = messageJson) else null }
    }
    override suspend fun updatePayload(key: String, payload: String) {
        change(key) { if (it.state == OutboxState.SENDING) it.copy(payload = payload) else null }
    }
    override suspend fun payloads(kind: String) = rows.value.values.filter { it.kind == kind }.map { it.payload }
    override suspend fun payloads(kind: String, familyId: String) =
        rows.value.values.filter { it.kind == kind && it.familyId == familyId }.map { it.payload }
    override suspend fun requeue(key: String, now: Long) {
        change(key) { if (it.state == OutboxState.FAILED) it.copy(state = OutboxState.QUEUED, attemptCount = 0, lastError = null) else null }
    }
    override suspend fun requeueStuck(before: Long) {
        rows.value = rows.value.mapValues { (_, it) ->
            if (it.state == OutboxState.SENDING && it.updatedAtEpochMs < before) it.copy(state = OutboxState.QUEUED) else it
        }
    }
    override suspend fun unsettledCount() = rows.value.values.count { it.state == OutboxState.QUEUED || it.state == OutboxState.SENDING }
    override suspend fun deleteSentBefore(before: Long) {
        val unsent = rows.value.filterValues { it.state != OutboxState.SENT }.keys
        rows.value = rows.value.filterValues {
            !(it.state == OutboxState.SENT && it.updatedAtEpochMs < before) ||
                (it.kind == OutboxEntity.KIND_CHECKIN && it.targetId in unsent)
        }
    }
    override suspend fun delete(key: String) {
        rows.value = rows.value - key
    }
    override suspend fun deleteFamily(familyId: String) {
        rows.value = rows.value.filterValues { it.familyId != familyId }
    }
    override suspend fun deleteConversation(familyId: String, conversationId: String) {
        rows.value = rows.value.filterValues {
            !(it.kind !in setOf(OutboxEntity.KIND_MOMENT, OutboxEntity.KIND_CHECKIN, OutboxEntity.KIND_ARRIVED) &&
                it.familyId == familyId && it.targetId == conversationId)
        }
    }
}

private class SendingChat : ChatRepository {
    var beforeSend: suspend () -> Unit = {}
    var result: (String) -> ApiResult<MessageDto> = { ApiResult.Failure(ApiError.Network) }
    val sent = mutableListOf<Pair<String, String>>()
    val helpSent = mutableListOf<Triple<String, String, LocationSnapshotDto?>>()
    val photoSent = mutableListOf<Pair<String, String>>()
    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> = error("unused")

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ): ApiResult<MessageDto> {
        photoSent += clientMessageId to mediaId
        return result(clientMessageId)
    }

    override suspend fun sendHelp(
        conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?, session: AccessToken?,
    ): ApiResult<MessageDto> {
        helpSent += Triple(clientMessageId, body, location)
        return result(clientMessageId)
    }

    override suspend fun myUserId(): ApiResult<String> = error("unused")
    var group: (String) -> ApiResult<ConversationDto> = { error("unused") }
    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> = group(familyId)
    override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean): ApiResult<DirectConversationDto> = error("unused")
    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> = error("unused")
    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> {
        beforeSend()
        sent += clientMessageId to body
        return result(clientMessageId)
    }
    override suspend fun markRead(conversationId: String): ApiResult<Unit> = error("unused")
}

internal class CountingScheduler : OutboxScheduler {
    var scheduled = 0
    var cancelled = 0
    override fun schedule() { scheduled++ }
    override fun cancel() { cancelled++ }
}

private fun stored(clientMessageId: String) =
    ApiResult.Success(MessageDto("s-$clientMessageId", "conv-1", "me", clientMessageId, "TEXT", "body", "2026-12-09T10:00:00Z"))

@OptIn(ExperimentalCoroutinesApi::class)
class RoomMessageOutboxTest {
    private val dao = FakeOutboxDao()
    private val chat = SendingChat()
    private val scheduler = CountingScheduler()
    private val clock = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC)
    private val policy = CachePolicy(clock)
    private var token: AccessToken? = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
    private val tokens = object : AccessTokenProvider {
        override fun current() = token
        override suspend fun refresh(expired: AccessToken) = token
    }
    private val moments = object : MomentDelivery {
        val delivered = mutableListOf<String>()
        override suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken): Boolean {
            delivered += item.idempotencyKey
            dao.finish(item.idempotencyKey, OutboxState.SENT, null, 0)
            return false
        }
    }
    private val outbox = RoomMessageOutbox(dao, chat, scheduler, clock, policy, tokens, Json, moments, FakePlacesRepository())

    @Test
    fun cancellingAnImmediateSendLeavesItQueuedWithDurableWork() = runTest {
        chat.beforeSend = { awaitCancellation() }
        val sending = launch { outbox.send("family-1", "conv-1", "c-1", "hello") }
        runCurrent()
        assertTrue(scheduler.scheduled > 0)
        sending.cancel()
        sending.join()
        assertEquals(OutboxState.QUEUED, dao.rows.value.getValue("c-1").state)
    }

    @Test
    fun startupWithoutRestoredTokensKeepsPendingRowsWithoutPosting() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "hello")
        chat.sent.clear()
        token = null
        assertFalse(outbox.flush())
        assertTrue(chat.sent.isEmpty())
        assertEquals(OutboxState.QUEUED, dao.rows.value.getValue("c-1").state)
        token = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
        chat.result = ::stored
        assertTrue(outbox.flush())
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
    }

    @Test
    fun anotherAccountCannotSendThePreviousAccountsQueuedBody() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "private body")
        chat.sent.clear()
        token = AccessToken("header.eyJzdWIiOiJvdGhlciJ9.signature", 2, 0)
        assertTrue(outbox.flush())
        assertTrue(chat.sent.isEmpty())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun upgradeRequiredAndGoneRemainFailedWithTheirOriginalVersions() = runTest {
        for (error in listOf(ApiError.AppUpdateRequired, ApiError.Unexpected(410, "GONE"))) {
            chat.result = { ApiResult.Failure(error) }
            assertEquals(SendOutcome.Failed, outbox.send("family-1", "conv-1", "c-1", "hello"))
            val row = dao.rows.value.getValue("c-1")
            assertEquals(OutboxState.FAILED, row.state)
            assertEquals("v1", row.apiVersion)
            assertTrue(row.lastError!!.contains("Update the app"))
        }
    }

    @Test
    fun aResponseArrivingAfterLogoutDoesNotRestorePurgedWork() = runTest {
        chat.beforeSend = { policy.purge { dao.rows.value = emptyMap() } }
        chat.result = ::stored
        assertTrue(outbox.send("family-1", "conv-1", "c-1", "hello") is SendOutcome.Rejected)
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun anotherAccountCannotReadThePreviousAccountsQueuedBody() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "private body")
        token = AccessToken("header.eyJzdWIiOiJvdGhlciJ9.signature", 2, 0)
        assertTrue(outbox.messages("conv-1").first().isEmpty())
    }

    @Test
    fun anOfflineSendIsQueuedWithItsAttemptCountAndTheWorkerIsScheduled() = runTest {
        val outcome = outbox.send("family-1", "conv-1", "c-1", "hello")

        assertEquals(SendOutcome.Queued, outcome)
        val row = dao.rows.value.getValue("c-1")
        assertEquals(OutboxState.QUEUED, row.state)
        assertEquals(1, row.attemptCount)
        assertEquals(1, scheduler.scheduled)
    }

    @Test
    fun theWorkerSendsOnceWithTheSameClientMessageIdWhenTheNetworkReturns() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "hello")
        chat.result = ::stored

        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertEquals(listOf("c-1" to "hello", "c-1" to "hello"), chat.sent)
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
    }

    @Test
    fun theWorkerAsksForAnotherRunWhileStillOffline() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "hello")

        assertFalse(outbox.flush())
        assertEquals(OutboxState.QUEUED, dao.rows.value.getValue("c-1").state)
        assertEquals(2, dao.rows.value.getValue("c-1").attemptCount)
    }

    @Test
    fun retriesStopAtTheLimitAndAUserRetryStartsAgainWithTheSameKey() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "hello")
        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }
        assertEquals(OutboxState.FAILED, dao.rows.value.getValue("c-1").state)

        chat.result = ::stored
        val outcome = outbox.send("family-1", "conv-1", "c-1", "hello")

        assertTrue(outcome is SendOutcome.Sent)
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
        assertTrue(chat.sent.all { it.first == "c-1" })
    }

    @Test
    fun aNotFoundConversationHasNothingMoreResentToIt() = runTest {
        outbox.send("family-1", "conv-1", "c-1", "first")
        outbox.send("family-1", "conv-1", "c-2", "second")
        chat.sent.clear()
        chat.result = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }

        assertTrue(outbox.flush())

        assertEquals(listOf("c-1" to "first"), chat.sent)
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun aNotFoundWithoutAnApiCodeKeepsTheMessageQueued() = runTest {
        chat.result = { ApiResult.Failure(ApiError.Unexpected(404, null)) }
        val outcome = outbox.send("family-1", "conv-1", "c-1", "hello")

        assertEquals(SendOutcome.Queued, outcome)
        assertEquals(OutboxState.QUEUED, dao.rows.value.getValue("c-1").state)

        chat.result = ::stored
        assertTrue(outbox.flush())
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
    }

    @Test
    fun aNotFoundDirectConversationDropsOnlyItsOwnQueuedMessages() = runTest {
        outbox.send("family-1", "dm-gone", "dm-1", "to a member who left")
        outbox.send("family-1", "dm-gone", "dm-2", "also to them")
        outbox.send("family-1", "group-1", "g-1", "to everyone")
        dao.insert(queuedMoment("m-1", "family-1"))
        chat.sent.clear()
        chat.result = { id -> if (id.startsWith("dm-")) ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) else stored(id) }

        assertTrue(outbox.flush())

        assertEquals(listOf("dm-1" to "to a member who left", "g-1" to "to everyone"), chat.sent)
        assertNull(dao.rows.value["dm-1"])
        assertNull(dao.rows.value["dm-2"])
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("g-1").state)
        assertEquals(listOf("m-1"), moments.delivered)
    }

    @Test
    fun aPhotoRefusedForItsMediaIsDroppedAlone() = runTest {
        outbox.sendPhoto("family-1", "conv-1", "p-1", "media-1")
        outbox.send("family-1", "conv-1", "c-1", "still here")
        chat.result = { id -> if (id == "p-1") ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) else stored(id) }

        assertTrue(outbox.flush())

        assertNull(dao.rows.value["p-1"])
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
    }

    @Test
    fun aFamilyWhoseGroupChatIsNotFoundHasItsWholeOutboxCleared() = runTest {
        chat.group = { ApiResult.Failure(ApiError.Network) }
        outbox.sendToGroup("family-1", "g-1", "to everyone")
        outbox.send("family-1", "dm-1", "d-1", "to one member")
        dao.insert(queuedMoment("m-1", "family-1"))
        outbox.send("family-2", "other-group", "o-1", "another family")
        chat.sent.clear()
        chat.group = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        chat.result = ::stored

        assertTrue(outbox.flush())

        assertTrue(chat.sent.none { it.first == "d-1" })
        assertTrue(moments.delivered.isEmpty())
        assertEquals(setOf("o-1"), dao.rows.value.keys)
    }

    private fun queuedMoment(key: String, familyId: String) = OutboxEntity(
        key, OutboxEntity.KIND_MOMENT, familyId, familyId, "{}", OutboxState.QUEUED, 0, null,
        clock.millis(), clock.millis(), ownerUserId = "me",
    )

    @Test
    fun aRejectedMessageLeavesTheOutboxInsteadOfRetrying() = runTest {
        chat.result = { ApiResult.Failure(ApiError.Validation("too long")) }

        val outcome = outbox.send("family-1", "conv-1", "c-1", "hello")

        assertEquals(SendOutcome.Rejected(ApiError.Validation("too long")), outcome)
        assertNull(dao.rows.value["c-1"])
        assertEquals(1, scheduler.scheduled)
    }

    @Test
    fun anOfflineHelpMessageIsSentOnceWithTheSameIdTextAndLocationWhenTheNetworkReturns() = runTest {
        val here = LocationSnapshotDto(10.5, 106.5, 12.5, "2026-12-09T09:59:00Z")

        assertEquals(SendOutcome.Queued, outbox.sendHelp("family-1", "conv-1", "h-1", "Please call me", here))
        assertEquals(SendOutcome.Queued, outbox.sendHelp("family-1", "conv-1", "h-1", "Please call me", here))
        assertEquals(1, dao.rows.value.size)
        val pending = outbox.messages("conv-1").first().single()
        assertEquals("Please call me" to OutboxState.QUEUED, pending.body to pending.state)
        assertTrue(pending.isHelp)

        chat.helpSent.clear()
        chat.result = ::stored
        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertEquals(listOf(Triple("h-1", "Please call me", here)), chat.helpSent)
        assertTrue(chat.sent.isEmpty())
        assertEquals(OutboxState.SENT, outbox.messages("conv-1").first().single().state)
    }

    @Test
    fun aHelpRowThatCannotBeReadIsDroppedAndNeverPostedAsText() = runTest {
        dao.insert(
            OutboxEntity("h-1", OutboxEntity.KIND_HELP, "family-1", "conv-1", "not json", OutboxState.QUEUED, 0, null, 0, 0, ownerUserId = "me"),
        )
        chat.result = ::stored

        assertTrue(outbox.messages("conv-1").first().isEmpty())
        assertTrue(outbox.flush())

        assertTrue(chat.sent.isEmpty())
        assertTrue(chat.helpSent.isEmpty())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun aHelpMessageWithoutALocationIsSentWithoutOne() = runTest {
        chat.result = ::stored

        assertTrue(outbox.sendHelp("family-1", "conv-1", "h-1", "Please call me", null) is SendOutcome.Sent)

        assertEquals(listOf(Triple("h-1", "Please call me", null)), chat.helpSent)
    }

    @Test
    fun aPhotoIsQueuedWithItsMediaIdAndRetriedWithoutUploadingAgain() = runTest {
        chat.result = { ApiResult.Failure(ApiError.Network) }

        assertEquals(SendOutcome.Queued, outbox.sendPhoto("family-1", "conv-1", "p-1", "media-1"))
        val pending = outbox.messages("conv-1").first().single()
        assertEquals("media-1", pending.mediaId)
        assertEquals("📷 Photo", pending.body)

        chat.result = ::stored
        assertTrue(outbox.flush())

        assertEquals(listOf("p-1" to "media-1", "p-1" to "media-1"), chat.photoSent)
        assertEquals(OutboxState.SENT, outbox.messages("conv-1").first().single().state)
    }

    @Test
    fun aPhotoRowThatCannotBeReadIsDroppedAndNeverPostedAsText() = runTest {
        dao.insert(
            OutboxEntity("p-1", OutboxEntity.KIND_PHOTO, "family-1", "conv-1", "not json", OutboxState.QUEUED, 0, null, 0, 0, ownerUserId = "me"),
        )
        chat.result = ::stored

        assertTrue(outbox.messages("conv-1").first().isEmpty())
        assertTrue(outbox.flush())

        assertTrue(chat.sent.isEmpty())
        assertTrue(chat.photoSent.isEmpty())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun aQueuedMomentIsHandedToMomentDeliveryAndNeverPostedAsAMessage() = runTest {
        dao.insert(
            OutboxEntity("r-1", OutboxEntity.KIND_MOMENT, "family-1", "family-1", "{}", OutboxState.QUEUED, 0, null, 0, 0, ownerUserId = "me"),
        )

        assertTrue(outbox.flush())

        assertEquals(listOf("r-1"), moments.delivered)
        assertTrue(chat.sent.isEmpty())
    }

    @Test
    fun anAttemptCutOffByProcessDeathIsRequeued() = runTest {
        dao.insert(
            OutboxEntity("c-1", OutboxEntity.KIND_MESSAGE, "family-1", "conv-1", "hello", OutboxState.SENDING, 1, null, 0, 0, ownerUserId = "me"),
        )
        chat.result = ::stored

        assertTrue(outbox.flush())

        assertEquals(listOf("c-1" to "hello"), chat.sent)
        assertEquals(OutboxState.SENT, dao.rows.value.getValue("c-1").state)
    }
}
