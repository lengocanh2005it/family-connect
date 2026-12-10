package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.chat.chatErrorMessage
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

private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    var gate: CompletableDeferred<Unit>? = null
    override suspend fun list(networkOnly: Boolean): ApiResult<List<MyFamily>> {
        gate?.await()
        return result
    }
    override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> = error("unused")
    override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("unused")
    override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("unused")
    override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private val families = FakeFamilies(
        ApiResult.Success(listOf(MyFamily("family-1", "Nguyễn Home", FamilyRole.OWNER))),
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun listsTheGroupChatOfTheCallersOneFamilyKeyedByFamilyId() {
        val vm = MessagesViewModel(SavedStateHandle(), families)

        assertEquals(MessagesLoad.Loaded, vm.load.value)
        val group = vm.conversations.value.single()
        assertEquals("family-1", group.id)
        assertEquals("Nguyễn Home", group.name)
        assertTrue(group.isGroup)
    }

    @Test
    fun withoutAFamilyThereIsNothingToListAndTheScreenOffersCreateOrJoin() {
        val vm = MessagesViewModel(SavedStateHandle(), FakeFamilies(ApiResult.Success(emptyList())))

        assertEquals(MessagesLoad.NoFamily, vm.load.value)
        assertTrue(vm.conversations.value.isEmpty())
    }

    @Test
    fun queryFiltersCaseInsensitivelyAndClearingRestores() {
        val vm = MessagesViewModel(SavedStateHandle(), families)

        vm.updateQuery("HOME")
        assertEquals(listOf("family-1"), vm.conversations.value.map { it.id })
        vm.updateQuery("nobody")
        assertTrue(vm.conversations.value.isEmpty())
        vm.updateQuery("")
        assertEquals(1, vm.conversations.value.size)
    }

    @Test
    fun aFailedFamilyLoadReportsAnErrorAndRetryRecovers() = runTest {
        val flaky = FakeFamilies(ApiResult.Failure(ApiError.Network))
        val vm = MessagesViewModel(SavedStateHandle(), flaky)
        assertTrue(vm.conversations.value.isEmpty())

        vm.load.test {
            assertEquals(MessagesLoad.Error(chatErrorMessage(ApiError.Network)), awaitItem())
            flaky.result = families.result
            flaky.gate = CompletableDeferred()
            vm.retry()
            assertEquals(MessagesLoad.Loading, awaitItem())
            flaky.gate?.complete(Unit)
            assertEquals(MessagesLoad.Loaded, awaitItem())
        }
        assertEquals(1, vm.conversations.value.size)
    }

    @Test
    fun recreationKeepsTheQueryAndAFreshInstanceStartsEmpty() {
        val state = SavedStateHandle()
        MessagesViewModel(state, families).updateQuery("Home")

        assertEquals("Home", MessagesViewModel(state, families).query.value)
        assertEquals("", MessagesViewModel(SavedStateHandle(), families).query.value)
    }
}
