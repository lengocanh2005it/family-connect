package com.familyconnect.app.ui.settings

import app.cash.turbine.test
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.testing.FakeAuthRepository
import com.familyconnect.app.testing.FakeShareSessionRepository
import java.time.Instant
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DeletionRequestDto
import com.familyconnect.app.dto.MyActiveShareDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import com.familyconnect.app.dto.PrivacyViewerDto
import com.familyconnect.app.repository.privacyrepository.PrivacyOverview
import com.familyconnect.app.repository.privacyrepository.PrivacyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val auth = FakeAuthRepository()
    private val privacy = FakePrivacyRepository()
    private val shares = FakeShareSessionRepository()
    private fun vm() = SettingsViewModel(auth, shares, privacy)
    private fun SettingsViewModel.content() = (state.value as SettingsUiState.Ready).content

    @Test fun signOutDelegatesOnceAndDisablesDuplicateRequests() = runTest(dispatcher) {
        val vm = vm()
        vm.signingOut.test {
            assertEquals(false, awaitItem())
            vm.signOut()
            assertEquals(true, awaitItem())
            vm.signOut()
            advanceUntilIdle()
            expectNoEvents()
            assertEquals(1, auth.signOutCalls)
        }
    }

    @Test fun signOutStopsTheActiveShareBeforeEndingTheSession() = runTest(dispatcher) {
        val shares = FakeShareSessionRepository(saved = ActiveShare("share-1", "u1", "family-1", Instant.parse("2030-01-01T00:00:00Z")))
        shares.restore()
        var stoppedBeforeSignOut: Boolean? = null
        val auth = object : com.familyconnect.app.repository.authrepository.AuthRepository by FakeAuthRepository() {
            override fun signOut() {
                stoppedBeforeSignOut = shares.log == listOf("stopForSignOut") && shares.activeShare.value == null
            }
        }
        SettingsViewModel(auth, shares, FakePrivacyRepository()).signOut()
        advanceUntilIdle()
        assertEquals(true, stoppedBeforeSignOut)
        assertNull(shares.saved)
    }

    @Test fun showsMyNameSharesViewersAndFamilies() = runTest(dispatcher) {
        val vm = vm()
        vm.state.test {
            assertEquals(SettingsUiState.Loading, awaitItem())
            val content = (awaitItem() as SettingsUiState.Ready).content
            assertEquals("Lan", content.displayName)
            assertEquals(listOf("Mai"), content.shares.single().viewers.map { it.displayName })
            assertEquals("family-1", content.families.single().id)
        }
    }

    @Test fun loadFailureCanBeRetried() = runTest(dispatcher) {
        privacy.overviewResult = ApiResult.Failure(ApiError.Network)
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.state.value is SettingsUiState.Failed)
        privacy.overviewResult = ApiResult.Success(privacy.overview)
        vm.load()
        advanceUntilIdle()
        assertEquals("Lan", vm.content().displayName)
    }

    @Test fun editNameTrimsSavesAndShowsTheServerName() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.startEditingName()
        vm.updateNameDraft("  Lan Anh  ")
        vm.saveName()
        advanceUntilIdle()
        assertEquals(listOf("Lan Anh"), privacy.renames)
        assertEquals("Lan Anh", vm.content().displayName)
        assertNull(vm.content().nameEdit)
    }

    @Test fun blankOrTooLongNameIsNotSent() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.startEditingName()
        vm.updateNameDraft("   ")
        vm.saveName()
        assertEquals("Use 1 to 60 characters.", vm.content().nameEdit?.error)
        vm.updateNameDraft("x".repeat(61))
        vm.saveName()
        advanceUntilIdle()
        assertTrue(privacy.renames.isEmpty())
    }

    @Test fun failedRenameKeepsTheDraftWithAnError() = runTest(dispatcher) {
        privacy.renameResult = { ApiResult.Failure(ApiError.Network) }
        val vm = vm()
        advanceUntilIdle()
        vm.startEditingName()
        vm.updateNameDraft("Lan Anh")
        vm.saveName()
        advanceUntilIdle()
        assertEquals("Lan Anh", vm.content().nameEdit?.draft)
        assertEquals("Name not saved: no connection. Try again.", vm.content().nameEdit?.error)
        assertEquals("Lan", vm.content().displayName)
    }

    @Test fun stopAllSharingStopsEveryListedShareAndReloads() = runTest(dispatcher) {
        privacy.overview = privacy.overview.copy(shares = listOf(share("s1"), share("s2")))
        val vm = vm()
        advanceUntilIdle()
        privacy.overview = privacy.overview.copy(shares = emptyList())
        vm.stopAllSharing()
        advanceUntilIdle()
        assertEquals(listOf(listOf("s1", "s2")), privacy.stopped)
        assertTrue(vm.content().shares.isEmpty())
        assertNull(vm.content().stopError)
    }

    @Test fun failedStopKeepsTheSharesAndSaysSo() = runTest(dispatcher) {
        privacy.stopResult = ApiResult.Failure(ApiError.Network)
        val vm = vm()
        advanceUntilIdle()
        vm.stopAllSharing()
        advanceUntilIdle()
        assertEquals(1, vm.content().shares.size)
        assertEquals("Sharing not stopped: no connection. Try again.", vm.content().stopError)
    }

    @Test fun deletionRequestIsSentOnceAndSurvivesAReload() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.requestDeletion()
        vm.requestDeletion()
        advanceUntilIdle()
        assertEquals(1, privacy.deletionCalls)
        assertEquals(DeletionState.Requested("2026-12-01T10:00:00Z"), vm.content().deletion)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(DeletionState.Requested("2026-12-01T10:00:00Z"), vm.content().deletion)
        vm.requestDeletion()
        advanceUntilIdle()
        assertEquals(1, privacy.deletionCalls)
    }

    @Test fun failedDeletionRequestCanBeSentAgain() = runTest(dispatcher) {
        privacy.deletionResult = ApiResult.Failure(ApiError.Network)
        val vm = vm()
        advanceUntilIdle()
        vm.requestDeletion()
        advanceUntilIdle()
        assertTrue(vm.content().deletion is DeletionState.Failed)
        privacy.deletionResult = ApiResult.Success(DeletionRequestDto("d1", "PENDING", "2026-12-01T10:00:00Z"))
        vm.requestDeletion()
        advanceUntilIdle()
        assertEquals(2, privacy.deletionCalls)
        assertTrue(vm.content().deletion is DeletionState.Requested)
    }

    @Test fun viewersTextNeverHidesWhoCanSee() {
        assertEquals("Mai can see it", viewersText(share("s1")))
        assertEquals(
            "No one else is in this family yet. New members will see it.",
            viewersText(share("s1").copy(viewers = emptyList())),
        )
    }
}

private fun share(id: String) = MyActiveShareDto(
    shareId = id,
    familyId = "family-1",
    familyName = "Test family",
    visibilityMode = "FAMILY",
    startedAt = "2026-12-01T09:00:00Z",
    expiresAt = "2026-12-01T10:00:00Z",
    viewers = listOf(PrivacyViewerDto("u2", "Mai")),
)

private class FakePrivacyRepository : PrivacyRepository {
    var overview = PrivacyOverview(
        OwnProfileDto("u1", "lan@example.test", "Lan"),
        listOf(share("s1")),
        listOf(MyFamilyDto("family-1", "Test family", "OWNER")),
    )
    var overviewResult: ApiResult<PrivacyOverview>? = null
    val renames = mutableListOf<String>()
    var renameResult: (String) -> ApiResult<OwnProfileDto> = { ApiResult.Success(overview.profile.copy(displayName = it)) }
    val stopped = mutableListOf<List<String>>()
    var stopResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var deletionCalls = 0
    var deletionResult: ApiResult<DeletionRequestDto> = ApiResult.Success(DeletionRequestDto("d1", "PENDING", "2026-12-01T10:00:00Z"))

    override suspend fun overview() = overviewResult ?: ApiResult.Success(overview)

    override suspend fun rename(displayName: String): ApiResult<OwnProfileDto> {
        renames += displayName
        return renameResult(displayName)
    }

    override suspend fun stopAll(shareIds: List<String>): ApiResult<Unit> {
        stopped += shareIds
        return stopResult
    }

    override suspend fun requestDeletion(): ApiResult<DeletionRequestDto> {
        deletionCalls += 1
        return deletionResult
    }
}
