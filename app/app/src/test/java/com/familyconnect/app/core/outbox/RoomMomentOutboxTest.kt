package com.familyconnect.app.core.outbox

import com.familyconnect.app.api.moments.CreateMomentRequest
import com.familyconnect.app.api.moments.CreatedMoment
import com.familyconnect.app.api.moments.MomentUploadRepository
import com.familyconnect.app.api.moments.UploadedMedia
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.repository.momentsrepository.FakeMomentsService
import com.familyconnect.app.repository.momentsrepository.FakeProfileService
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import com.familyconnect.app.repository.momentsrepository.momentDto
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachedMessageEntity
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.drafts.FakeDraftDao
import com.familyconnect.app.core.cache.RoomCachePurger
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.Lazy
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import com.familyconnect.app.core.media.CapturePhotoStore
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.ui.home.places.FakePlacesRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoomMomentOutboxTest {
    private class Photos : CapturePhotoStore {
        val missing = mutableSetOf<String>()
        val deleted = mutableListOf<String>()
        override fun newPhoto() = error("unused")
        override fun delete(uri: String) { deleted += uri }
        override fun exists(uri: String) = uri !in missing && uri !in deleted
    }

    private class Encoder : UploadPhotoEncoder {
        val encoded = mutableListOf<Pair<String, Int>>()
        override suspend fun encode(uri: String, rotation: Int, crop: PhotoCrop?): ByteArray {
            encoded += uri to rotation
            return byteArrayOf(1)
        }
    }

    private class Uploads : MomentUploadRepository {
        var uploadResult: () -> ApiResult<UploadedMedia> = { ApiResult.Success(UploadedMedia("media-${++uploaded}")) }
        var createResult: () -> ApiResult<CreatedMoment> = { ApiResult.Success(CreatedMoment("moment-1")) }
        var uploaded = 0
        var createGate: CompletableDeferred<Unit>? = null
        val creates = mutableListOf<CreateMomentRequest>()

        override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray, session: AccessToken?, onProgress: (Float) -> Unit) =
            uploadResult()

        override suspend fun createMoment(familyId: String, request: CreateMomentRequest, session: AccessToken?): ApiResult<CreatedMoment> {
            creates += request
            createGate?.await()
            return createResult()
        }
    }

    private val dao = FakeOutboxDao()
    private val photos = Photos()
    private val encoder = Encoder()
    private val uploads = Uploads()
    private val scheduler = CountingScheduler()
    private val clock = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC)
    private val policy = CachePolicy(clock)
    private var token: AccessToken? = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
    private val tokens = object : AccessTokenProvider {
        override fun current() = token
        override suspend fun refresh(expired: AccessToken) = token
    }
    private val cache = FakeCacheDao()
    private val drafts = FakeDraftDao()
    private val cachedMoments = mockk<MomentsRepository>(relaxed = true)
    private var activeMoments: MomentsRepository = cachedMoments
    private val database = mockk<FamilyConnectDatabase> {
        every { outboxDao() } returns dao
        every { cacheDao() } returns cache
        every { draftDao() } returns drafts
    }
    private val purger = RoomCachePurger(database, policy, Lazy { activeMoments }, scheduler, photos, Json)
    private val moments = RoomMomentOutbox(dao, uploads, photos, encoder, scheduler, clock, policy, tokens, Json, purger)
    private val outbox = RoomMessageOutbox(dao, NoChat, scheduler, clock, policy, tokens, Json, moments, FakePlacesRepository())

    private fun moment(vararg uris: String) = QueuedMoment(
        CreateMomentRequest(requestId = "r-1", caption = "Offline"),
        uris.map { QueuedPhoto(it, rotation = 90) },
    )

    private fun row() = dao.rows.value.getValue("r-1")

    @Test
    fun anOfflinePostIsQueuedAndSentOnceWithItsRequestIdWhenTheNetworkReturns() = runTest {
        assertTrue(moments.enqueue("family-1", moment("p1", "p2")))
        assertEquals(OutboxState.QUEUED, row().state)
        assertEquals(1, scheduler.scheduled)

        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertEquals(OutboxState.SENT, row().state)
        assertEquals(1, uploads.creates.size)
        assertEquals("r-1", uploads.creates.single().requestId)
        assertEquals(listOf("media-1", "media-2"), uploads.creates.single().mediaIds)
        assertEquals(listOf("p1" to 90, "p2" to 90), encoder.encoded)
        assertEquals(listOf("p1", "p2"), photos.deleted)
    }

    @Test
    fun stillOfflineKeepsThePostQueuedAndCountsTheAttempt() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.Network) }
        moments.enqueue("family-1", moment("p1"))

        assertFalse(outbox.flush())

        assertEquals(OutboxState.QUEUED, row().state)
        assertEquals(1, row().attemptCount)
        assertTrue(uploads.creates.isEmpty())
    }

    @Test
    fun aRetryReusesTheRequestIdAndDoesNotUploadPhotosAgain() = runTest {
        uploads.createResult = { ApiResult.Failure(ApiError.Network) }
        moments.enqueue("family-1", moment("p1"))
        assertFalse(outbox.flush())

        uploads.createResult = { ApiResult.Success(CreatedMoment("moment-1")) }
        assertTrue(outbox.flush())

        assertEquals(1, uploads.uploaded)
        assertEquals(listOf("r-1", "r-1"), uploads.creates.map { it.requestId })
        assertEquals(OutboxState.SENT, row().state)
    }

    @Test
    fun aPhotoNoLongerOnTheDeviceFailsThePostWithoutSendingIt() = runTest {
        photos.missing += "p2"
        moments.enqueue("family-1", moment("p1", "p2"))

        assertTrue(outbox.flush())

        assertEquals(OutboxState.FAILED, row().state)
        assertTrue(row().lastError!!.contains("no longer on the device"))
        assertTrue(uploads.creates.isEmpty())
    }

    @Test
    fun retriesStopAtTheLimit() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.Network) }
        moments.enqueue("family-1", moment("p1"))

        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }

        assertEquals(OutboxState.FAILED, row().state)
        assertEquals(RoomMessageOutbox.MAX_ATTEMPTS, row().attemptCount)
    }

    @Test
    fun anUploadRequiringAnUpgradeKeepsThePostAndItsPhotos() = runTest {
        for (error in listOf(ApiError.AppUpdateRequired, ApiError.Unexpected(410, "GONE"))) {
            uploads.uploadResult = { ApiResult.Failure(error) }
            moments.enqueue("family-1", moment("p1"))
            assertTrue(outbox.flush())
            assertEquals(OutboxState.FAILED, row().state)
            assertTrue(row().lastError!!.contains("Update the app"))
            assertEquals("r-1", Json.decodeFromString(QueuedMoment.serializer(), row().payload).request.requestId)
            assertTrue(photos.deleted.isEmpty())
            assertTrue(uploads.creates.isEmpty())
        }
    }

    @Test
    fun creationRequiringAnUpgradeKeepsThePostAndUploadedMedia() = runTest {
        for (error in listOf(ApiError.AppUpdateRequired, ApiError.Unexpected(410, "GONE"))) {
            uploads.createResult = { ApiResult.Failure(error) }
            moments.enqueue("family-1", moment("p1"))
            assertTrue(outbox.flush())
            assertEquals(OutboxState.FAILED, row().state)
            assertTrue(row().lastError!!.contains("Update the app"))
            val payload = Json.decodeFromString(QueuedMoment.serializer(), row().payload)
            assertEquals("media-1", payload.photos.single().mediaId)
            assertEquals("r-1", payload.request.requestId)
            assertTrue(photos.deleted.isEmpty())
        }
        assertEquals(1, uploads.uploaded)
    }

    @Test
    fun aRevokedMemberHasNothingResentAndThePhotosAreDropped() = runTest {
        uploads.createResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        moments.enqueue("family-1", moment("p1"))

        assertTrue(outbox.flush())
        assertTrue(outbox.flush())

        assertNull(dao.rows.value["r-1"])
        assertEquals(1, uploads.creates.size)
        assertEquals(listOf("p1"), photos.deleted)
    }

    @Test
    fun aRevokedFamilyLosesItsCacheAndAllQueuedPhotos() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        moments.enqueue("family-1", moment("p1"))
        moments.enqueue("family-1", moment("p2").let { it.copy(request = it.request.copy(requestId = "r-2")) })
        moments.enqueue("family-2", moment("p3").let { it.copy(request = it.request.copy(requestId = "r-3")) })
        val privateMessage = CachedMessageEntity("chat", "c-1", "family-1", "server-1", "me", "TEXT", "synthetic", "2026-12-09T10:00:00Z")
        cache.messageRows["chat" to "c-1"] = privateMessage
        cache.messageRows["other" to "c-2"] = privateMessage.copy(conversationId = "other", clientMessageId = "c-2", familyId = "family-2")

        assertFalse(outbox.flush())

        assertEquals(setOf("r-3"), dao.rows.value.keys)
        assertEquals(setOf("family-2"), cache.messageRows.values.map { it.familyId }.toSet())
        assertEquals(setOf("p1", "p2"), photos.deleted.toSet())
        verify(exactly = 1) { cachedMoments.clear() }
    }

    @Test
    fun aRevocationResponseFromAnEndedSessionDoesNotPurgeTheNewSessionsData() = runTest {
        uploads.createResult = { ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")) }
        val gate = CompletableDeferred<Unit>().also { uploads.createGate = it }
        moments.enqueue("family-1", moment("p1"))
        val sending = async { outbox.flush() }
        runCurrent()
        policy.purge { dao.rows.value = emptyMap() }
        token = AccessToken("header.eyJzdWIiOiJvdGhlciJ9.signature", 2, 0)
        moments.enqueue("family-1", moment("new-photo").let { it.copy(request = it.request.copy(requestId = "new-command")) })
        cache.messageRows["chat" to "new-message"] = CachedMessageEntity(
            "chat", "new-message", "family-1", "server-new", "other", "TEXT", "synthetic new session", "2026-12-09T11:00:00Z",
        )
        gate.complete(Unit)
        sending.await()

        assertEquals(setOf("new-command"), dao.rows.value.keys)
        assertEquals(1, cache.messageRows.size)
        assertTrue(photos.deleted.isEmpty())
        verify(exactly = 0) { cachedMoments.clear() }
    }

    @Test
    fun anotherAccountCannotPostThePreviousAccountsQueuedMoment() = runTest {
        moments.enqueue("family-1", moment("p1"))
        token = AccessToken("header.eyJzdWIiOiJvdGhlciJ9.signature", 2, 0)

        assertTrue(outbox.flush())

        assertEquals(0, uploads.uploaded)
        assertTrue(uploads.creates.isEmpty())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun retryingAFailedPostReusesItsPayloadAndAlreadyUploadedMedia() = runTest {
        uploads.createResult = { ApiResult.Failure(ApiError.Network) }
        moments.enqueue("family-1", moment("p1"))
        repeat(RoomMessageOutbox.MAX_ATTEMPTS) { outbox.flush() }
        val failed = row()
        assertEquals(OutboxState.FAILED, failed.state)
        photos.missing += "p1"
        assertTrue(moments.moments("family-1").first().single().canRetry)
        val scheduled = scheduler.scheduled

        assertTrue(moments.retry("family-1", "r-1"))
        assertFalse(moments.retry("family-1", "r-1"))
        assertEquals(OutboxState.QUEUED, row().state)
        assertEquals(0, row().attemptCount)
        assertEquals(failed.payload, row().payload)
        assertEquals(scheduled + 1, scheduler.scheduled)
        uploads.createResult = { ApiResult.Success(CreatedMoment("moment-1")) }
        assertTrue(outbox.flush())
        assertTrue(outbox.flush())
        assertEquals(OutboxState.SENT, row().state)
        assertTrue(uploads.creates.all { it.requestId == "r-1" && it.mediaIds == listOf("media-1") })
        assertEquals(1, uploads.uploaded)
    }

    @Test
    fun aMissingPhotoIsExplainedAndCannotBeRetried() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.AppUpdateRequired) }
        moments.enqueue("family-1", moment("p1"))
        outbox.flush()
        photos.missing += "p1"
        val scheduled = scheduler.scheduled
        assertFalse(moments.retry("family-1", "r-1"))
        val shown = moments.moments("family-1").first().single()
        assertFalse(shown.canRetry)
        assertTrue(shown.failureReason!!.contains("no longer on the device"))
        assertEquals(OutboxState.FAILED, row().state)
        assertEquals(scheduled, scheduler.scheduled)
    }

    @Test
    fun discardingAFailedPostOnlyRemovesItsOwnLocalFiles() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.AppUpdateRequired) }
        moments.enqueue("family-1", moment("p1"))
        moments.enqueue("family-1", moment("p2").let { it.copy(request = it.request.copy(requestId = "r-2")) })
        outbox.flush()
        assertTrue(moments.discard("family-1", "r-1"))
        assertFalse(moments.discard("family-1", "r-1"))
        assertEquals(setOf("r-2"), dao.rows.value.keys)
        assertEquals(listOf("p1"), photos.deleted)
        assertTrue(moments.moments("family-1").first().single().canRetry)
        assertTrue(uploads.creates.isEmpty())
    }

    @Test
    fun aDifferentFamilyCannotRetryOrDiscardASavedPost() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.AppUpdateRequired) }
        moments.enqueue("family-1", moment("p1"))
        outbox.flush()
        val before = row()
        val scheduled = scheduler.scheduled
        assertFalse(moments.retry("family-2", "r-1"))
        assertFalse(moments.discard("family-2", "r-1"))
        assertTrue(moments.moments("family-2").first().isEmpty())
        assertEquals(before, row())
        assertEquals(scheduled, scheduler.scheduled)
        assertTrue(photos.deleted.isEmpty())
    }

    @Test
    fun aDifferentAccountCannotReadRetryOrDiscardASavedPost() = runTest {
        uploads.uploadResult = { ApiResult.Failure(ApiError.AppUpdateRequired) }
        moments.enqueue("family-1", moment("p1"))
        outbox.flush()
        val before = row()
        val scheduled = scheduler.scheduled
        token = AccessToken("header.eyJzdWIiOiJvdGhlciJ9.signature", 2, 0)
        assertTrue(moments.moments("family-1").first().isEmpty())
        assertFalse(moments.retry("family-1", "r-1"))
        assertFalse(moments.discard("family-1", "r-1"))
        assertEquals(before, row())
        assertEquals(scheduled, scheduler.scheduled)
        assertTrue(photos.deleted.isEmpty())
    }

    @Test
    fun queuedOrSendingPostsCannotBeDiscardedOrRequeuedByTheUser() = runTest {
        moments.enqueue("family-1", moment("p1"))
        assertFalse(moments.retry("family-1", "r-1"))
        assertFalse(moments.discard("family-1", "r-1"))
        dao.claim("r-1", clock.millis())
        assertFalse(moments.retry("family-1", "r-1"))
        assertFalse(moments.discard("family-1", "r-1"))
        assertEquals(OutboxState.SENDING, row().state)
        assertTrue(photos.deleted.isEmpty())
    }

    @Test
    fun feedRefreshRevocationDropsOldCommandsBeforeRejoining() = runTest {
        assertFeedRevocationDropsOldCommands { it.refresh("family-1") }
    }

    @Test
    fun feedPaginationRevocationDropsOldCommandsBeforeRejoining() = runTest {
        assertFeedRevocationDropsOldCommands { it.loadMore() }
    }

    @Test
    fun momentRestorationRevocationDropsOldCommandsBeforeRejoining() = runTest {
        assertFeedRevocationDropsOldCommands { it.restoreMoment("missing-moment", "family-1") }
    }

    private suspend fun assertFeedRevocationDropsOldCommands(request: suspend (MomentsRepositoryImpl) -> ApiResult<Unit>) {
        val service = FakeMomentsService(mapOf(null to MomentPageDto(listOf(momentDto("m-1")), "older")))
        val repository = MomentsRepositoryImpl(service, FakeProfileService("me"), Json, cache, policy, purger)
        activeMoments = repository
        repository.refresh("family-1")
        moments.enqueue("family-1", moment("p1"))
        dao.insert(OutboxEntity("old-message", OutboxEntity.KIND_MESSAGE, "family-1", "chat", "synthetic body",
            OutboxState.QUEUED, 0, null, clock.millis(), clock.millis(), ownerUserId = "me"))
        service.status = 404

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), request(repository))
        assertTrue(dao.rows.value.isEmpty())
        assertEquals(listOf("p1"), photos.deleted)
        assertTrue(cache.momentRows.isEmpty())
        assertTrue(repository.moments.value.isEmpty())
        assertNull(repository.myProfileId.value)
        assertFalse(repository.hasMore)

        service.status = 200
        assertEquals(ApiResult.Success(Unit), repository.refresh("family-1"))
        assertTrue(outbox.flush())
        assertEquals(0, uploads.uploaded)
        assertTrue(uploads.creates.isEmpty())
    }

    @Test
    fun nothingIsQueuedWithoutASession() = runTest {
        token = null

        assertFalse(moments.enqueue("family-1", moment("p1")))

        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun aPostQueuedBeforeLogoutIsNotSentAfterThePurge() = runTest {
        moments.enqueue("family-1", moment("p1"))
        policy.purge { dao.rows.value = emptyMap() }

        assertTrue(outbox.flush())

        assertTrue(uploads.creates.isEmpty())
    }

    private object NoChat : com.familyconnect.app.api.chat.ChatRepository {
        override suspend fun myUserId() = error("unused")
        override suspend fun groupConversation(familyId: String) = error("unused")
        override suspend fun directConversation(familyId: String, peerUserId: String, orCached: Boolean) = error("unused")
        override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean) = error("unused")
        override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?) =
            error("unused")
        override suspend fun sendSnapshot(
            conversationId: String, clientMessageId: String, location: com.familyconnect.app.api.chat.LocationSnapshotDto,
        ) = error("unused")
        override suspend fun sendHelp(
            conversationId: String, clientMessageId: String, body: String,
            location: com.familyconnect.app.api.chat.LocationSnapshotDto?, session: AccessToken?,
        ) = error("unused")
        override suspend fun sendPhoto(
            conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
        ) = error("unused")
        override suspend fun markRead(conversationId: String) = error("unused")
    }
}
