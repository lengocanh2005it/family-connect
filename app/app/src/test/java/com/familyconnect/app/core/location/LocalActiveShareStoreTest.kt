package com.familyconnect.app.core.location

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertTrue
import com.familyconnect.app.api.location.LocationSample
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalActiveShareStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun pendingSampleAndConfirmedShareSurviveClosingTheDataStore() = runTest {
        val file = File(folder.root, "shares.preferences_pb")
        val now = Instant.parse("2026-12-04T03:15:00Z")
        val sample = LocationSample("sample", 1, 10.0, 106.0, 12.0, now)
        val pending = LocationSharingState.Active("share", "family", now.plusSeconds(900), 0, null, sample)
        val confirmed = pending.copy(lastSeq = 1, lastSentAt = now, pendingSample = null)
        fun open(job: Job, at: Instant = now) = LocalActiveShareStore(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file },
            Json { ignoreUnknownKeys = true },
            Clock.fixed(at, ZoneOffset.UTC),
        )

        val firstJob = Job()
        try {
            val store = open(firstJob)
            store.write("expired", pending.copy(expiresAt = now.minusSeconds(24 * 3600 + 1)))
            store.write("a", pending)
            store.write("b", confirmed)
            store.writePendingCreate("a", PendingCreateShare("cmd-1", "family", now.plusSeconds(900), listOf("u2"), false))
            store.writePendingStopAll("a", PendingStopAll("stop-command", true))
        } finally {
            firstJob.cancelAndJoin()
        }
        val secondJob = Job()
        try {
            val reopened = open(secondJob)
            assertEquals(pending, reopened.read("a"))
            assertEquals(confirmed, reopened.read("b"))
            assertEquals("cmd-1", reopened.readPendingCreate("a")?.commandId)
            assertEquals(PendingStopAll("stop-command", true), reopened.readPendingStopAll("a"))
            assertNull(reopened.readPendingStopAll("b"))
            reopened.writePendingStopAll("a", null)
            assertNull(reopened.readPendingStopAll("a"))
            reopened.writePendingCreate("a", null)
            assertNull(reopened.readPendingCreate("a"))
            reopened.write("a", null)
            assertNull(reopened.read("a"))
            assertEquals(confirmed, reopened.read("b"))
        } finally {
            secondJob.cancelAndJoin()
        }
        val thirdJob = Job()
        try {
            assertNull(open(thirdJob, now.minusSeconds(60)).read("expired"))
        } finally {
            thirdJob.cancelAndJoin()
        }
    }

    @Test fun unreadableRecordsAreDroppedInsteadOfThrowing() = runTest {
        val file = File(folder.root, "corrupt.preferences_pb")
        val now = Instant.parse("2026-12-04T03:15:00Z")
        val job = Job()
        try {
            val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
            data.edit {
                it[stringPreferencesKey("a")] = "{not json"
                it[stringPreferencesKey("other")] = """{"shareId":"s"}"""
                it[stringPreferencesKey("pending_create:a")] = "garbage"
            }
            val store = LocalActiveShareStore(data, Json { ignoreUnknownKeys = true }, Clock.fixed(now, ZoneOffset.UTC))
            assertNull(store.read("a"))
            assertNull(store.readPendingCreate("a"))
            assertTrue(data.data.first().asMap().isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }
}
