package com.familyconnect.app.ui.moments.edit

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.R
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.repository.momentsrepository.FakeMomentsService
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import com.familyconnect.app.repository.momentsrepository.momentDto
import com.familyconnect.app.repository.momentsrepository.momentsRepository
import com.familyconnect.app.repository.momentsrepository.text
import com.familyconnect.app.ui.moments.MOMENT_GONE_MESSAGE
import com.familyconnect.app.ui.moments.MomentMessage
import com.familyconnect.app.ui.common.model.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonNull
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditMomentViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val service = FakeMomentsService(
        mapOf(null to MomentPageDto(listOf(momentDto("m1", placeName = "Da Lat", lat = 11.9, lon = 108.4), momentDto("m2")), nextCursor = null)),
    )

    private suspend fun repository(): MomentsRepositoryImpl = momentsRepository(service).also { it.refresh("family-1") }

    private fun vm(repository: MomentsRepositoryImpl, id: String = "m1", saved: Map<String, Any?> = emptyMap()) =
        EditMomentViewModel(SavedStateHandle(saved + (EditMomentViewModel.MOMENT_ID_ARG to id)), repository)

    private val EditMomentViewModel.editing get() = state.value as EditMomentUiState.Editing

    @Test
    fun startsFromTheMomentWithNothingToSave() = runTest {
        val vm = vm(repository())

        assertEquals("Caption m1", vm.editing.caption)
        assertFalse(vm.editing.hasChanges)
        assertFalse(vm.editing.canSave)
    }

    @Test
    fun captionChangeCanBeSaved() = runTest {
        val repository = repository()
        val vm = vm(repository)

        vm.eventFlow.test {
            vm.updateCaption("New words")
            assertTrue(vm.editing.canSave)
            vm.save()

            assertEquals(EditMomentEvent.Close(MomentMessage(UiText(R.string.moments_updated), isError = false)), awaitItem())
        }
        val body = service.updates.single().second
        assertEquals("New words", body.text("caption"))
        assertFalse("place untouched", "placeName" in body)
        assertEquals("New words", repository.moments.value.first { it.id == "m1" }.caption)
    }

    @Test
    fun removingThePlaceSendsNullsAndCanBeUndone() = runTest {
        val repository = repository()
        val vm = vm(repository)

        vm.removePlace()
        assertTrue(vm.editing.hasChanges)
        vm.undoRemovePlace()
        assertFalse(vm.editing.hasChanges)
        vm.removePlace()
        vm.save()

        val body = service.updates.single().second
        assertEquals(JsonNull, body["placeName"])
        assertEquals(JsonNull, body["lat"])
        assertEquals(JsonNull, body["lon"])
        assertNull(repository.moments.value.first { it.id == "m1" }.place)
    }

    @Test
    fun clearedCaptionIsSentAsNull() = runTest {
        val vm = vm(repository())

        vm.updateCaption("   ")
        vm.save()

        assertEquals(JsonNull, service.updates.single().second["caption"])
    }

    @Test
    fun captionIsCappedAt500() = runTest {
        val vm = vm(repository())

        vm.updateCaption("x".repeat(600))

        assertEquals(500, vm.editing.caption.length)
    }

    @Test
    fun failedSaveKeepsTheEditAndExplains() = runTest {
        val vm = vm(repository())
        service.updateStatus = 500

        vm.eventFlow.test {
            vm.updateCaption("New words")
            vm.save()

            assertTrue((awaitItem() as EditMomentEvent.Show).message.isError)
        }
        assertEquals("New words", vm.editing.caption)
        assertFalse(vm.editing.saving)
        assertTrue(vm.editing.canSave)
    }

    @Test
    fun goneMomentClosesTheScreenOnce() = runTest {
        val vm = vm(repository())
        service.updateStatus = 404

        vm.eventFlow.test {
            vm.updateCaption("New words")
            vm.save()

            assertEquals(EditMomentEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun missingMomentClosesTheScreen() = runTest {
        val vm = vm(repository(), id = "missing")

        assertEquals(EditMomentUiState.Missing, vm.state.value)
        vm.eventFlow.test { assertEquals(EditMomentEvent.Close(MomentMessage(MOMENT_GONE_MESSAGE)), awaitItem()) }
    }

    @Test
    fun restoresTheEditAfterProcessDeath() = runTest {
        val vm = vm(repository(), saved = mapOf("caption" to "Half typed", "removePlace" to true))

        assertEquals("Half typed", vm.editing.caption)
        assertTrue(vm.editing.removePlace)
        assertTrue(vm.editing.hasChanges)
    }
    @Test
    fun restoresFromAnEmptyRepositoryAfterProcessDeath() = runTest {
        val repository = momentsRepository(service)
        val vm = vm(repository, saved = mapOf("familyId" to "family-1", "caption" to "Half typed"))
        assertEquals("Half typed", vm.editing.caption)
        vm.eventFlow.test { expectNoEvents() }
        assertEquals(listOf("family-1" to null), service.calls)
    }

    @Test
    fun restorationFailureCanBeRetriedWithoutClaimingDeletion() = runTest {
        service.status = 503
        val vm = vm(momentsRepository(service), saved = mapOf("familyId" to "family-1"))
        vm.eventFlow.test { expectNoEvents() }
        service.status = 200
        vm.retry()
        assertTrue(vm.state.value is EditMomentUiState.Editing)
    }

}
