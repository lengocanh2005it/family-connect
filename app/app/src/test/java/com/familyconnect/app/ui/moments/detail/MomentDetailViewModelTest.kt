package com.familyconnect.app.ui.moments.detail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.familyconnect.app.repository.momentsrepository.InMemoryMomentsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MomentDetailViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(repository: InMemoryMomentsRepository, id: String) =
        MomentDetailViewModel(SavedStateHandle(mapOf(MomentDetailViewModel.MOMENT_ID_ARG to id)), repository)

    @Test
    fun showsTheRequestedMoment() {
        val repository = InMemoryMomentsRepository()
        val id = repository.moments.value.last().id
        assertEquals(id, vm(repository, id).moment.value?.id)
    }

    @Test
    fun unknownMomentIsNull() {
        assertNull(vm(InMemoryMomentsRepository(), "missing").moment.value)
    }

    @Test
    fun sentCommentShowsUpTrimmedAndBlankIsIgnored() = runTest {
        val repository = InMemoryMomentsRepository()
        val target = repository.moments.value.first()
        val vm = vm(repository, target.id)

        vm.moment.test {
            val start = requireNotNull(awaitItem()).comments.size
            vm.sendComment("   ")
            vm.sendComment("  hello  ")
            val comments = requireNotNull(awaitItem()).comments
            assertEquals(start + 1, comments.size)
            assertEquals("hello", comments.last().text)
        }
    }

    @Test
    fun likeIsSharedWithTheFeed() {
        val repository = InMemoryMomentsRepository()
        val target = repository.moments.value.first { it.reactions.myReaction == null }
        vm(repository, target.id).toggleLike()
        assertNotNull(repository.moments.value.first { it.id == target.id }.reactions.myReaction)
    }
}
