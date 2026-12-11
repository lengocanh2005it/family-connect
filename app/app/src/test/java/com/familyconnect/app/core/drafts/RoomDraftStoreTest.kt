package com.familyconnect.app.core.drafts

import com.familyconnect.app.core.cache.CachePolicy
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomDraftStoreTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC)
    private val policy = CachePolicy(clock)
    private val dao = FakeDraftDao()
    private val store = RoomDraftStore(dao, Json, clock, policy)
    private val draft = MomentDraft(listOf(DraftPhoto("content://test/photo1.jpg", 1)), caption = "Private")

    @Test
    fun savesAndReadsDraftsInTheSameEpoch() = runBlocking {
        val epoch = store.epoch()
        store.saveMomentDraft(epoch, draft)
        store.saveMessageDraft(epoch, "family-1", "conv-1", "Half")

        assertEquals(draft, store.momentDraft(epoch))
        assertEquals("Half", store.messageDraft(epoch, "conv-1"))
    }

    @Test
    fun flushReportsAFailedMomentWriteUntilALaterOneSucceeds() = runBlocking {
        val epoch = store.epoch()
        dao.failMomentWrites = true
        store.saveMomentDraft(epoch, draft)
        assertFalse(store.flush())

        dao.failMomentWrites = false
        store.saveMomentDraft(epoch, draft)
        assertTrue(store.flush())
        assertEquals(draft, store.momentDraft(epoch))
    }

    @Test
    fun writesQueuedBeforeAPurgeAreDropped() = runBlocking {
        val epoch = store.epoch()
        policy.purge {}
        store.saveMomentDraft(epoch, draft)
        store.saveMessageDraft(epoch, "family-1", "conv-1", "Half")
        assertFalse(store.flush())

        assertTrue(dao.moments.isEmpty())
        assertTrue(dao.messages.isEmpty())

        store.saveMomentDraft(store.epoch(), draft)
        assertTrue(store.flush())
        assertEquals(draft, store.momentDraft(store.epoch()))
    }

    @Test
    fun aScreenFromBeforeThePurgeCannotReadTheNextAccountsDrafts() = runBlocking {
        val old = store.epoch()
        policy.purge {}
        store.saveMomentDraft(store.epoch(), draft)
        store.flush()

        assertNull(store.momentDraft(old))
        assertEquals(draft, store.momentDraft(store.epoch()))
    }
}
