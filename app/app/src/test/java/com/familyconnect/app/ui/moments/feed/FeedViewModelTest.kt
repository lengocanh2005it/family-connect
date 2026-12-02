package com.familyconnect.app.ui.moments.feed

import com.familyconnect.app.model.ReactionType
import com.familyconnect.app.repository.momentsrepository.InMemoryMomentsRepository
import org.junit.Assert.*
import org.junit.Test

class FeedViewModelTest {
    @Test
    fun feedIsNewestFirst() {
        val times = FeedViewModel(InMemoryMomentsRepository()).moments.value.map { it.createdAt }
        assertEquals(times.sortedDescending(), times)
    }

    @Test
    fun toggleLikeAddsThenRemovesCallerReaction() {
        val vm = FeedViewModel(InMemoryMomentsRepository())
        val target = vm.moments.value.first { it.reactions.myReaction == null }
        val before = target.reactions.total

        vm.toggleLike(target.id)
        val liked = vm.moments.value.first { it.id == target.id }.reactions
        assertEquals(ReactionType.LIKE, liked.myReaction)
        assertEquals(before + 1, liked.total)

        vm.toggleLike(target.id)
        val unliked = vm.moments.value.first { it.id == target.id }.reactions
        assertNull(unliked.myReaction)
        assertEquals(before, unliked.total)
    }
}
