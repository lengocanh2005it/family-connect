package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.dto.MessageChangesResponse
import com.familyconnect.app.dto.MessagePageResponse
import com.familyconnect.app.dto.SyncTombstone
import com.familyconnect.app.testing.MutableClock
import com.familyconnect.app.testing.inMemoryDatabase
import com.familyconnect.app.testing.message
import java.time.Duration
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatRepositoryImplTest {
    private val db = inMemoryDatabase()
    private val clock = MutableClock()

    @After fun closeDb() = db.close()

    private fun repository(api: ChatApi) = ChatRepositoryImpl(api, db.cacheDao(), clock)

    /** Two families, each with its group chat; counts the calls the repository makes. */
    private class FakeApi : ChatApi {
        val calls = mutableListOf<String>()

        /** When set, every call fails like a device without network. */
        var failure: ApiError? = null
        private fun <T> answer(call: String, value: () -> ApiResult<T>): ApiResult<T> {
            calls += call
            return failure?.let { ApiResult.Failure(it) } ?: value()
        }
        var members = mapOf(
            "home" to listOf(FamilyMemberResponse("anh", "Anh", "OWNER")),
            "work" to listOf(FamilyMemberResponse("bao", "Bảo", "OWNER")),
        )

        override suspend fun families() = answer("families") {
            ApiResult.Success(listOf(MyFamilyResponse("home", "Home", "OWNER"), MyFamilyResponse("work", "Work", "MEMBER")))
        }

        override suspend fun members(familyId: String) = answer("members:$familyId") { ApiResult.Success(members.getValue(familyId)) }

        override suspend fun groupConversation(familyId: String) = answer("group:$familyId") {
            ApiResult.Success(ConversationResponse("group-$familyId", familyId, "GROUP", "2026-12-01T10:00:00Z"))
        }

        override suspend fun me() = answer("me") { ApiResult.Success(com.familyconnect.app.dto.OwnProfileResponse("me", "me@example.com", "Me")) }

        var history = MessagePageResponse(listOf(message("a", "2026-12-01T09:00:00Z", senderId = "me")), null)
        override suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?) =
            answer("messages:$conversationId") { ApiResult.Success(history) }

        override suspend fun messageChanges(conversationId: String, since: String?, limit: Int?) =
            answer("changes:$conversationId") { ApiResult.Success(MessageChangesResponse(emptyList(), emptyList(), "c", false)) }
        override suspend fun directConversations(familyId: String) = error("unused")
        override suspend fun openDirectConversation(familyId: String, userId: String) = error("unused")
        override suspend fun sendMessage(conversationId: String, request: com.familyconnect.app.dto.SendMessageRequest) = error("unused")
        override suspend fun uploadMedia(familyId: String, bytes: ByteArray, mimeType: String) =
            ApiResult.Success(com.familyconnect.app.dto.MediaResponse("media-1", familyId, "me", mimeType, bytes.size.toLong(), 1, 1, "2026-12-01T10:00:00Z"))
                .also { calls += "upload:$familyId" }
        override suspend fun media(mediaId: String) = ApiResult.Success(byteArrayOf(9)).also { calls += "media:$mediaId" }
    }

    @Test fun groupNamesComeFromTheMembersTheMessagesTabCached() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.groupConversationId("work")
        repository.members("work")
        api.calls.clear()

        assertEquals(ApiResult.Success(mapOf("bao" to "Bảo")), repository.groupMemberNames("group-work"))
        assertEquals(emptyList<String>(), api.calls)
    }

    @Test fun findsTheFamilyOfAGroupOpenedFromTheInboxAndCachesIt() = runTest {
        val api = FakeApi()
        val repository = repository(api)

        assertEquals(ApiResult.Success(mapOf("bao" to "Bảo")), repository.groupMemberNames("group-work"))
        assertEquals(listOf("families", "group:home", "group:work", "members:work"), api.calls)
        api.calls.clear()
        repository.groupMemberNames("group-work")
        assertEquals(emptyList<String>(), api.calls)
    }

    @Test fun refreshRefetchesTheMembers() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.groupMemberNames("group-home")
        api.members = api.members + ("home" to api.members.getValue("home") + FamilyMemberResponse("chi", "Chi", "MEMBER"))

        val names = repository.groupMemberNames("group-home", refresh = true)

        assertEquals(ApiResult.Success(mapOf("anh" to "Anh", "chi" to "Chi")), names)
    }

    @Test fun aPhotoIsUploadedToTheFamilyOfTheGroupChat() = runTest {
        val api = FakeApi()
        val repository = repository(api)

        val uploaded = repository.uploadPhoto("group-work", byteArrayOf(1))

        assertEquals(ApiResult.Success("media-1"), uploaded)
        assertEquals("upload:work", api.calls.last())
    }

    @Test fun aFetchedPhotoIsServedFromMemoryNextTime() = runTest {
        val api = FakeApi()
        val repository = repository(api)

        repository.photo("media-1")
        val again = repository.photo("media-1") as ApiResult.Success

        assertEquals(listOf<Byte>(9), again.value.toList())
        assertEquals(listOf("media:media-1"), api.calls.filter { it.startsWith("media:") })
    }

    @Test fun aDirectConversationHasNoGroupNames() = runTest {
        val repository = repository(FakeApi())
        assertNull((repository.groupMemberNames("dm-1") as ApiResult.Success).value)
    }

    @Test fun offlineReadsAnswerFromWhatWasCachedOnline() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.myUserId()
        repository.families()
        repository.members("home")
        repository.messages(CONVERSATION_ID, null)

        api.failure = ApiError.Network

        assertEquals(ApiResult.Success("me"), repository.myUserId())
        assertEquals(listOf("home", "work"), (repository.families() as ApiResult.Success).value.map { it.id })
        assertEquals(listOf("anh"), (repository.members("home") as ApiResult.Success).value.map { it.userId })
        assertEquals(listOf("a"), repository.cachedMessages(CONVERSATION_ID).map { it.id })
    }

    @Test fun offlineWithNothingCachedIsStillAFailure() = runTest {
        val api = FakeApi().apply { failure = ApiError.Network }
        assertEquals(ApiResult.Failure(ApiError.Network), repository(api).members("home"))
    }

    @Test fun aServerErrorIsNotHiddenByTheCache() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.members("home")
        api.failure = ApiError.Unexpected(500, null)

        assertEquals(ApiResult.Failure(ApiError.Unexpected(500, null)), repository.members("home"))
    }

    @Test fun groupNamesAreRefetchedOnceTheyAreOlderThanTheTtl() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.groupMemberNames("group-home")
        api.calls.clear()

        clock.now = clock.now.plus(Duration.ofMinutes(9))
        repository.groupMemberNames("group-home")
        assertEquals(emptyList<String>(), api.calls)

        clock.now = clock.now.plus(Duration.ofMinutes(2))
        repository.groupMemberNames("group-home")
        assertEquals(listOf("members:home"), api.calls)
    }

    @Test fun aSyncPageAndItsCursorAreSavedTogether() = runTest {
        val repository = repository(FakeApi())
        repository.saveSyncPage(CONVERSATION_ID, listOf(message("a", "2026-12-01T09:00:00Z"), message("b", "2026-12-01T09:00:01Z")), emptySet(), "c1")
        repository.saveSyncPage(CONVERSATION_ID, listOf(message("c", "2026-12-01T09:00:02Z")), setOf("a", "unknown"), "c2")

        assertEquals(listOf("b", "c"), repository.cachedMessages(CONVERSATION_ID).map { it.id })
        assertEquals("c2", repository.syncCursor(CONVERSATION_ID))

        repository.dropSyncCursor(CONVERSATION_ID)
        assertNull(repository.syncCursor(CONVERSATION_ID))
    }

    @Test fun aConversationTheCallerCannotReadAnyMoreIsForgotten() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.saveSyncPage(CONVERSATION_ID, listOf(message("a", "2026-12-01T09:00:00Z")), emptySet(), "c1")
        api.failure = ApiError.Unexpected(404, "NOT_FOUND")

        repository.messageChanges(CONVERSATION_ID, "c1")

        assertEquals(emptyList<String>(), repository.cachedMessages(CONVERSATION_ID).map { it.id })
        assertNull(repository.syncCursor(CONVERSATION_ID))
    }

    @Test fun removalFromAFamilyDeletesItsCachedMembersChatsAndCursors() = runTest {
        val api = FakeApi()
        val repository = repository(api)
        repository.groupConversationId("home")
        repository.members("home")
        repository.saveSyncPage("group-home", listOf(message("a", "2026-12-01T09:00:00Z")), emptySet(), "c1")
        repository.members("work")

        api.failure = ApiError.Unexpected(404, "NOT_FOUND")
        repository.members("home")
        api.failure = ApiError.Network

        assertEquals(ApiResult.Failure(ApiError.Network), repository.members("home"))
        assertEquals(emptyList<String>(), repository.cachedMessages("group-home").map { it.id })
        assertNull(repository.syncCursor("group-home"))
        assertEquals(listOf("bao"), (repository.members("work") as ApiResult.Success).value.map { it.userId })
    }

    @Test fun theNewestPageAndCatchUpsStampWhenTheServerLastAnswered() = runTest {
        val repository = repository(FakeApi())
        assertNull(repository.cacheSavedAt(CONVERSATION_ID))

        repository.messages(CONVERSATION_ID, null)
        assertEquals(clock.now, repository.cacheSavedAt(CONVERSATION_ID))

        clock.now = clock.now.plus(Duration.ofMinutes(5))
        repository.saveSyncPage(CONVERSATION_ID, emptyList(), emptySet(), "c1")
        assertEquals(clock.now, repository.cacheSavedAt(CONVERSATION_ID))
        assertEquals("c1", repository.syncCursor(CONVERSATION_ID))

        // Touching the time keeps the cursor.
        repository.messages(CONVERSATION_ID, null)
        assertEquals("c1", repository.syncCursor(CONVERSATION_ID))
    }

    private companion object {
        const val CONVERSATION_ID = "conversation-1"
    }
}
