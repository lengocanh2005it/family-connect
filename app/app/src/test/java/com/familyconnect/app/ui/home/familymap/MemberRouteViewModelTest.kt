package com.familyconnect.app.ui.home.familymap

import app.cash.turbine.test
import com.familyconnect.app.core.location.straightLineMeters
import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.model.Route
import com.familyconnect.app.repository.routerepository.RouteRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MemberRouteViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }
    private val from = GeoPoint(10.0, 106.0)
    private val to = GeoPoint(10.01, 106.0)
    private val repository = FakeRepository()

    @Test fun routeEmitsLoadingThenReady() = runTest(dispatcher) {
        val vm = MemberRouteViewModel(repository)
        vm.state.test {
            assertEquals(MemberRouteUiState.Idle, awaitItem())
            vm.update("member", from, to)
            assertTrue(awaitItem() is MemberRouteUiState.Loading)
            advanceUntilIdle()
            assertEquals(MemberRouteUiState.Ready(repository.result), awaitItem())
        }
    }

    @Test fun failureUsesStraightDistanceAndSmallMovementDoesNotRefetch() = runTest(dispatcher) {
        repository.failure = IOException("offline")
        val vm = MemberRouteViewModel(repository)
        vm.update("member", from, to)
        advanceUntilIdle()
        val initial = vm.state.value as MemberRouteUiState.Unavailable
        assertEquals(straightLineMeters(10.0, 106.0, 10.01, 106.0), initial.straightMeters, 0.01)
        vm.update("member", from.copy(latitude = 10.0001), to)
        advanceUntilIdle()
        assertEquals(1, repository.calls)
        assertTrue((vm.state.value as MemberRouteUiState.Unavailable).straightMeters < initial.straightMeters)
    }

    @Test fun eitherEndpointMovingMoreThanFiftyMetersRefetches() = runTest(dispatcher) {
        val vm = MemberRouteViewModel(repository)
        vm.update("member", from, to)
        advanceUntilIdle()
        vm.update("member", from.copy(latitude = 10.0004), to)
        advanceUntilIdle()
        assertEquals(1, repository.calls)
        val movedFrom = from.copy(latitude = 10.0005)
        vm.update("member", movedFrom, to)
        advanceUntilIdle()
        assertEquals(2, repository.calls)
        vm.update("member", movedFrom, to.copy(latitude = 10.0105))
        advanceUntilIdle()
        assertEquals(3, repository.calls)
    }

    @Test fun changingMemberCancelsOldRequestEvenAtSameCoordinates() = runTest(dispatcher) {
        val vm = MemberRouteViewModel(repository)
        vm.update("first", from, to)
        runCurrent()
        vm.update("second", from, to)
        advanceUntilIdle()
        assertEquals(2, repository.calls)
        assertEquals(1, repository.cancelled)
        assertEquals(MemberRouteUiState.Ready(repository.result), vm.state.value)
    }

    @Test fun clearCancelsRequestResetsStateAndAllowsSameRouteAgain() = runTest(dispatcher) {
        val vm = MemberRouteViewModel(repository)
        vm.state.test {
            assertEquals(MemberRouteUiState.Idle, awaitItem())
            vm.update("member", from, to)
            assertTrue(awaitItem() is MemberRouteUiState.Loading)
            runCurrent()
            vm.clear()
            assertEquals(MemberRouteUiState.Idle, awaitItem())
            advanceUntilIdle()
            expectNoEvents()
            assertEquals(1, repository.cancelled)
            vm.update("member", from, to)
            assertTrue(awaitItem() is MemberRouteUiState.Loading)
            advanceUntilIdle()
            assertEquals(MemberRouteUiState.Ready(repository.result), awaitItem())
            assertEquals(2, repository.calls)
        }
    }

    private class FakeRepository : RouteRepository {
        var calls = 0
        var cancelled = 0
        var failure: Exception? = null
        lateinit var result: Route
        override suspend fun drivingRoute(from: GeoPoint, to: GeoPoint): Route {
            calls++
            try {
                delay(100)
            } catch (error: CancellationException) {
                cancelled++
                throw error
            }
            failure?.let { throw it }
            return Route(1500.0, 180.0, listOf(from, to)).also { result = it }
        }
    }
}
