package com.familyconnect.app.ui.family

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.FamilyRepository
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyDirectoryViewModelTest {
    @Before fun setMain() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun refreshClearsMembersWhenTheOpenFamilyBecomesUnavailable() = runTest {
        val family = MyFamily("family-b", "Family B", FamilyRole.OWNER)
        val owner = FamilyMember("profile-a", "Owner A", FamilyRole.OWNER)
        val visited = mutableListOf<String>()
        var result: ApiResult<List<FamilyMember>> = ApiResult.Success(listOf(owner))
        val repository = object : FamilyRepository {
            override suspend fun list(networkOnly: Boolean) = ApiResult.Success(listOf(family))
            override suspend fun create(name: String, requestId: String) = error("Unexpected creation")
            override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
                visited += familyId
                return result
            }
        }
        val vm = FamilyDirectoryViewModel(SavedStateHandle(mapOf("familyId" to family.id)), repository)
        vm.state.test {
            val members = FamilyDirectoryState.Members(family, listOf(owner))
            assertEquals(FamilyDirectoryState.Loading(), awaitItem())
            assertEquals(members, awaitItem())
            result = ApiResult.Failure(ApiError.Network)
            vm.load()
            assertEquals(FamilyDirectoryState.Loading(members), awaitItem())
            assertEquals(FamilyDirectoryState.Error(members), awaitItem())
            result = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
            vm.load()
            assertEquals(FamilyDirectoryState.Loading(members), awaitItem())
            assertEquals(FamilyDirectoryState.Unavailable, awaitItem())
        }
        assertEquals(listOf("family-b", "family-b", "family-b"), visited)
    }

    @Test fun manualRefreshRechecksFamilyMembershipBeforeLoadingMembers() = runTest {
        val family = MyFamily("family-b", "Family B", FamilyRole.OWNER)
        val repository = object : FamilyRepository {
            var memberCalls = 0
            override suspend fun list(networkOnly: Boolean) =
                ApiResult.Success(if (networkOnly) emptyList() else listOf(family))
            override suspend fun create(name: String, requestId: String) = error("Unexpected creation")
            override suspend fun members(familyId: String, refresh: Boolean): ApiResult<List<FamilyMember>> {
                memberCalls++
                return ApiResult.Success(emptyList())
            }
        }
        val vm = FamilyDirectoryViewModel(SavedStateHandle(mapOf("familyId" to family.id)), repository)
        runCurrent()
        assertEquals(FamilyDirectoryState.Members(family, emptyList()), vm.state.value)

        vm.load()
        runCurrent()

        assertEquals(FamilyDirectoryState.Unavailable, vm.state.value)
        assertEquals(1, repository.memberCalls)
    }
}
