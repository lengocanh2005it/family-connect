package com.familyconnect.app.api.chat

import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachedFamilyMemberEntity
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.FakeCachePurger
import com.familyconnect.app.core.cache.MutableClock
import com.familyconnect.app.core.cache.SyncMetadataEntity
import com.familyconnect.app.core.cache.successValue
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class RetrofitChatRepositoryTest {
    private val clock = MutableClock()
    private val policy = CachePolicy(clock)
    private val dao = FakeCacheDao()
    private val purger = FakeCachePurger(dao, policy)
    private val service = FakeChatService()
    private val profile = FakeProfile()

    private fun repository() = RetrofitChatRepository(service, profile, Json, dao, policy, purger)

    @Test fun openedChatIsReadableOfflineAfterRestart() = runTest {
        val online = repository()
        online.myUserId()
        val conversation = online.groupConversation(FAMILY).successValue()
        online.messages(conversation.id, cursor = null)

        service.offline = true
        profile.offline = true
        clock.nowMs += 60 * 60_000L
        val restarted = repository()

        assertEquals("me", restarted.myUserId().successValue())
        assertEquals(conversation, restarted.groupConversation(FAMILY).successValue())
        val page = restarted.messages(conversation.id, cursor = null).successValue()
        assertEquals(listOf("m-2", "m-1"), page.items.map { it.id })
        assertEquals("cursor-1", page.nextCursor)
    }

    @Test fun snapshotRequestMatchesOpenApiAndTheReceivedSnapshotSurvivesCacheReads() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        val location = LocationSnapshotDto(12.5, 45.5, 8.0, "2026-12-01T00:02:30Z")

        repository.sendSnapshot(conversation.id, "c-3", location).successValue()
        val request = requireNotNull(service.lastRequest)
        assertEquals(
            Json.parseToJsonElement("""{"clientMessageId":"c-3","type":"LOCATION","location":{"lat":12.5,"lon":45.5,"accuracy":8.0,"capturedAt":"2026-12-01T00:02:30Z"}}"""),
            Json.parseToJsonElement(Json.encodeToString(SendMessageRequest.serializer(), request)),
        )
        repository.messages(conversation.id, cursor = null).successValue()

        service.offline = true
        assertEquals(location, repository.messages(conversation.id, cursor = null).successValue().items.first().location)
    }

    @Test fun freshMessagesSkipTheServerButRefreshAlwaysAsks() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)

        repository.messages(conversation.id, cursor = null)
        assertEquals(1, service.messageCalls)

        service.newest = listOf(message("m-3", "c-3", "2026-12-01T00:03:00Z")) + service.newest
        repository.messages(conversation.id, cursor = null, refresh = true)
        assertEquals(2, service.messageCalls)
        assertEquals(listOf("m-3", "m-2", "m-1"), dao.messages(conversation.id).map { it.serverId })
    }

    @Test fun helpTextAndSnapshotSurviveAnOfflineCacheReadAfterReopening() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        val location = LocationSnapshotDto(12.5, 45.5, 8.0, "2026-12-01T00:02:30Z")
        repository.sendHelp(conversation.id, "help-id", "Please call me", location).successValue()
        repository.messages(conversation.id, null, refresh = true).successValue()
        service.offline = true
        clock.nowMs += 60 * 60_000L
        val cached = repository().messages(conversation.id, null).successValue().items.first()
        assertEquals("HELP", cached.type)
        assertEquals("Please call me", cached.body)
        assertEquals(location, cached.location)
    }

    @Test fun overlappingPagesAndSentMessagesNeverDuplicate() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        repository.send(conversation.id, "c-3", "hello")
        repository.messages(conversation.id, cursor = null, refresh = true)

        val ids = dao.messages(conversation.id).map { it.clientMessageId }
        assertEquals(listOf("c-3", "c-2", "c-1"), ids)
    }

    @Test fun pageWithNoOverlapRestartsHistoryFromIt() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.newest = listOf(message("m-9", "c-9", "2026-12-02T00:00:00Z"))
        service.newestCursor = "cursor-9"

        repository.messages(conversation.id, cursor = null, refresh = true)
        assertEquals(listOf("m-9"), dao.messages(conversation.id).map { it.serverId })
        assertEquals("cursor-9", dao.metadataRows.values.single { it.sourceKey.startsWith("messages:") }.nextCursor)
    }

    @Test fun sentMessageOverlapDoesNotHideAGapInTheHistory() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        repository.send(conversation.id, "c-3", "hello")
        service.newest = listOf(message("m-3", "c-3", "2026-12-01T00:03:00Z"), message("m-50", "c-50", "2026-12-01T00:02:30Z"))
        service.newestCursor = "cursor-50"

        repository.messages(conversation.id, cursor = null, refresh = true)
        assertEquals(listOf("m-3", "m-50"), dao.messages(conversation.id).map { it.serverId })
        assertEquals("cursor-50", dao.metadataRows.values.single { it.sourceKey.startsWith("messages:") }.nextCursor)
    }

    @Test fun olderPageThatNoLongerContinuesTheCacheIsNotCached() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.newest = listOf(message("m-9", "c-9", "2026-12-02T00:00:00Z"))
        service.newestCursor = "cursor-9"
        repository.messages(conversation.id, cursor = null, refresh = true)
        service.older = MessagePageDto(listOf(message("m-0", "c-0", "2026-12-01T00:00:00Z")), null)

        assertEquals(listOf("m-0"), repository.messages(conversation.id, cursor = "cursor-1").successValue().items.map { it.id })
        assertEquals(listOf("m-9"), dao.messages(conversation.id).map { it.serverId })
    }

    @Test fun olderPageThatContinuesTheCacheExtendsIt() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.older = MessagePageDto(listOf(message("m-0", "c-0", "2026-12-01T00:00:00Z")), null)

        repository.messages(conversation.id, cursor = "cursor-1")
        clock.nowMs += 60 * 60_000L
        service.offline = true
        val page = repository.messages(conversation.id, cursor = null).successValue()
        assertEquals(listOf("m-2", "m-1", "m-0"), page.items.map { it.id })
        assertEquals(null, page.nextCursor)
    }

    @Test fun metadataWithoutItsConversationRowAsksTheServerInsteadOfCrashing() = runTest {
        dao.upsertMetadata(com.familyconnect.app.core.cache.SyncMetadataEntity("group_conversation:$FAMILY", FAMILY, clock.nowMs))

        assertEquals(CONVERSATION, repository().groupConversation(FAMILY).successValue().id)
    }

    @Test fun cachedOwnIdAnswersWithoutTheServer() = runTest {
        repository().myUserId()
        profile.calls = 0

        assertEquals("me", repository().myUserId().successValue())
        assertEquals(0, profile.calls)
    }

    @Test fun directConversationIsAskedFromTheServerEachTimeSoARejoinGetsTheNewOne() = runTest {
        val repository = repository()
        assertEquals("dm-1", repository.directConversation(FAMILY, "peer").successValue().id)
        repository.messages("dm-1", cursor = null)
        service.directId = "dm-2" // the peer left and rejoined: the old conversation is archived

        assertEquals("dm-2", repository.directConversation(FAMILY, "peer").successValue().id)
        repository.messages("dm-2", cursor = null)
        assertEquals(2, service.messageCalls)
        repository.messages("dm-2", cursor = null)
        assertEquals(3, service.messageCalls)
    }

    private suspend fun RetrofitChatRepository.openDirect(): String {
        val id = directConversation(FAMILY, "peer").successValue().id
        messages(id, cursor = null).successValue()
        return id
    }

    @Test fun openedDirectChatIsReadableOfflineAfterRestart() = runTest {
        val id = repository().openDirect()

        service.offline = true
        clock.nowMs += 60 * 60_000L
        val restarted = repository()

        assertEquals(id, restarted.directConversation(FAMILY, "peer", orCached = true).successValue().id)
        assertEquals(listOf("m-2", "m-1"), restarted.messages(id, cursor = null).successValue().items.map { it.id })
        assertTrue(restarted.directConversation(FAMILY, "someone-else", orCached = true) is ApiResult.Failure)
        assertTrue(restarted.directConversation(FAMILY, "peer") is ApiResult.Failure)
    }

    @Test fun aRejoinedPeerReplacesTheCachedDirectChat() = runTest {
        val repository = repository()
        repository.openDirect()
        service.directId = "dm-2"
        repository.directConversation(FAMILY, "peer").successValue()

        service.offline = true
        assertEquals("dm-2", repository.directConversation(FAMILY, "peer", orCached = true).successValue().id)
        assertTrue(dao.messages("dm-1").isEmpty())
    }

    @Test fun aRefusedDirectChatIsForgottenButTheFamilyCacheStays() = runTest {
        val refusals = listOf<suspend (RetrofitChatRepository) -> Any>(
            { it.directConversation(FAMILY, "peer") },
            { it.messages("dm-1", cursor = null) },
            { it.messages("dm-1", cursor = "cursor-1") },
            { it.send("dm-1", "c-3", "hello") },
        )
        refusals.forEach { refuse ->
            val repository = repository()
            val group = repository.groupConversation(FAMILY).successValue()
            repository.openDirect()
            service.status = 404
            refuse(repository)
            service.status = 200

            service.offline = true
            assertTrue(repository.directConversation(FAMILY, "peer", orCached = true) is ApiResult.Failure)
            assertTrue(dao.messages("dm-1").isEmpty())
            assertEquals(group, repository.groupConversation(FAMILY).successValue())
            assertTrue(purger.purgedFamilies.isEmpty())
            service.offline = false
        }
    }

    @Test fun aPeerWhoLeftTheCachedFamilyAndRejoinedKeepsTheOldDirectChatClosedOffline() = runTest {
        val repository = repository()
        repository.openDirect()
        dao.replaceMembers(FAMILY, listOf(PEER), MEMBERS_SYNC)
        assertEquals(2, dao.messages("dm-1").size)
        dao.replaceMembers(FAMILY, emptyList(), MEMBERS_SYNC)
        dao.replaceMembers(FAMILY, listOf(PEER), MEMBERS_SYNC)

        service.offline = true
        assertTrue(repository.directConversation(FAMILY, "peer", orCached = true) is ApiResult.Failure)
        assertTrue(dao.messages("dm-1").isEmpty())
    }

    @Test fun aPageAnsweredAfterTheDirectChatWasForgottenIsNotCached() = runTest {
        val repository = repository()
        repository.openDirect()
        val gate = CompletableDeferred<Unit>().also { service.messagesGate = it }
        val loading = async { repository.messages("dm-1", cursor = null) }
        runCurrent()
        service.status = 404
        repository.directConversation(FAMILY, "peer")
        service.status = 200
        gate.complete(Unit)
        loading.await()

        assertTrue(dao.messages("dm-1").isEmpty())
    }

    @Test fun notFoundPurgesTheFamilyChat() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.status = 404

        assertEquals(ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND")), repository.messages(conversation.id, null, refresh = true))
        assertEquals(listOf(FAMILY), purger.purgedFamilies)
        assertTrue(dao.messageRows.isEmpty())
        assertTrue(dao.conversationRows.isEmpty())
    }

    @Test fun serverFaultKeepsTheCachedChat() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.status = 500

        assertEquals(2, repository.messages(conversation.id, null, refresh = true).successValue().items.size)
        assertTrue(purger.purgedFamilies.isEmpty())
    }

    @Test fun aPhotoRefusedForItsMediaKeepsTheFamilyData() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        service.status = 404 // the media expired as an orphan; the family is still there

        assertTrue(repository.sendPhoto(conversation.id, "c-3", "media-1") is ApiResult.Failure)

        assertTrue(purger.purgedFamilies.isEmpty())
        assertEquals(2, dao.messageRows.size)
    }

    @Test fun sentMessageIsNotCachedOnItsOwn() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)

        repository.send(conversation.id, "c-3", "hello")
        assertEquals(listOf("c-2", "c-1"), dao.messages(conversation.id).map { it.clientMessageId })
    }

    @Test fun sendAnsweredAfterARemovalPurgeDoesNotRefillTheCache() = runTest {
        val repository = repository()
        val conversation = repository.groupConversation(FAMILY).successValue()
        repository.messages(conversation.id, cursor = null)
        val gate = CompletableDeferred<Unit>().also { service.sendGate = it }

        val sending = async { repository.send(conversation.id, "c-3", "hello") }
        runCurrent()
        purger.purgeFamily(FAMILY)
        gate.complete(Unit)
        sending.await()

        assertTrue(dao.messageRows.isEmpty())
    }

    @Test fun markReadPostsToTheConversationAndReportsARefusal() = runTest {
        assertEquals(ApiResult.Success(Unit), repository().markRead(CONVERSATION))
        assertEquals(listOf(CONVERSATION), service.readCalls)

        service.status = 404
        assertTrue(repository().markRead(CONVERSATION) is ApiResult.Failure)
    }

    private class FakeChatService : ChatService {
        var offline = false
        var status = 200
        var messageCalls = 0
        var newest = listOf(message("m-2", "c-2", "2026-12-01T00:02:00Z"), message("m-1", "c-1", "2026-12-01T00:01:00Z"))
        var newestCursor: String? = "cursor-1"
        var older = MessagePageDto(emptyList(), null)
        var lastRequest: SendMessageRequest? = null
        var sendGate: CompletableDeferred<Unit>? = null
        var messagesGate: CompletableDeferred<Unit>? = null

        override suspend fun groupConversation(familyId: String): Response<ConversationDto> {
            if (offline) throw IOException("Synthetic offline")
            if (status != 200) return error(status)
            return Response.success(ConversationDto(CONVERSATION, familyId, "GROUP", "2026-11-30T00:00:00Z"))
        }

        var directId = "dm-1"
        override suspend fun directConversation(familyId: String, request: OpenDirectConversationRequest): Response<DirectConversationDto> {
            if (offline) throw IOException("Synthetic offline")
            if (status != 200) return error(status)
            return Response.success(DirectConversationDto(directId, familyId, "DIRECT", "2026-11-30T00:00:00Z", request.userId))
        }

        override suspend fun messages(conversationId: String, cursor: String?, limit: Int?): Response<MessagePageDto> {
            messageCalls++
            messagesGate?.await()
            if (offline) throw IOException("Synthetic offline")
            if (status != 200) return error(status)
            return Response.success(if (cursor == null) MessagePageDto(newest.map { it.copy(conversationId = conversationId) }, newestCursor) else older)
        }

        override suspend fun send(conversationId: String, request: SendMessageRequest, session: AccessToken?): Response<MessageDto> {
            sendGate?.await()
            if (offline) throw IOException("Synthetic offline")
            if (status != 200) return error(status)
            lastRequest = request
            val sent = MessageDto(
                "m-3", conversationId, "me", request.clientMessageId, request.type ?: "TEXT",
                request.body, "2026-12-01T00:03:00Z", request.location, request.mediaId,
            )
            newest = listOf(sent) + newest
            return Response.success(sent)
        }

        val readCalls = mutableListOf<String>()
        override suspend fun markRead(conversationId: String): Response<Unit> {
            readCalls += conversationId
            return if (status == 200) Response.success(204, null as Unit?) else error(status)
        }

        private fun <T> error(status: Int): Response<T> = Response.error(status, (if (status == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
    }

    private class FakeProfile : ProfileService {
        var offline = false
        var calls = 0
        override suspend fun me(): Response<OwnProfileDto> {
            calls++
            if (offline) throw IOException("Synthetic offline")
            return Response.success(OwnProfileDto("me", "me@example.test", "Me"))
        }
    }

    private companion object {
        val PEER = CachedFamilyMemberEntity("family-1", "peer", "Peer", "MEMBER", 0)
        val MEMBERS_SYNC = SyncMetadataEntity("members:family-1", "family-1", 0)
        const val FAMILY = "family-1"
        const val CONVERSATION = "conv-1"

        fun message(id: String, clientId: String, createdAt: String) =
            MessageDto(id, CONVERSATION, "user-b", clientId, "TEXT", "text $id", createdAt)
    }
}
