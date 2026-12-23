package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateGroupViewModelTest {
    @Before fun setMain() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun timeoutAndRecreationKeepTheOriginalRequest() = runTest {
        val saved = SavedStateHandle()
        val repository = FakeFamilyRepository()
        val vm = CreateGroupViewModel(saved, repository)
        vm.updateName(" Nhà mình ")
        vm.state.test {
            assertEquals(CreateFamilyState.Editing, awaitItem())
            vm.submit()
            vm.submit()
            assertEquals(CreateFamilyState.Submitting, awaitItem())
            assertEquals(CreateFamilyState.Uncertain, awaitItem())
        }

        val restored = CreateGroupViewModel(saved, repository)
        restored.updateName("Changed")
        repository.result = ApiResult.Success(Family("family-a", "Nhà mình"))
        restored.state.test {
            assertEquals(CreateFamilyState.Uncertain, awaitItem())
            restored.submit()
            assertEquals(CreateFamilyState.Submitting, awaitItem())
            assertEquals(CreateFamilyState.Created("family-a"), awaitItem())
        }
        assertEquals(2, repository.requests.size)
        assertEquals("Nhà mình", repository.requests.first().first)
        assertEquals(repository.requests.first(), repository.requests.last())
    }

    @Test fun explicitlyStartingAgainUsesANewRequestId() = runTest {
        val repository = FakeFamilyRepository()
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("Home")
        vm.state.test {
            awaitItem()
            vm.submit()
            awaitItem()
            assertEquals(CreateFamilyState.Uncertain, awaitItem())
            vm.startAgain()
            assertEquals(CreateFamilyState.Editing, awaitItem())
            vm.submit()
            awaitItem()
            assertEquals(CreateFamilyState.Uncertain, awaitItem())
        }
        assertEquals(2, repository.requests.size)
        assertNotEquals(repository.requests.first().second, repository.requests.last().second)
    }

    @Test fun alreadyInFamilyExplainsThatTheExistingFamilyMustBeOpened() = runTest {
        val repository = FakeFamilyRepository().apply {
            result = ApiResult.Failure(ApiError.Unexpected(409, "ALREADY_IN_FAMILY"))
        }
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("Home")
        vm.state.test {
            assertEquals(CreateFamilyState.Editing, awaitItem())
            vm.submit()
            assertEquals(CreateFamilyState.Submitting, awaitItem())
            assertEquals(
                CreateFamilyState.Rejected(
                    UiText(R.string.create_family_already_in_family),
                    returnToFamily = true,
                ),
                awaitItem(),
            )
        }
    }

    @Test fun invalidNameUsesTheAppMessage() = runTest {
        val repository = FakeFamilyRepository().apply {
            result = ApiResult.Failure(ApiError.Validation("server detail"))
        }
        val vm = CreateGroupViewModel(SavedStateHandle(), repository)
        vm.updateName("Home")
        vm.state.test {
            assertEquals(CreateFamilyState.Editing, awaitItem())
            vm.submit()
            assertEquals(CreateFamilyState.Submitting, awaitItem())
            assertEquals(CreateFamilyState.Rejected(UiText(R.string.create_family_invalid_name)), awaitItem())
        }
    }

    @Test fun invalidLocalNameUsesTheLengthMessage() = runTest {
        val vm = CreateGroupViewModel(SavedStateHandle(), FakeFamilyRepository())
        vm.updateName(" ")
        vm.state.test {
            assertEquals(CreateFamilyState.Editing, awaitItem())
            vm.submit()
            assertEquals(CreateFamilyState.Rejected(UiText(R.string.create_family_name_length)), awaitItem())
        }
    }

    private class FakeFamilyRepository : FamilyRepository {
        val requests = mutableListOf<Pair<String, String>>()
        var result: ApiResult<Family> = ApiResult.Failure(ApiError.Network)

        override suspend fun create(name: String, requestId: String): ApiResult<Family> {
            requests += name to requestId
            return result
        }

        override suspend fun list(networkOnly: Boolean) = error("Unexpected family list request")
        override suspend fun members(familyId: String, refresh: Boolean) = error("Unexpected member list request")
        override suspend fun leave(familyId: String, requestId: String, transferToUserId: String?): ApiResult<Unit> = error("Unexpected leave request")
        override suspend fun dissolve(familyId: String, requestId: String): ApiResult<Unit> = error("Unexpected dissolve request")
        override suspend fun removeMember(familyId: String, userId: String, requestId: String): ApiResult<Unit> = error("Unexpected remove request")
    }
}
