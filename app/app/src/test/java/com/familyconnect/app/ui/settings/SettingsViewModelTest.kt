package com.familyconnect.app.ui.settings

import app.cash.turbine.test
import com.familyconnect.app.api.family.FamilyRole
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.profile.AvatarVersionDto
import com.familyconnect.app.api.profile.DeletionReceiptDto
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.PrivacyOverviewDto
import com.familyconnect.app.api.profile.SettingsRepository
import com.familyconnect.app.core.location.PendingStopAll
import com.familyconnect.app.core.location.ProfileSharingControls
import com.familyconnect.app.core.media.PhotoCrop
import com.familyconnect.app.core.media.UploadPhotoEncoder
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.R
import com.familyconnect.app.testing.FakeAuthRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val auth = FakeAuthRepository()
    private val repository = FakeSettingsRepository()
    private val sharing = FakeSharingControls()
    private val store = FakeSettingsStore()
    private var photo: () -> ByteArray = { byteArrayOf(1, 2) }
    private val encoder = object : UploadPhotoEncoder {
        override suspend fun encode(uri: String, rotation: Int, crop: PhotoCrop?) = photo()
    }
    private fun viewModel() = SettingsViewModel(auth, repository, sharing, store, encoder)
    private val SettingsViewModel.content get() = state.value as SettingsUiState.Content

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun signOutDelegatesOnceAndDisablesDuplicateRequests() = runTest {
        val vm = viewModel()
        vm.signingOut.test {
            assertEquals(false, awaitItem())
            vm.signOut()
            assertEquals(true, awaitItem())
            vm.signOut()
            expectNoEvents()
            assertEquals(1, auth.signOutCalls)
        }
    }

    @Test fun loadsVerifiedOverviewAndCachesIt() = runTest {
        val gate = CompletableDeferred<ApiResult<PrivacyOverviewDto>>()
        repository.privacyCall = { gate.await() }
        val vm = viewModel()
        vm.state.test {
            assertTrue((awaitItem() as SettingsUiState.Content).busy)
            gate.complete(ApiResult.Success(repository.overview))
            val content = awaitItem() as SettingsUiState.Content
            assertTrue(content.verified)
            assertEquals(repository.overview, content.privacy)
            assertEquals(repository.overview, store.saved.privacy)
        }
    }

    @Test fun offlineUsesUnverifiedCacheAndNoCacheShowsNoOverview() = runTest {
        store.saved = SavedSettings(privacy = repository.overview)
        repository.privacyCall = { ApiResult.Failure(ApiError.Network) }
        val cached = viewModel().content
        assertFalse(cached.verified)
        assertEquals(repository.overview, cached.privacy)
        store.saved = SavedSettings()
        assertNull(viewModel().content.privacy)
    }

    @Test fun connectivityLossInvalidatesSnapshotUntilExplicitRefresh() = runTest {
        val vm = viewModel()
        assertTrue(vm.content.verified)
        vm.networkChanged(false)
        assertFalse(vm.content.verified)
        vm.networkChanged(true)
        assertFalse(vm.content.verified)
        vm.refresh()
        assertTrue(vm.content.verified)
    }

    @Test fun failedCombinedStopPersistsIntentAndRestartRetrySignsOutOnlyAfterConfirmation() = runTest {
        sharing.result = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.stopAll(true)
        assertTrue(vm.content.pendingRevoke)
        assertEquals(0, auth.signOutCalls)
        val command = sharing.pendingStopAll.value
        val restarted = viewModel()
        assertTrue(restarted.content.pendingRevoke)
        sharing.result = ApiResult.Success(Unit)
        restarted.stopAll(false)
        assertEquals(listOf(command?.commandId, command?.commandId), sharing.commands)
        assertEquals(1, auth.signOutCalls)
        assertFalse(restarted.content.pendingRevoke)
    }

    @Test fun explicitSignOutOnlyDoesNotDiscardUnconfirmedCommand() = runTest {
        sharing.result = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.stopAll(false)
        vm.signOut()
        assertEquals(1, auth.signOutCalls)
        assertTrue(sharing.pendingStopAll.value != null)
    }

    @Test fun failedCombinedAttemptUpgradesStopOnlyIntentForRestartRetry() = runTest {
        sharing.result = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.stopAll(false)
        val stopOnly = sharing.pendingStopAll.value
        assertFalse(stopOnly?.signOutAfter ?: true)

        vm.stopAll(true)
        val upgraded = sharing.pendingStopAll.value
        assertEquals(stopOnly?.commandId, upgraded?.commandId)
        assertTrue(upgraded?.signOutAfter == true)
        assertEquals(0, auth.signOutCalls)

        val restarted = viewModel()
        sharing.result = ApiResult.Success(Unit)
        restarted.stopAll(false)
        assertEquals(listOf(stopOnly?.commandId, stopOnly?.commandId, stopOnly?.commandId), sharing.commands)
        assertEquals(1, auth.signOutCalls)
    }

    @Test fun deletionRetryAcrossRestartReusesIdAndShowsReceiptOnlyAfterResponse() = runTest {
        repository.deletionResult = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        vm.requestDeletion()
        assertTrue(vm.content.pendingDeletion)
        assertNull(vm.content.receipt)
        val pending = store.saved.pendingDeletionId!!
        val restarted = viewModel()
        repository.deletionResult = ApiResult.Success(DeletionReceiptDto(pending, "PENDING", "2026-12-08T00:00:00Z", null))
        restarted.requestDeletion()
        assertEquals(listOf(pending, pending), repository.deletionIds)
        assertEquals(pending, restarted.content.receipt?.requestId)
        assertFalse(restarted.content.pendingDeletion)
        assertNull(store.saved.pendingDeletionId)
        assertEquals(0, auth.signOutCalls)
    }

    @Test fun displayNameUsesExistingProfileFlowAndPreservesOwnerOrMemberRole() = runTest {
        val vm = viewModel()
        vm.updateName(" New name ")
        assertEquals("New name", vm.content.profile?.displayName)
        assertEquals(FamilyRole.OWNER, vm.content.families.single().role)
        repository.familyRole = FamilyRole.MEMBER
        vm.refresh()
        assertEquals(FamilyRole.MEMBER, vm.content.families.single().role)
        assertTrue(vm.content.familiesVerified)
    }

    @Test fun changingAndRemovingThePhotoUpdatesTheProfile() = runTest {
        val vm = viewModel()
        vm.changePhoto("content://photo")
        assertEquals("version-1", vm.content.profile?.avatarVersion)
        assertEquals(R.string.settings_photo_saved, vm.content.messageResId)
        assertEquals(listOf(byteArrayOf(1, 2).toList()), repository.photos)
        vm.removePhoto()
        assertNull(vm.content.profile?.avatarVersion)
        assertEquals(R.string.settings_photo_removed, vm.content.messageResId)
        assertFalse(vm.content.busy)
    }

    @Test fun aFailedPhotoChangeKeepsTheOldPhotoAndSaysWhy() = runTest {
        val vm = viewModel()
        vm.changePhoto("content://photo")
        repository.photoFailure = ApiResult.Failure(ApiError.Network)
        vm.changePhoto("content://other")
        assertEquals(R.string.settings_photo_not_saved, vm.content.messageResId)
        vm.removePhoto()
        assertEquals(R.string.settings_photo_not_removed, vm.content.messageResId)
        photo = { throw java.io.IOException("unreadable") }
        vm.changePhoto("content://broken")
        assertEquals(R.string.settings_photo_unreadable, vm.content.messageResId)
        assertEquals("version-1", vm.content.profile?.avatarVersion)
        assertFalse(vm.content.busy)
    }

    @Test fun privacyCacheIsProfileScoped() = runTest {
        viewModel()
        assertEquals(listOf("profile", "profile"), store.profiles)
    }
}

private class FakeSettingsRepository : SettingsRepository {
    val overview = PrivacyOverviewDto(emptyList(), emptyList(), "2026-12-08T00:00:00Z")
    var privacyCall: suspend () -> ApiResult<PrivacyOverviewDto> = { ApiResult.Success(overview) }
    var familyRole = FamilyRole.OWNER
    var deletionResult: ApiResult<DeletionReceiptDto> = ApiResult.Failure(ApiError.Network)
    val deletionIds = mutableListOf<String>()
    override suspend fun profile() = ApiResult.Success(OwnProfileDto("profile", displayName = "Synthetic Profile"))
    override suspend fun families() = ApiResult.Success(listOf(MyFamily("family", "Family", familyRole)))
    override suspend fun privacy() = privacyCall()
    override suspend fun updateName(name: String) = ApiResult.Success(OwnProfileDto("profile", displayName = name))
    val photos = mutableListOf<List<Byte>>()
    var photoFailure: ApiResult.Failure? = null
    override suspend fun setAvatar(profileId: String, jpeg: ByteArray): ApiResult<AvatarVersionDto> = photoFailure ?: run {
        photos += jpeg.toList()
        ApiResult.Success(AvatarVersionDto("version-${photos.size}"))
    }
    override suspend fun removeAvatar(profileId: String): ApiResult<Unit> = photoFailure ?: ApiResult.Success(Unit)
    override suspend fun requestDeletion(requestId: String): ApiResult<DeletionReceiptDto> {
        deletionIds += requestId
        return deletionResult
    }
}

private class FakeSettingsStore : SettingsStore {
    var saved = SavedSettings()
    val profiles = mutableListOf<String>()
    override fun currentProfileId() = "profile"
    override suspend fun read(profileId: String): SavedSettings { profiles += profileId; return saved }
    override suspend fun write(profileId: String, value: SavedSettings) { profiles += profileId; saved = value }
}

private class FakeSharingControls : ProfileSharingControls {
    override val pendingStopAll = MutableStateFlow<PendingStopAll?>(null)
    var result: ApiResult<Unit> = ApiResult.Success(Unit)
    val commands = mutableListOf<String>()
    override suspend fun restorePrivacyControl() = Unit
    override suspend fun stopAllSharing(signOutAfter: Boolean): ApiResult<Unit> {
        val existing = pendingStopAll.value
        val pending = PendingStopAll(
            existing?.commandId ?: "stop-command",
            (existing?.signOutAfter ?: false) || signOutAfter,
        )
        pendingStopAll.value = pending
        commands += pending.commandId
        if (result is ApiResult.Success) pendingStopAll.value = null
        return result
    }
}
