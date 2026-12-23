package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.DirectConversationDto
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.Conversation
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ME = "user-me"

private val MEMBERS = listOf(
    FamilyMember(ME, "Văn Bảo", FamilyRole.OWNER),
    FamilyMember("user-tuan", "Tuấn Anh", FamilyRole.MEMBER),
    FamilyMember("user-ngoc", "Ngọc Anh", FamilyRole.MEMBER),
)

private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
    var gate: CompletableDeferred<Unit>? = null
    var members: ApiResult<List<FamilyMember>> = ApiResult.Success(MEMBERS)

    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    var listCalls = 0
    override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> {
        listCalls++
        gate?.await()
        return result
    }
    var membersGate: CompletableDeferred<Unit>? = null
    /** What the offline cache still holds; like the real repository, only a refresh skips it. */
    var cachedMembers: ApiResult<List<FamilyMember>>? = null
    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
        membersGate?.await()
        return cachedMembers?.takeIf { !refresh } ?: members
    }
    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
}

/** Only answers who the caller is; the Messages sheet never opens a conversation itself. */
private class FakeMe : ChatRepository {
    override suspend fun myUserId(): ApiResult<String> = ApiResult.Success(ME)
    override suspend fun groupConversation(familyId: String): ApiResult<ConversationDto> = error("unused")
    override suspend fun directConversation(familyId: String, peerUserId: String): ApiResult<DirectConversationDto> =
        error("unused")
    override suspend fun messages(conversationId: String, cursor: String?, refresh: Boolean): ApiResult<MessagePageDto> =
        error("unused")
    override suspend fun sendSnapshot(conversationId: String, clientMessageId: String, location: LocationSnapshotDto): ApiResult<MessageDto> = error("unused")

    override suspend fun sendPhoto(
        conversationId: String, clientMessageId: String, mediaId: String, session: AccessToken?,
    ): ApiResult<MessageDto> = error("unused")

    override suspend fun sendHelp(
        conversationId: String, clientMessageId: String, body: String, location: LocationSnapshotDto?, session: AccessToken?,
    ): ApiResult<MessageDto> = error("unused")
    override suspend fun send(conversationId: String, clientMessageId: String, body: String, session: AccessToken?): ApiResult<MessageDto> =
        error("unused")
    override suspend fun markRead(conversationId: String): ApiResult<Unit> = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private val families = FakeFamilies(
        ApiResult.Success(listOf(MyFamily("family-1", "Nguyễn Home", FamilyRole.OWNER))),
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(state: SavedStateHandle = SavedStateHandle(), repo: FakeFamilies = families) =
        MessagesViewModel(state, repo, FakeMe())

    @Test
    fun aMemberRemovedSinceTheCacheWasFilledIsNotListed() = runTest {
        families.cachedMembers = ApiResult.Success(MEMBERS)
        families.members = ApiResult.Success(MEMBERS.filterNot { it.userId == "user-tuan" })
        val vm = MessagesViewModel(SavedStateHandle(), families, FakeMe())

        assertEquals(listOf("Nguyễn Home", "Ngọc Anh"), vm.conversations.value.map { it.name })
    }

    @Test
    fun listsTheFamilyGroupChatThenADirectMessageWithEachOtherMemberByName() {
        val vm = viewModel()

        assertEquals(MessagesLoad.Loaded, vm.load.value)
        assertEquals(
            listOf(
            Conversation(familyId = "family-1", name = "Nguyễn Home", detail = ""),
            Conversation(familyId = "family-1", name = "Ngọc Anh", detail = "", peerUserId = "user-ngoc"),
            Conversation(familyId = "family-1", name = "Tuấn Anh", detail = "", peerUserId = "user-tuan"),
            ),
            vm.conversations.value,
        )
    }

    @Test
    fun withoutAFamilyThereIsNothingToListAndTheScreenOffersCreateOrJoin() {
        val vm = viewModel(repo = FakeFamilies(ApiResult.Success(emptyList())))

        assertEquals(MessagesLoad.NoFamily, vm.load.value)
        assertTrue(vm.conversations.value.isEmpty())
    }

    @Test
    fun queryFiltersTheGroupAndDirectMessagesCaseInsensitively() {
        val vm = viewModel()

        vm.updateQuery("ANH")
        assertEquals(listOf("user-ngoc", "user-tuan"), vm.conversations.value.map { it.peerUserId })
        vm.updateQuery("home")
        assertEquals(listOf(null), vm.conversations.value.map { it.peerUserId })
        vm.updateQuery("")
        assertEquals(3, vm.conversations.value.size)
    }

    @Test
    fun aFailedMemberListKeepsTheGroupChatAndRetryAddsTheDirectMessages() {
        families.members = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()

        assertEquals(MessagesLoad.Error(UiText(R.string.chat_error_network)), vm.load.value)
        assertEquals(listOf("Nguyễn Home"), vm.conversations.value.map { it.name })

        families.members = ApiResult.Success(MEMBERS)
        vm.retry()

        assertEquals(MessagesLoad.Loaded, vm.load.value)
        assertEquals(3, vm.conversations.value.size)
    }

    @Test
    fun validationErrorsUseTheAppMessageInsteadOfServerText() {
        val failing = FakeFamilies(ApiResult.Success(listOf(MyFamily("family-1", "Home", FamilyRole.OWNER))))
        failing.members = ApiResult.Failure(ApiError.Validation("private server detail"))

        val vm = viewModel(repo = failing)

        assertEquals(MessagesLoad.Error(UiText(R.string.chat_error_validation)), vm.load.value)
    }

    @Test
    fun aReloadDropsDirectMessagesUntilTheMemberListConfirmsThem() {
        val vm = viewModel()
        assertEquals(3, vm.conversations.value.size)

        // Someone may have left meanwhile: a row is only listed from a fresh member list.
        families.members = ApiResult.Failure(ApiError.Network)
        vm.retry()

        assertEquals(listOf("Nguyễn Home"), vm.conversations.value.map { it.name })
    }

    @Test
    fun reopeningTheSheetReloadsSoSomeoneWhoLeftIsNoLongerListed() {
        // The ViewModel outlives the sheet, so each opening must ask again.
        val vm = viewModel()
        vm.onSheetShown()
        assertEquals("the first opening reuses the initial load", 1, families.listCalls)

        families.members = ApiResult.Success(MEMBERS.filter { it.userId != "user-ngoc" })
        vm.onSheetShown()

        assertEquals(listOf("Nguyễn Home", "Tuấn Anh"), vm.conversations.value.map { it.name })
    }

    @Test
    fun aReloadThatOverlapsAStillRunningLoadListsEachMemberOnce() = runTest {
        // Reopening the sheet during a slow load must not append the members twice:
        // duplicate keys crash the conversation list.
        val vm = viewModel()
        val slow = CompletableDeferred<Unit>()
        families.membersGate = slow
        vm.retry() // waits for the member list
        families.membersGate = null
        vm.retry() // finishes first
        slow.complete(Unit) // the older load would now append its members again

        assertEquals(listOf("Nguyễn Home", "Ngọc Anh", "Tuấn Anh"), vm.conversations.value.map { it.name })
    }

    @Test
    fun membersAreSortedByNameWithVietnameseLettersInAlphabeticalPlace() {
        families.members = ApiResult.Success(
            listOf(FamilyMember("user-binh", "Bình", FamilyRole.MEMBER), FamilyMember("user-anh", "Ánh", FamilyRole.MEMBER)),
        )
        val vm = viewModel()

        assertEquals(listOf("Ánh", "Bình"), vm.conversations.value.drop(1).map { it.name })
    }

    @Test
    fun aFailedFamilyLoadReportsAnErrorAndRetryRecovers() = runTest {
        val flaky = FakeFamilies(ApiResult.Failure(ApiError.Network))
        val vm = viewModel(repo = flaky)
        assertTrue(vm.conversations.value.isEmpty())

        vm.load.test {
            assertEquals(MessagesLoad.Error(UiText(R.string.chat_error_network)), awaitItem())
            flaky.result = families.result
            flaky.gate = CompletableDeferred()
            vm.retry()
            assertEquals(MessagesLoad.Loading, awaitItem())
            flaky.gate?.complete(Unit)
            assertEquals(MessagesLoad.Loaded, awaitItem())
        }
        assertEquals(3, vm.conversations.value.size)
    }

    @Test
    fun recreationKeepsTheQueryAndAFreshInstanceStartsEmpty() {
        val state = SavedStateHandle()
        viewModel(state).updateQuery("Home")

        assertEquals("Home", viewModel(state).query.value)
        assertEquals("", viewModel().query.value)
    }
}
