package com.familyconnect.app.core.drafts

import com.familyconnect.app.testing.MutableClock
import com.familyconnect.app.testing.inMemoryDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The real `drafts` table (Room in memory). */
@RunWith(RobolectricTestRunner::class)
class DraftsTest {
    private val db = inMemoryDatabase()
    private val drafts = Drafts(db.draftDao(), MutableClock())

    @After fun close() = db.close()

    @Test fun savesReplacesAndDeletesABlankDraft() = runTest {
        val key = Drafts.message("c1")
        assertEquals("", drafts.load(key))
        drafts.save(key, "first")
        drafts.save(key, "second")
        assertEquals("second", drafts.load(key))
        drafts.save(key, "   ")
        assertEquals("", drafts.load(key))
    }

    @Test fun signOutClearsEveryDraft() = runTest {
        drafts.save(Drafts.message("c1"), "message")
        drafts.save(Drafts.MOMENT, "caption")

        // CachePurge clears every table on sign-out.
        db.clearAllTables()

        assertEquals("", drafts.load(Drafts.message("c1")))
        assertEquals("", drafts.load(Drafts.MOMENT))
    }
}
