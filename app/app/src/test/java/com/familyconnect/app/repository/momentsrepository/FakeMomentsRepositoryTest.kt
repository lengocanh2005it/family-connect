package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.core.network.ApiResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeMomentsRepositoryTest {
    @Test fun commentsAddEditAndDeleteRoundTrip() = runTest {
        val repository = FakeMomentsRepository()
        repository.refresh("family-1")

        val seeded = repository.loadComments("preview-1")
        assertTrue(seeded is ApiResult.Success)
        assertEquals(2, (seeded as ApiResult.Success).value.items.size)

        val added = repository.addComment("preview-1", " Hello ")
        assertTrue(added is ApiResult.Success)
        val addedComment = (added as ApiResult.Success).value
        assertEquals("Hello", addedComment.text)
        assertEquals(3, repository.moments.value.first { it.id == "preview-1" }.commentCount)

        val edited = repository.editComment(addedComment.id, "Edited hello")
        assertTrue(edited is ApiResult.Success)
        assertEquals("Edited hello", (edited as ApiResult.Success).value.text)

        assertTrue(repository.deleteComment("preview-1", addedComment.id) is ApiResult.Success)
        assertEquals(2, repository.moments.value.first { it.id == "preview-1" }.commentCount)
        val afterDelete = repository.loadComments("preview-1")
        assertEquals(2, (afterDelete as ApiResult.Success).value.items.size)
        assertTrue(repository.deleteComment("preview-1", addedComment.id) is ApiResult.Failure)
    }
}
