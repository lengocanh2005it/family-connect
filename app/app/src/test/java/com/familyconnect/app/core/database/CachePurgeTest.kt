package com.familyconnect.app.core.database

import com.familyconnect.app.testing.inMemoryDatabase
import com.familyconnect.app.dto.MyFamilyResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CachePurgeTest {
    @Test fun purgesOnEverySignOutButNotWhileSignedIn() = runTest {
        val signedOut = MutableStateFlow(false)
        var purges = 0
        CachePurge(signedOut, { purges++ }, backgroundScope).start()
        runCurrent()
        assertEquals(0, purges)

        signedOut.value = true
        runCurrent()
        signedOut.value = false
        runCurrent()
        signedOut.value = true
        runCurrent()

        assertEquals(2, purges)
    }

    @Test fun clearingTheDatabaseLeavesNoCachedRowsOrCursors() = runTest {
        val db = inMemoryDatabase()
        val dao = db.cacheDao()
        dao.saveProfile(CachedProfileEntity(userId = "me"))
        dao.replaceFamilies(listOf(CachedFamilyEntity("home", "Home", "OWNER", 0)), 1L)
        dao.applyMessageChanges("c1", emptyList(), emptySet(), "cursor", 1L)

        db.clearAllTables()

        assertNull(dao.myUserId())
        assertEquals(emptyList<MyFamilyResponse>(), dao.families().map { it.toDto() })
        assertNull(dao.sync(SyncStreams.messages("c1")))
        db.close()
    }
}
