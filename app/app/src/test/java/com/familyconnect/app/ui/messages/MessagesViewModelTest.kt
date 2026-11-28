package com.familyconnect.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.testing.nextTestText
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesViewModelTest {
    @Test
    fun categoryEmitsChangesAndKeepsGroupsSeparateFromPeople() = runTest {
        val vm = MessagesViewModel(SavedStateHandle())
        val groupIds = vm.conversations.map { it.id }.toSet()
        assertTrue(groupIds.isNotEmpty())
        assertTrue(vm.conversations.all { it.isGroup })
        vm.groups.test {
            assertTrue(awaitItem())
            vm.selectGroups(false)
            assertFalse(awaitItem())
            assertTrue(vm.conversations.isNotEmpty())
            assertTrue(vm.conversations.none { it.isGroup || it.id in groupIds })
            vm.selectGroups(false)
            expectNoEvents()
            vm.selectGroups(true)
            assertTrue(awaitItem())
            assertEquals(groupIds, vm.conversations.map { it.id }.toSet())
        }
    }

    @Test
    fun randomCaseInsensitiveSubstringsKeepTheMatchingConversation() {
        val random = Random(1203)
        val vm = MessagesViewModel(SavedStateHandle())
        for (groups in listOf(true, false)) {
            vm.selectGroups(groups)
            vm.updateQuery("")
            val candidates = vm.conversations
            assertTrue(candidates.isNotEmpty())
            repeat(40) { iteration ->
                val target = candidates[random.nextInt(candidates.size)]
                val start = random.nextInt(target.name.length)
                val end = random.nextInt(start + 1, target.name.length + 1)
                val query = target.name.substring(start, end).map {
                    if (random.nextBoolean()) it.uppercaseChar() else it.lowercaseChar()
                }.joinToString("")
                vm.updateQuery(query)
                assertTrue("seed=1203 iteration=$iteration query=$query", vm.conversations.any { it.id == target.id })
                assertTrue(vm.conversations.all { it.isGroup == groups })
            }
        }
    }

    @Test
    fun unmatchedQueryEmitsEmptyResultsAndClearingRestoresThem() = runTest {
        val vm = MessagesViewModel(SavedStateHandle())
        val originalIds = vm.conversations.map { it.id }
        val random = Random(1204)
        vm.query.test {
            assertEquals("", awaitItem())
            repeat(20) { index ->
                val query = "unmatched-$index-${random.nextTestText(20)}"
                vm.updateQuery(query)
                assertEquals(query, awaitItem())
                assertTrue(vm.conversations.isEmpty())
            }
            vm.updateQuery("")
            assertEquals("", awaitItem())
            assertEquals(originalIds, vm.conversations.map { it.id })
        }
    }

    @Test
    fun recreationKeepsFiltersAndFreshInstanceStartsWithDefaults() {
        val state = SavedStateHandle()
        val vm = MessagesViewModel(state)
        vm.selectGroups(false)
        val target = vm.conversations.last()
        vm.updateQuery(target.name)

        val restored = MessagesViewModel(state)
        assertFalse(restored.groups.value)
        assertEquals(target.name, restored.query.value)
        assertEquals(listOf(target.id), restored.conversations.map { it.id })
        val fresh = MessagesViewModel(SavedStateHandle())
        assertTrue(fresh.groups.value)
        assertEquals("", fresh.query.value)
    }
}
