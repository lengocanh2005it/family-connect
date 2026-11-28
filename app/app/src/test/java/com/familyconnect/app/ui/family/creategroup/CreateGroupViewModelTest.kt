package com.familyconnect.app.ui.family.creategroup

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.testing.nextTestText
import kotlin.random.Random
import org.junit.Assert.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CreateGroupViewModelTest {
    @Test
    fun nameEmitsEditsAndEnforcesLengthLimit() = runTest {
        val vm = CreateGroupViewModel(SavedStateHandle())

        vm.name.test {
            assertEquals("", awaitItem())
            vm.updateName("Family")
            assertEquals("Family", awaitItem())
            vm.updateName("a".repeat(80))
            assertEquals("a".repeat(60), awaitItem())
        }
    }

    @Test
    fun memberSelectionEmitsAdditionAndRemoval() = runTest {
        val vm = CreateGroupViewModel(SavedStateHandle())

        vm.selected.test {
            assertEquals(emptyList<String>(), awaitItem())
            vm.toggleMember("contact-1")
            assertEquals(listOf("contact-1"), awaitItem())
            vm.toggleMember("contact-2")
            assertEquals(listOf("contact-1", "contact-2"), awaitItem())
            vm.toggleMember("contact-1")
            assertEquals(listOf("contact-2"), awaitItem())
        }
    }

    @Test
    fun formStateSurvivesViewModelRecreation() {
        val state = SavedStateHandle()
        CreateGroupViewModel(state).apply {
            updateName("Family")
            updateDescription("d".repeat(250))
            toggleMember("contact-1")
        }

        val restored = CreateGroupViewModel(state)

        assertEquals("Family", restored.name.value)
        assertEquals("d".repeat(200), restored.description.value)
        assertEquals(listOf("contact-1"), restored.selected.value)
    }

    @Test
    fun descriptionEmitsEditsAndEnforcesLengthLimit() = runTest {
        val vm = CreateGroupViewModel(SavedStateHandle())

        vm.description.test {
            assertEquals("", awaitItem())
            vm.updateDescription("Weekend plans")
            assertEquals("Weekend plans", awaitItem())
            vm.updateDescription("d".repeat(250))
            assertEquals("d".repeat(200), awaitItem())
        }
    }
    @Test
    fun randomInputsRespectFieldLimitsAndKeepFieldsIndependent() {
        val random = Random(1211)
        val vm = CreateGroupViewModel(SavedStateHandle())
        vm.toggleMember("contact-1")
        val lengths = listOf(0, 1, 59, 60, 61, 199, 200, 201) + List(50) { random.nextInt(400) }
        for (length in lengths) {
            val name = random.nextTestText(length)
            val previousDescription = vm.description.value
            vm.updateName(name)
            assertEquals("seed=1211 nameLength=$length", minOf(length, 60), vm.name.value.length)
            assertTrue(name.startsWith(vm.name.value))
            if (length <= 60) assertEquals(name, vm.name.value)
            assertEquals(previousDescription, vm.description.value)

            val description = random.nextTestText(length)
            val previousName = vm.name.value
            vm.updateDescription(description)
            assertEquals("seed=1211 descriptionLength=$length", minOf(length, 200), vm.description.value.length)
            assertTrue(description.startsWith(vm.description.value))
            if (length <= 200) assertEquals(description, vm.description.value)
            assertEquals(previousName, vm.name.value)
            assertEquals(listOf("contact-1"), vm.selected.value)
        }
    }

    @Test
    fun randomMemberTogglesNeverDuplicateAndRestoreSelection() = runTest {
        val random = Random(1212)
        val state = SavedStateHandle()
        val vm = CreateGroupViewModel(state)
        val expected = linkedSetOf<String>()
        vm.selected.test {
            assertEquals(emptyList<String>(), awaitItem())
            repeat(100) { iteration ->
                val id = vm.contacts[random.nextInt(vm.contacts.size)].id
                if (!expected.add(id)) expected.remove(id)
                vm.toggleMember(id)
                val actual = awaitItem()
                assertEquals("seed=1212 iteration=$iteration", expected.toList(), actual)
                assertEquals(actual.size, actual.distinct().size)
                assertEquals(actual, CreateGroupViewModel(state).selected.value)
            }
        }
    }
}
