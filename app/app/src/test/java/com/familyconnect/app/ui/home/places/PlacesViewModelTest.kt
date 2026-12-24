package com.familyconnect.app.ui.home.places

import com.familyconnect.app.R
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.location.*
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesViewModelTest {
    @Test fun `empty family can save a point picked on the map`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository()
            val vm = SavedPlacesViewModel(repository, SavedStateHandle(mapOf("familyId" to "family"))) { "me" }
            vm.state.test {
                assertEquals(PlacesState.Loading, awaitItem())
                assertEquals(PlacesState.Empty, awaitItem())
                vm.save("  School ", 10.75, 106.68, PlaceVisibility.PRIVATE, 100)
                assertEquals(PlacesState.Loading, awaitItem())
                val place = (awaitItem() as PlacesState.Content).places.single()
                assertEquals("School", place.name)
                assertEquals(10.75, place.lat, 0.0)
                assertEquals(106.68, place.lon, 0.0)
                assertEquals(PlaceVisibility.PRIVATE, place.visibility)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `only the creator can delete a visible place`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository()
            val owned = repository.addSchool()
            val shared = owned.copy(id = "other", createdBy = "another-member", visibility = PlaceVisibility.SHARED)
            repository.places += shared
            val vm = SavedPlacesViewModel(repository, SavedStateHandle(mapOf("familyId" to "family"))) { "me" }
            vm.state.test {
                assertEquals(PlacesState.Loading, awaitItem())
                assertEquals(listOf(owned, shared), (awaitItem() as PlacesState.Content).places)
                assertFalse(vm.canDelete(shared))
                vm.delete(shared)
                expectNoEvents()
                vm.delete(owned)
                assertEquals(PlacesState.Loading, awaitItem())
                assertEquals(listOf(shared), (awaitItem() as PlacesState.Content).places)
                assertEquals(listOf(shared), repository.places)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `initial load failure can be retried and invalid forms do not submit`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository().apply { loadError = ApiError.Network }
            val vm = SavedPlacesViewModel(repository, SavedStateHandle(mapOf("familyId" to "family"))) { "me" }
            vm.state.test {
                assertEquals(PlacesState.Loading, awaitItem())
                assertEquals(UiText(R.string.places_error_load), (awaitItem() as PlacesState.Error).message)
                repository.loadError = null
                vm.retry()
                assertEquals(PlacesState.Loading, awaitItem())
                assertEquals(PlacesState.Empty, awaitItem())
                assertFalse(vm.save(" ", 10.75, 106.68, PlaceVisibility.PRIVATE, 100))
                assertFalse(vm.save("School", 91.0, 106.68, PlaceVisibility.PRIVATE, 100))
                assertFalse(vm.save("School", 10.75, 106.68, PlaceVisibility.PRIVATE, 0))
                expectNoEvents()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

}

internal class FakePlacesRepository : PlacesRepository {
    var places = emptyList<SavedPlace>()
    var loadError: ApiError? = null
    var pages = mapOf<String?, CheckInPage>()
    override suspend fun places(familyId: String): ApiResult<List<SavedPlace>> =
        loadError?.let { ApiResult.Failure(it) } ?: ApiResult.Success(places)

    suspend fun addSchool() = (create(
        "family", PlaceInput("School", 10.0, 106.0, 100, PlaceVisibility.SHARED),
    ) as ApiResult.Success).value

    override suspend fun create(familyId: String, input: PlaceInput): ApiResult<SavedPlace> {
        val place = SavedPlace("school", familyId, "me", "2026-12-10T07:00:00Z",
            input.name, input.description, input.lat, input.lon, input.radius, input.visibility)
        places = places + place
        return ApiResult.Success(place)
    }
    override suspend fun delete(familyId: String, placeId: String): ApiResult<Unit> {
        places = places.filterNot { it.id == placeId }
        return ApiResult.Success(Unit)
    }
    override suspend fun timeline(familyId: String, cursor: String?): ApiResult<CheckInPage> =
        ApiResult.Success(pages[cursor] ?: CheckInPage(emptyList(), null))
    val submissions = mutableListOf<CheckInInput>()
    var submitError: ApiError? = null
    var verification = CheckInVerification.UNVERIFIED

    var beforeCheckIn: suspend () -> Unit = {}

    override suspend fun checkIn(familyId: String, input: CheckInInput, session: AccessToken?): ApiResult<CheckInEvent> {
        beforeCheckIn()
        submissions += input
        submitError?.let { return ApiResult.Failure(it) }
        return ApiResult.Success(CheckInEvent(input.requestId, familyId, "me", input.placeId,
            input.type, input.source, verification, "2026-12-10T07:00:00Z"))
    }
}
