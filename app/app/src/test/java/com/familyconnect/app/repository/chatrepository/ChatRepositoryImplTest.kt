package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MyFamilyResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatRepositoryImplTest {
    /** Two families, each with its group chat; counts the calls the repository makes. */
    private class FakeApi : ChatApi {
        val calls = mutableListOf<String>()
        var members = mapOf(
            "home" to listOf(FamilyMemberResponse("anh", "Anh", "OWNER")),
            "work" to listOf(FamilyMemberResponse("bao", "Bảo", "OWNER")),
        )

        override suspend fun families() = ApiResult.Success(listOf(MyFamilyResponse("home", "Home", "OWNER"), MyFamilyResponse("work", "Work", "MEMBER")))
            .also { calls += "families" }

        override suspend fun members(familyId: String) = ApiResult.Success(members.getValue(familyId)).also { calls += "members:$familyId" }

        override suspend fun groupConversation(familyId: String) =
            ApiResult.Success(ConversationResponse("group-$familyId", familyId, "GROUP", "2026-12-01T10:00:00Z")).also { calls += "group:$familyId" }

        override suspend fun me() = error("unused")
        override suspend fun directConversations(familyId: String) = error("unused")
        override suspend fun openDirectConversation(familyId: String, userId: String) = error("unused")
        override suspend fun sendMessage(conversationId: String, request: com.familyconnect.app.dto.SendMessageRequest) = error("unused")
        override suspend fun listMessages(conversationId: String, cursor: String?, limit: Int?) = error("unused")
        override suspend fun messageChanges(conversationId: String, since: String?, limit: Int?) = error("unused")
        override suspend fun uploadMedia(familyId: String, bytes: ByteArray, mimeType: String) =
            ApiResult.Success(com.familyconnect.app.dto.MediaResponse("media-1", familyId, "me", mimeType, bytes.size.toLong(), 1, 1, "2026-12-01T10:00:00Z"))
                .also { calls += "upload:$familyId" }
        override suspend fun media(mediaId: String) = ApiResult.Success(byteArrayOf(9)).also { calls += "media:$mediaId" }
    }

    @Test fun groupNamesComeFromTheMembersTheMessagesTabCached() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)
        repository.groupConversationId("work")
        repository.members("work")
        api.calls.clear()

        assertEquals(ApiResult.Success(mapOf("bao" to "Bảo")), repository.groupMemberNames("group-work"))
        assertEquals(emptyList<String>(), api.calls)
    }

    @Test fun findsTheFamilyOfAGroupOpenedFromTheInboxAndCachesIt() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)

        assertEquals(ApiResult.Success(mapOf("bao" to "Bảo")), repository.groupMemberNames("group-work"))
        assertEquals(listOf("families", "group:home", "group:work", "members:work"), api.calls)
        api.calls.clear()
        repository.groupMemberNames("group-work")
        assertEquals(emptyList<String>(), api.calls)
    }

    @Test fun refreshRefetchesTheMembers() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)
        repository.groupMemberNames("group-home")
        api.members = api.members + ("home" to api.members.getValue("home") + FamilyMemberResponse("chi", "Chi", "MEMBER"))

        val names = repository.groupMemberNames("group-home", refresh = true)

        assertEquals(ApiResult.Success(mapOf("anh" to "Anh", "chi" to "Chi")), names)
    }

    @Test fun aPhotoIsUploadedToTheFamilyOfTheGroupChat() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)

        val uploaded = repository.uploadPhoto("group-work", byteArrayOf(1))

        assertEquals(ApiResult.Success("media-1"), uploaded)
        assertEquals("upload:work", api.calls.last())
    }

    @Test fun aFetchedPhotoIsServedFromMemoryNextTime() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)

        repository.photo("media-1")
        val again = repository.photo("media-1") as ApiResult.Success

        assertEquals(listOf<Byte>(9), again.value.toList())
        assertEquals(listOf("media:media-1"), api.calls.filter { it.startsWith("media:") })
    }

    @Test fun aDirectConversationHasNoGroupNames() = runTest {
        val repository = ChatRepositoryImpl(FakeApi())
        assertNull((repository.groupMemberNames("dm-1") as ApiResult.Success).value)
    }
}
