package com.familyconnect.app.ui.home.share

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.repository.connectedmembersrepository.ConnectedMembersRepository
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ShareLocationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val now: Instant = Instant.parse("2026-11-28T10:00:00Z")
    private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)

    private val members = listOf(
        ShareMember("a", "Mom"),
        ShareMember("b", "Dad"),
        ShareMember("c", "Emily Johnson"),
    )

    private class FakeRepository(var result: () -> List<ShareMember>) : ConnectedMembersRepository {
        var calls = 0
        override suspend fun connectedMembers(): List<ShareMember> {
            calls++
            delay(10)
            return result()
        }
    }

    private fun repo(list: List<ShareMember> = members) = FakeRepository { list }

    private fun TestScope.loadedVm(
        repository: FakeRepository = repo(),
        savedState: SavedStateHandle = SavedStateHandle(),
        clock: Clock = this@ShareLocationViewModelTest.clock,
    ): ShareLocationViewModel {
        val vm = ShareLocationViewModel(savedState, repository, clock)
        advanceUntilIdle()
        return vm
    }

    private val ShareLocationViewModel.editing get() = state.value as ShareLocationUiState.Editing


    @Test fun startsLoadingThenEveryoneSelectedWithDefaultDuration() = runTest(dispatcher) {
        val repository = repo()
        val vm = ShareLocationViewModel(SavedStateHandle(), repository, clock)
        vm.state.test {
            assertEquals(ShareLocationUiState.Loading, awaitItem())
            advanceUntilIdle()
            val editing = awaitItem() as ShareLocationUiState.Editing
            assertEquals(members, editing.members)
            assertEquals(setOf("a", "b", "c"), editing.selectedIds)
            assertEquals(ShareExpiry.After(ShareDuration.M30), editing.expiry)
            assertNull(editing.expiryError)
            assertTrue(editing.everyone)
        }
        assertEquals(1, repository.calls)
    }

    @Test fun unselectingOneMemberLeavesPartialSelection() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("b")
        assertEquals(setOf("a", "c"), vm.editing.selectedIds)
        assertFalse(vm.editing.everyone)
        assertTrue(vm.editing.canStart)
        vm.toggleMember("b")
        assertTrue(vm.editing.everyone)
    }

    @Test fun unknownMemberIdIsIgnored() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("not-in-family")
        assertEquals(setOf("a", "b", "c"), vm.editing.selectedIds)
    }

    @Test fun nobodySelectedCannotStartAndConfirmReturnsNull() = runTest(dispatcher) {
        val vm = loadedVm()
        members.forEach { vm.toggleMember(it.id) }
        assertFalse(vm.editing.canStart)
        assertNull(vm.confirm())
    }

    @Test fun toggleEveryoneSelectsAllFromPartialAndClearsFromAll() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleMember("a")
        vm.toggleEveryone()
        assertTrue(vm.editing.everyone)
        vm.toggleEveryone()
        assertTrue(vm.editing.selectedIds.isEmpty())
    }

    @Test fun editsBeforeLoadingFinishesAreIgnored() = runTest(dispatcher) {
        val vm = ShareLocationViewModel(SavedStateHandle(), repo(), clock)
        vm.toggleMember("a")
        vm.selectDuration(ShareDuration.H1)
        vm.selectExactTime()
        assertNull(vm.confirm())
        advanceUntilIdle()
        assertTrue(vm.editing.everyone)
        assertEquals(ShareExpiry.After(ShareDuration.M30), vm.editing.expiry)
    }

    @Test fun emptyFamilyCannotStart() = runTest(dispatcher) {
        val vm = loadedVm(repo(emptyList()))
        assertTrue(vm.editing.members.isEmpty())
        assertFalse(vm.editing.everyone)
        assertFalse(vm.editing.canStart)
    }

    @Test fun loadFailureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        var fail = true
        val repository = FakeRepository { if (fail) throw IOException("offline") else members }
        val vm = loadedVm(repository)
        assertTrue((vm.state.value as ShareLocationUiState.Error).message.isNotBlank())
        fail = false
        vm.retry()
        advanceUntilIdle()
        assertTrue(vm.editing.everyone)
    }

    @Test fun retryIsIgnoredWhenNotInError() = runTest(dispatcher) {
        val repository = repo()
        val vm = loadedVm(repository)
        vm.retry()
        advanceUntilIdle()
        assertEquals(1, repository.calls)
    }


    @Test fun quickDurationExpiresThatLongFromNow() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectDuration(ShareDuration.H1)
        assertEquals(ShareExpiry.After(ShareDuration.H1), vm.editing.expiry)
        assertEquals(now.plusSeconds(3600), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeStartsFromCurrentQuickChoiceRoundedToTheMinute() = runTest(dispatcher) {
        val clock = Clock.fixed(Instant.parse("2026-11-28T10:00:42Z"), ZoneOffset.UTC)
        val vm = loadedVm(clock = clock)
        vm.selectDuration(ShareDuration.M15)
        vm.selectExactTime()
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 10, 15, 0)), vm.editing.expiry)
        assertNull(vm.editing.expiryError)
    }

    @Test fun selectingExactTimeAgainKeepsThePickedValue() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(18, 45, 30))
        vm.selectExactTime()
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 18, 45, 30)), vm.editing.expiry)
    }

    @Test fun exactDateAndTimeIncludingSecondsBecomeTheExpiry() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactDate(LocalDate.of(2026, 11, 30))
        vm.setExactTime(LocalTime.of(7, 5, 9, 999_000_000))
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 30, 7, 5, 9)), vm.editing.expiry)
        assertEquals(Instant.parse("2026-11-30T07:05:09Z"), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeUsesTheDeviceTimeZone() = runTest(dispatcher) {
        val clock = Clock.fixed(now, ZoneId.of("Asia/Ho_Chi_Minh"))
        val vm = loadedVm(clock = clock)
        vm.selectExactTime()
        vm.setExactDate(LocalDate.of(2026, 11, 28))
        vm.setExactTime(LocalTime.of(20, 0, 0))
        assertEquals(Instant.parse("2026-11-28T13:00:00Z"), vm.confirm()!!.expiresAt)
    }

    @Test fun exactTimeInThePastShowsErrorAndBlocksStart() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(9, 0, 0))
        assertNotNull(vm.editing.expiryError)
        assertFalse(vm.editing.canStart)
        assertNull(vm.confirm())
    }

    @Test fun exactTimeLessThanOneMinuteAheadIsRejected() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(10, 0, 59))
        assertNotNull(vm.editing.expiryError)
        vm.setExactTime(LocalTime.of(10, 1, 0))
        assertNull(vm.editing.expiryError)
        assertTrue(vm.editing.canStart)
    }

    @Test fun switchingBackToQuickDurationClearsTheError() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(9, 0, 0))
        vm.selectDuration(ShareDuration.M15)
        assertNull(vm.editing.expiryError)
        assertTrue(vm.editing.canStart)
    }

    @Test fun confirmRechecksExactTimeThatHasSincePassed() = runTest(dispatcher) {
        var current = now
        val movingClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: ZoneId?) = this
            override fun instant() = current
        }
        val vm = loadedVm(clock = movingClock)
        vm.selectExactTime()
        vm.setExactTime(LocalTime.of(10, 5, 0))
        assertTrue(vm.editing.canStart)
        current = Instant.parse("2026-11-28T10:06:00Z")
        assertNull(vm.confirm())
        assertNotNull(vm.editing.expiryError)
    }


    @Test fun confirmWithEveryoneOmitsRecipients() = runTest(dispatcher) {
        val vm = loadedVm()
        val request = vm.confirm()!!
        assertTrue(request.everyone)
        assertTrue(request.recipientIds.isEmpty())
        assertEquals(now.plusSeconds(30 * 60), request.expiresAt)
    }

    @Test fun confirmWithSomeMembersListsThemInFamilyOrder() = runTest(dispatcher) {
        val vm = loadedVm()
        vm.toggleEveryone()
        vm.toggleMember("c")
        vm.toggleMember("a")
        val request = vm.confirm()!!
        assertFalse(request.everyone)
        assertEquals(listOf("a", "c"), request.recipientIds)
    }

    @Test fun recreatedViewModelRestoresRecipientsAndQuickDuration() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.toggleMember("b")
        first.selectDuration(ShareDuration.M15)

        val restored = loadedVm(savedState = savedState)
        assertEquals(setOf("a", "c"), restored.editing.selectedIds)
        assertEquals(ShareExpiry.After(ShareDuration.M15), restored.editing.expiry)
    }

    @Test fun recreatedViewModelRestoresExactTime() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.selectExactTime()
        first.setExactTime(LocalTime.of(18, 45, 30))

        val restored = loadedVm(savedState = savedState)
        assertEquals(ShareExpiry.At(LocalDateTime.of(2026, 11, 28, 18, 45, 30)), restored.editing.expiry)
    }

    @Test fun restoredSelectionDropsMembersNoLongerConnected() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val first = loadedVm(savedState = savedState)
        first.toggleMember("b")

        val restored = loadedVm(repo(members.filter { it.id != "c" }), savedState)
        assertEquals(setOf("a"), restored.editing.selectedIds)
    }
}
