package com.familyconnect.app.repository.chatrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ConversationResponse
import com.familyconnect.app.dto.FamilyMemberResponse
import com.familyconnect.app.dto.MyFamilyResponse
import com.familyconnect.app.core.session.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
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

    @Test fun aDirectConversationHasNoGroupNames() = runTest {
        val repository = ChatRepositoryImpl(FakeApi())
        assertNull((repository.groupMemberNames("dm-1") as ApiResult.Success).value)
    }

    @Test fun signingOutClearsTheMemberAndGroupCaches() = runTest {
        val api = FakeApi()
        val repository = ChatRepositoryImpl(api)
        val session = MutableStateFlow<SessionState>(SessionState.SignedIn)
        ChatSessionCleanup(repository, session, backgroundScope).start()
        runCurrent()
        repository.members("home")
        repository.groupConversationId("home")
        api.calls.clear()
        repository.groupMemberNames("group-home")
        assertEquals(emptyList<String>(), api.calls)

        session.value = SessionState.SignedOut
        runCurrent()
        session.value = SessionState.SignedIn
        runCurrent()
        repository.groupMemberNames("group-home")
        assertEquals(listOf("families", "group:home", "members:home"), api.calls)
    }
}
