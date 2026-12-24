package com.familyconnect.app.ui.status

import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.family.MemberStatusRepository
import com.familyconnect.app.api.family.MyFamilyStatus
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.QuickStatus
import com.familyconnect.app.ui.common.model.UiText
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyStatusViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-12T10:00:00Z")
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val atSchool = QuickStatus("At school", "🏫", Instant.parse("2026-12-12T11:00:00Z"))

    private class FakeStatuses : MemberStatusRepository {
        var mine: ApiResult<MyFamilyStatus?> = ApiResult.Success(MyFamilyStatus("family", null))
        var pendingMine: CompletableDeferred<ApiResult<MyFamilyStatus?>>? = null
        var setResult: ApiResult<QuickStatus?>? = null
        var clearResult: ApiResult<Unit> = ApiResult.Success(Unit)
        val setCalls = mutableListOf<Triple<String, String?, Int>>()
        var clearCalls = 0
        val mineRefreshes = mutableListOf<Boolean>()

        override suspend fun mine(refresh: Boolean): ApiResult<MyFamilyStatus?> {
            mineRefreshes += refresh
            return pendingMine?.await() ?: mine
        }

        override suspend fun set(familyId: String, text: String, emoji: String?, ttlSeconds: Int): ApiResult<QuickStatus?> {
            setCalls += Triple(text, emoji, ttlSeconds)
            return setResult ?: ApiResult.Success(QuickStatus(text, emoji, Instant.parse("2026-12-12T11:00:00Z")))
        }

        override suspend fun clear(familyId: String): ApiResult<Unit> {
            clearCalls++
            return clearResult
        }
    }

    private val repository = FakeStatuses()

    @Before fun setMain() = Dispatchers.setMain(dispatcher)

    @After fun resetMain() = Dispatchers.resetMain()

    private fun viewModel() = MyStatusViewModel(repository, Clock.fixed(now, ZoneOffset.UTC)) { zone }

    @Test fun loadsTheCallersOwnStatus() = runTest {
        repository.mine = ApiResult.Success(MyFamilyStatus("family", atSchool))
        val vm = viewModel()
        vm.state.test {
            assertEquals(MyStatusUiState.Loading, awaitItem())
            assertEquals(MyStatusUiState.Ready("family", atSchool), awaitItem())
        }
    }

    @Test fun firstLoadSkipsTheCacheSoAChangeFromAnotherDeviceShows() = runTest {
        viewModel()
        advanceUntilIdle()
        assertEquals(listOf(true), repository.mineRefreshes)
    }

    @Test fun withoutAFamilyThereIsNothingToManage() = runTest {
        repository.mine = ApiResult.Success(null)
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(MyStatusUiState.NoFamily, vm.state.value)
    }

    @Test fun loadFailureShowsErrorAndRetryRecovers() = runTest {
        repository.mine = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(MyStatusUiState.Error, vm.state.value)
        repository.mine = ApiResult.Success(MyFamilyStatus("family", null))
        vm.load(refresh = true)
        advanceUntilIdle()
        assertEquals(MyStatusUiState.Ready("family", null), vm.state.value)
    }

    @Test fun refreshPreservesEditAndCancelActionsOnSuccessAndFailure() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        val results = listOf(
            ApiResult.Success(MyFamilyStatus("family", atSchool)),
            ApiResult.Failure(ApiError.Network),
        )
        for (result in results) {
            for (editing in listOf(true, false)) {
                if (editing) vm.cancelEdit() else vm.edit()
                val response = CompletableDeferred<ApiResult<MyFamilyStatus?>>()
                repository.pendingMine = response
                vm.load(refresh = true)
                runCurrent()
                if (editing) vm.edit() else vm.cancelEdit()
                response.complete(result)
                advanceUntilIdle()
                assertEquals(editing, (vm.state.value as MyStatusUiState.Ready).editing)
            }
        }
    }

    @Test fun refreshPreservesValidationShownWhileLoading() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        val response = CompletableDeferred<ApiResult<MyFamilyStatus?>>()
        repository.pendingMine = response
        vm.load(refresh = true)
        runCurrent()
        vm.edit()
        vm.set("", "", StatusDuration.ONE_HOUR)
        response.complete(ApiResult.Success(MyFamilyStatus("family", atSchool)))
        advanceUntilIdle()
        assertEquals(
            MyStatusUiState.Ready("family", atSchool, editing = true, message = UiText(R.string.status_error_blank)),
            vm.state.value,
        )
    }

    @Test fun refreshAfterJoiningAFamilyMakesStatusAvailable() = runTest {
        repository.mine = ApiResult.Success(null)
        val vm = viewModel()
        advanceUntilIdle()
        repository.mine = ApiResult.Success(MyFamilyStatus("family", null))
        vm.load(refresh = true)
        advanceUntilIdle()
        assertEquals(MyStatusUiState.Ready("family", null), vm.state.value)
        assertEquals(listOf(true, true), repository.mineRefreshes)
    }

    @Test fun refreshDoesNotCarryEditingIntoAnotherFamily() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        repository.mine = ApiResult.Success(MyFamilyStatus("new-family", null))
        vm.load(refresh = true)
        advanceUntilIdle()
        assertEquals(MyStatusUiState.Ready("new-family", null), vm.state.value)
    }

    @Test fun setTrimsInputSendsTtlAndClosesTheEditor() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        vm.set("  At school  ", " 🏫 ", StatusDuration.ONE_HOUR)
        val saving = vm.state.value as MyStatusUiState.Ready
        assertTrue(saving.saving)
        advanceUntilIdle()
        assertEquals(listOf(Triple("At school", "🏫", 3600)), repository.setCalls)
        val ready = vm.state.value as MyStatusUiState.Ready
        assertEquals("At school", ready.status?.text)
        assertFalse(ready.editing)
        assertFalse(ready.saving)
        assertNull(ready.message)
    }

    @Test fun blankEmojiIsSentAsAbsent() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.set("Busy", "   ", StatusDuration.FOUR_HOURS)
        advanceUntilIdle()
        assertEquals(listOf(Triple("Busy", null, 14_400)), repository.setCalls)
    }

    @Test fun invalidTextIsRejectedLocallyWithoutACall() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        vm.set("   ", "", StatusDuration.ONE_HOUR)
        assertEquals(UiText(R.string.status_error_blank), (vm.state.value as MyStatusUiState.Ready).message)
        vm.set("x".repeat(QuickStatus.MAX_TEXT_LENGTH + 1), "", StatusDuration.ONE_HOUR)
        assertEquals(
            UiText(R.string.status_error_text_length, QuickStatus.MAX_TEXT_LENGTH),
            (vm.state.value as MyStatusUiState.Ready).message,
        )
        advanceUntilIdle()
        assertTrue(repository.setCalls.isEmpty())
        assertTrue((vm.state.value as MyStatusUiState.Ready).editing)
    }

    @Test fun fortyCharactersIsAccepted() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.set("x".repeat(QuickStatus.MAX_TEXT_LENGTH), "", StatusDuration.ONE_HOUR)
        advanceUntilIdle()
        assertEquals(1, repository.setCalls.size)
    }

    @Test fun offlineSetKeepsTheOldStatusAndTheEditorAndCanBeRetried() = runTest {
        repository.mine = ApiResult.Success(MyFamilyStatus("family", atSchool))
        repository.setResult = ApiResult.Failure(ApiError.Network)
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        vm.set("On my way home", "🏠", StatusDuration.ONE_HOUR)
        advanceUntilIdle()
        val failed = vm.state.value as MyStatusUiState.Ready
        assertEquals(atSchool, failed.status)
        assertTrue(failed.editing)
        assertFalse(failed.saving)
        assertEquals(UiText(R.string.status_error_offline), failed.message)

        repository.setResult = null
        vm.set("On my way home", "🏠", StatusDuration.ONE_HOUR)
        advanceUntilIdle()
        assertEquals("On my way home", (vm.state.value as MyStatusUiState.Ready).status?.text)
        assertEquals(2, repository.setCalls.size)
    }

    @Test fun aSecondSaveWhileSavingIsIgnored() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.set("At school", "", StatusDuration.ONE_HOUR)
        vm.set("At school", "", StatusDuration.ONE_HOUR)
        vm.clear()
        advanceUntilIdle()
        assertEquals(1, repository.setCalls.size)
        assertEquals(0, repository.clearCalls)
    }

    @Test fun clearRemovesTheStatus() = runTest {
        repository.mine = ApiResult.Success(MyFamilyStatus("family", atSchool))
        val vm = viewModel()
        advanceUntilIdle()
        vm.clear()
        advanceUntilIdle()
        assertEquals(1, repository.clearCalls)
        assertEquals(MyStatusUiState.Ready("family", null), vm.state.value)
    }

    @Test fun notFoundMeansTheCallerIsNoLongerInTheFamily() = runTest {
        repository.mine = ApiResult.Success(MyFamilyStatus("family", atSchool))
        repository.clearResult = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        val vm = viewModel()
        advanceUntilIdle()
        vm.clear()
        advanceUntilIdle()
        assertEquals(MyStatusUiState.NoFamily, vm.state.value)
    }

    @Test fun serverValidationErrorKeepsTheEditorOpenWithAMessage() = runTest {
        repository.setResult = ApiResult.Failure(ApiError.Validation("text too long"))
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        vm.set("At school", "", StatusDuration.ONE_HOUR)
        advanceUntilIdle()
        val ready = vm.state.value as MyStatusUiState.Ready
        assertTrue(ready.editing)
        assertEquals(UiText(R.string.status_error_server_validation), ready.message)
    }

    @Test fun endOfDayRunsToLocalMidnight() {
        val evening = ZonedDateTime.of(2026, 12, 12, 21, 30, 0, 0, zone)
        assertEquals(2 * 3600 + 30 * 60, StatusDuration.END_OF_DAY.ttlSeconds(evening))
    }

    @Test fun endOfDayNeverDropsBelowTheServerMinimum() {
        val lastSeconds = ZonedDateTime.of(2026, 12, 12, 23, 59, 50, 0, zone)
        assertEquals(60, StatusDuration.END_OF_DAY.ttlSeconds(lastSeconds))
    }

    @Test fun endOfDayAtMidnightIsAFullDay() {
        val midnight = ZonedDateTime.of(2026, 12, 12, 0, 0, 0, 0, zone)
        assertEquals(86_400, StatusDuration.END_OF_DAY.ttlSeconds(midnight))
    }

    @Test fun endOfDayUsesTheLocalZoneNotUtc() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.set("At school", "", StatusDuration.END_OF_DAY)
        advanceUntilIdle()
        assertEquals(7 * 3600, repository.setCalls.single().third)
    }

    @Test fun customEndTimeSendsTheSecondsUntilThatLocalTime() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.set("At the clinic", "🏥", StatusExpiry.At(LocalDateTime.of(2026, 12, 12, 19, 30)))
        advanceUntilIdle()
        assertEquals(listOf(Triple("At the clinic", "🏥", 9_000)), repository.setCalls)
    }

    @Test fun customEndTimeOutsideTheNextDayIsRejectedWithoutACall() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.edit()
        vm.set("Back soon", "", StatusExpiry.At(LocalDateTime.of(2026, 12, 12, 16, 0)))
        assertEquals(UiText(R.string.status_custom_expiry_error), (vm.state.value as MyStatusUiState.Ready).message)
        vm.set("Back soon", "", StatusExpiry.At(LocalDateTime.of(2026, 12, 13, 17, 1)))
        advanceUntilIdle()
        val ready = vm.state.value as MyStatusUiState.Ready
        assertEquals(UiText(R.string.status_custom_expiry_error), ready.message)
        assertTrue(ready.editing)
        assertTrue(repository.setCalls.isEmpty())
    }

    @Test fun customEndTimeAllowsExactlyADay() {
        val evening = ZonedDateTime.of(2026, 12, 12, 17, 0, 0, 0, zone)
        assertEquals(86_400, StatusExpiry.At(LocalDateTime.of(2026, 12, 13, 17, 0)).ttlSeconds(evening))
        assertNull(StatusExpiry.At(LocalDateTime.of(2026, 12, 12, 17, 0, 30)).ttlSeconds(evening))
    }

    @Test fun presetsUseLocaleResourceIdsAndKeepTheirEmoji() {
        assertEquals(
            listOf(
                StatusPreset(UiText(R.string.status_preset_at_school), "🏫"),
                StatusPreset(UiText(R.string.status_preset_on_my_way_home), "🏠"),
                StatusPreset(UiText(R.string.status_preset_in_a_meeting), "💼"),
                StatusPreset(UiText(R.string.status_preset_busy_call_later), "⏳"),
            ),
            StatusPresets,
        )
    }
}
