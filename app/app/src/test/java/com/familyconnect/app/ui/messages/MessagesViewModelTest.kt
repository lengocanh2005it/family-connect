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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeFamilies(var result: ApiResult<List<MyFamily>>) : FamilyRepository {
    override suspend fun create(name: String, requestId: String): ApiResult<Family> = error("unused")
    var gate: CompletableDeferred<Unit>? = null
    override suspend fun list(): ApiResult<List<MyFamily>> {
        gate?.await()
        return result
    }
    override suspend fun members(familyId: String): ApiResult<List<FamilyMember>> = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private val families = FakeFamilies(
        ApiResult.Success(listOf(MyFamily("family-1", "Nguyễn Home", FamilyRole.OWNER), MyFamily("family-2", "Grandparents", FamilyRole.MEMBER))),
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun groupsTabListsOneGroupChatPerFamilyKeyedByFamilyId() {
        val vm = MessagesViewModel(SavedStateHandle(), families)

        assertEquals(listOf("family-1", "family-2"), vm.conversations.value.map { it.id })
        assertEquals(listOf("Nguyễn Home", "Grandparents"), vm.conversations.value.map { it.name })
        assertTrue(vm.conversations.value.all { it.isGroup })
    }

    @Test
    fun directTabIsEmptyUntilDirectMessagesExist() {
        val vm = MessagesViewModel(SavedStateHandle(), families)

        vm.selectGroups(false)

        assertTrue(vm.conversations.value.isEmpty())
    }

    @Test
    fun queryFiltersCaseInsensitivelyAndClearingRestores() {
        val vm = MessagesViewModel(SavedStateHandle(), families)

        vm.updateQuery("GRAND")
        assertEquals(listOf("family-2"), vm.conversations.value.map { it.id })
        vm.updateQuery("nobody")
        assertTrue(vm.conversations.value.isEmpty())
        vm.updateQuery("")
        assertEquals(2, vm.conversations.value.size)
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
        assertEquals(2, vm.conversations.value.size)
    }

    @Test
    fun recreationKeepsFiltersAndFreshInstanceStartsWithDefaults() {
        val state = SavedStateHandle()
        MessagesViewModel(state, families).apply {
            selectGroups(false)
            updateQuery("Home")
        }

        val restored = MessagesViewModel(state, families)
        assertFalse(restored.groups.value)
        assertEquals("Home", restored.query.value)
        val fresh = MessagesViewModel(SavedStateHandle(), families)
        assertTrue(fresh.groups.value)
        assertEquals("", fresh.query.value)
    }
}
