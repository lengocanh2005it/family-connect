package com.familyconnect.app.ui.home.places

import com.familyconnect.app.R
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.api.location.*
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.location.LocationFix
import com.familyconnect.app.ui.common.model.UiText
import com.familyconnect.app.di.NetworkModule
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInViewModelTest {
    @Test fun `manual IN retries the same request without GPS and displays server verification`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository()
            val place = repository.addSchool()
            repository.submitError = ApiError.Network
            val vm = CheckInViewModel(repository, SavedStateHandle(mapOf("familyId" to "family")), { emptyMap() }) {
                throw SecurityException("Permission revoked")
            }
            vm.state.test {
                assertEquals(CheckInState.Loading(null), awaitItem())
                assertTrue(awaitItem() is CheckInState.Empty)
                vm.submit(place.id, CheckInType.IN, true)
                vm.submit(place.id, CheckInType.IN, true)
                assertTrue(awaitItem() is CheckInState.Loading)
                assertEquals(UiText(R.string.checkin_retry_same_action), (awaitItem() as CheckInState.Error).message)
                val original = repository.submissions.single()
                assertNull(original.lat)
                assertNull(original.lon)
                assertNull(original.accuracy)
                val json = NetworkModule.json()
                val fields = json.parseToJsonElement(json.encodeToString(CheckInInput.serializer(), original)).jsonObject
                assertEquals(setOf("placeId", "requestId", "type", "source"), fields.keys)
                assertEquals("MANUAL", fields.getValue("source").jsonPrimitive.content)
                repository.submitError = null
                vm.retry()
                assertTrue(awaitItem() is CheckInState.Loading)
                val row = (awaitItem() as CheckInState.Content).data.events.single()
                assertEquals(original, repository.submissions.last())
                assertEquals(CheckInType.IN, row.type)
                assertEquals(CheckInSource.MANUAL, row.source)
                assertEquals(CheckInVerification.UNVERIFIED, row.verification)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `OUT resends the original fix and displays VERIFIED from the server`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository()
            val place = repository.addSchool()
            repository.submitError = ApiError.Network
            repository.verification = CheckInVerification.VERIFIED
            var latitude = 10.0
            val vm = CheckInViewModel(repository, SavedStateHandle(mapOf("familyId" to "family")), {
                mapOf("me" to "An")
            }) { LocationFix(latitude, 106.0, 15f) }
            vm.state.test {
                assertTrue(awaitItem() is CheckInState.Loading)
                assertTrue(awaitItem() is CheckInState.Empty)
                vm.submit(place.id, CheckInType.OUT, false)
                assertTrue(awaitItem() is CheckInState.Loading)
                val error = awaitItem() as CheckInState.Error
                assertEquals(UiText(R.string.checkin_retry_same_action), error.message)
                assertTrue(error.awaitingSubmission)
                val original = repository.submissions.single()
                assertEquals(CheckInType.OUT, original.type)
                assertEquals(10.0, original.lat)
                assertEquals(106.0, original.lon)
                assertEquals(15.0, original.accuracy)
                assertEquals(original.requestId, UUID.fromString(original.requestId).toString())

                latitude = 11.0
                repository.submitError = null
                vm.retry()
                assertTrue(awaitItem() is CheckInState.Loading)
                val data = (awaitItem() as CheckInState.Content).data
                assertEquals(original, repository.submissions.last())
                assertEquals("An", data.names[data.events.single().userId])
                assertEquals(CheckInSource.MANUAL, data.events.single().source)
                assertEquals(CheckInVerification.VERIFIED, data.events.single().verification)

                vm.submit(place.id, CheckInType.IN, null)
                assertTrue(awaitItem() is CheckInState.Loading)
                assertEquals(2, (awaitItem() as CheckInState.Content).data.events.size)
                assertNotEquals(original.requestId, repository.submissions.last().requestId)
                assertNull(repository.submissions.last().lat)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `a fix after five seconds is submitted and the server verification is displayed`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository().apply { verification = CheckInVerification.VERIFIED }
            val place = repository.addSchool()
            val vm = CheckInViewModel(repository, SavedStateHandle(mapOf("familyId" to "family")), { emptyMap() }) {
                delay(5_000)
                LocationFix(10.0, 106.0, 15f)
            }
            vm.state.test {
                assertTrue(awaitItem() is CheckInState.Loading)
                assertTrue(awaitItem() is CheckInState.Empty)
                vm.submit(place.id, CheckInType.IN, true)
                assertTrue(awaitItem() is CheckInState.Loading)
                val event = (awaitItem() as CheckInState.Content).data.events.single()
                val input = repository.submissions.single()
                assertEquals(10.0, input.lat)
                assertEquals(106.0, input.lon)
                assertEquals(15.0, input.accuracy)
                assertEquals(CheckInVerification.VERIFIED, event.verification)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `GPS timeout still submits a manual action`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository()
            val place = repository.addSchool()
            val vm = CheckInViewModel(repository, SavedStateHandle(mapOf("familyId" to "family")), { emptyMap() }) {
                awaitCancellation()
            }
            vm.state.test {
                assertTrue(awaitItem() is CheckInState.Loading)
                assertTrue(awaitItem() is CheckInState.Empty)
                vm.submit(place.id, CheckInType.IN, true)
                assertTrue(awaitItem() is CheckInState.Loading)
                val event = (awaitItem() as CheckInState.Content).data.events.single()
                assertEquals(7_000L, testScheduler.currentTime)
                val input = repository.submissions.single()
                assertNull(input.lat)
                assertNull(input.lon)
                assertNull(input.accuracy)
                assertEquals(CheckInVerification.UNVERIFIED, event.verification)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun `failed initial load can retry then append a page using the server cursor`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakePlacesRepository().apply { loadError = ApiError.Network }
            val newest = CheckInEvent("new", "family", "me", null, CheckInType.OUT,
                CheckInSource.MANUAL, CheckInVerification.VERIFIED, "2026-12-10T08:00:00Z")
            val oldest = newest.copy(id = "old", type = CheckInType.IN, verification = CheckInVerification.UNVERIFIED)
            repository.pages = mapOf(
                null to CheckInPage(listOf(newest), "new"),
                "new" to CheckInPage(listOf(newest, oldest), null),
            )
            val vm = CheckInViewModel(repository, SavedStateHandle(mapOf("familyId" to "family")), { emptyMap() }) {
                error("Viewing timeline must not request a GPS fix")
            }
            vm.state.test {
                assertTrue(awaitItem() is CheckInState.Loading)
                assertEquals(UiText(R.string.checkin_load_error), (awaitItem() as CheckInState.Error).message)
                repository.loadError = null
                vm.retry()
                assertTrue(awaitItem() is CheckInState.Loading)
                assertEquals(listOf(newest), (awaitItem() as CheckInState.Content).data.events)
                vm.loadMore()
                assertTrue(awaitItem() is CheckInState.Loading)
                val data = (awaitItem() as CheckInState.Content).data
                assertEquals(listOf(newest, oldest), data.events)
                assertNull(data.nextCursor)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

}
