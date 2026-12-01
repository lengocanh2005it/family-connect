package com.familyconnect.app.ui.places

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinFixDto
import com.familyconnect.app.dto.PlaceVisibility
import com.familyconnect.app.repository.placesrepository.PlaceDraft
import com.familyconnect.app.testing.FakePlacesRepository
import com.familyconnect.app.testing.NOT_FOUND
import com.familyconnect.app.testing.OFFLINE
import com.familyconnect.app.testing.place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val repository = FakePlacesRepository()
    private fun ready(vm: PlacesViewModel) = vm.state.value as PlacesUiState.Ready
    private val taken = ApiResult.Failure(ApiError.Unexpected(409, "PLACE_NAME_TAKEN"))

    @Test fun loadsThePlacesTheCallerMaySee() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1"), place("p2", visibility = PlaceVisibility.PRIVATE)))
        val vm = PlacesViewModel(repository)
        vm.state.test {
            assertEquals(PlacesUiState.Loading, awaitItem())
            assertEquals(listOf("p1", "p2"), (awaitItem() as PlacesUiState.Ready).places.map { it.id })
        }
    }

    @Test fun noFamilyIsItsOwnState() = runTest(dispatcher) {
        repository.context = ApiResult.Success(null)
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        assertEquals(PlacesUiState.NoFamily, vm.state.value)
    }

    @Test fun createsATypedPlaceWithoutGpsAndRetriesWithTheSameRequestId() = runTest(dispatcher) {
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        vm.newPlace()
        vm.updateEditor { it.copy(name = " Home ", lat = "10.5", lon = "106.7", visibility = PlaceVisibility.SHARED) }
        repository.createResult = { _, _ -> taken }
        vm.save()
        advanceUntilIdle()
        assertEquals("You already have a place with this name.", ready(vm).editor?.error)
        repository.createResult = { requestId, draft -> ApiResult.Success(place("new-$requestId", name = draft.name)) }
        vm.save()
        advanceUntilIdle()
        assertNull(ready(vm).editor)
        assertEquals("Home", ready(vm).places.single().name)
        assertEquals(PlaceDraft("Home", 10.5, 106.7, PlaceVisibility.SHARED), repository.creates.first().second)
        assertEquals(1, repository.creates.map { it.first }.distinct().size)
    }

    @Test fun badCoordinatesAreNotSent() = runTest(dispatcher) {
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        vm.newPlace()
        vm.updateEditor { it.copy(name = "Home", lat = "91", lon = "abc") }
        vm.save()
        advanceUntilIdle()
        assertNotNull(ready(vm).editor?.error)
        assertEquals(0, repository.creates.size)
    }

    @Test fun editReplacesThePlace() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1", name = "Old")))
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        vm.editPlace("p1")
        assertEquals("Old", ready(vm).editor?.name)
        vm.updateEditor { it.copy(name = "New") }
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf("New"), ready(vm).places.map { it.name })
    }

    @Test fun deleteIsOptimisticAndRolledBackOnFailure() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1"), place("p2")))
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        repository.deleteResult = OFFLINE
        vm.deletePlace("p1")
        assertEquals(listOf("p2"), ready(vm).places.map { it.id })
        advanceUntilIdle()
        assertEquals(listOf("p1", "p2"), ready(vm).places.map { it.id })
        repository.deleteResult = NOT_FOUND
        vm.deletePlace("p1")
        advanceUntilIdle()
        assertEquals(listOf("p2"), ready(vm).places.map { it.id })
    }

    @Test fun checkinSendsTheFixWhenAllowedAndShowsTheServersLabels() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1")))
        repository.fix = CheckinFixDto(10.76, 106.66, 12.0, "2026-12-01T09:00:00Z")
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        vm.checkin("p1", "IN")
        assertEquals("p1", ready(vm).sending)
        advanceUntilIdle()
        assertEquals(repository.fix, repository.checkins.single().fix)
        val last = ready(vm).last!!
        assertEquals("MANUAL", last.source)
        assertEquals("UNVERIFIED", last.verification)
    }

    @Test fun checkinWithoutLocationSendsNoFix() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1")))
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        vm.checkin("p1", "OUT")
        advanceUntilIdle()
        assertNull(repository.checkins.single().fix)
    }

    @Test fun anOfflineCheckinIsRetriedWithItsFirstRequestId() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1")))
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        repository.checkinResult = { OFFLINE }
        vm.notices.test {
            vm.checkin("p1", "IN")
            assertEquals("Not sent: no connection. Tap Retry.", awaitItem())
        }
        assertNotNull(ready(vm).failed)
        repository.checkinResult = { ApiResult.Success(com.familyconnect.app.testing.checkin("c1", it.placeId)) }
        vm.retryCheckin()
        advanceUntilIdle()
        assertNull(ready(vm).failed)
        assertEquals(1, repository.checkins.map { it.requestId }.distinct().size)
        assertEquals(2, repository.checkins.size)
    }

    @Test fun aDoubleCheckinIsExplained() = runTest(dispatcher) {
        repository.placesResult = ApiResult.Success(listOf(place("p1")))
        val vm = PlacesViewModel(repository)
        advanceUntilIdle()
        repository.checkinResult = { ApiResult.Failure(ApiError.Unexpected(409, "ALREADY_CHECKED_IN")) }
        vm.notices.test {
            vm.checkin("p1", "IN")
            vm.checkin("p1", "IN")
            assertEquals("You are already checked in here.", awaitItem())
        }
        assertEquals("a second tap while sending is ignored", 1, repository.checkins.size)
        assertNull("a refused check-in is not retried", ready(vm).failed)
    }
}
