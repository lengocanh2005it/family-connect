package com.familyconnect.app.core.location

import java.io.File
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateSendLogTest {
    @get:Rule val folder = TemporaryFolder()

    private val start = Instant.parse("2026-12-12T08:00:00Z")

    private fun entry(seq: Int, afterSeconds: Long, shareId: String = "share-1", reason: String = "STATIONARY") =
        SendLogEntry(shareId, seq, start.plusSeconds(afterSeconds), 90, reason, 0.2f, 80, 12.5f)

    @Test fun noSendsHaveNoStats() {
        assertNull(sendStats(emptyList(), "share-1"))
        assertNull(sendStats(listOf(entry(1, 0, shareId = "other")), "share-1"))
    }

    @Test fun oneSendMatchesOneBaselineSend() {
        assertEquals(SendStats(1, 1), sendStats(listOf(entry(1, 0)), "share-1"))
    }

    @Test fun baselineCountsEveryThirtySecondsAcrossTheSentSpan() {
        val sent = listOf(entry(1, 0), entry(2, 90), entry(3, 180))
        assertEquals(SendStats(sends = 3, baseline = 7), sendStats(sent, "share-1"))
    }

    @Test fun baselineRoundsPartialIntervalsDown() {
        assertEquals(SendStats(2, 1), sendStats(listOf(entry(1, 0), entry(2, 29)), "share-1"))
        assertEquals(SendStats(2, 2), sendStats(listOf(entry(1, 0), entry(2, 30)), "share-1"))
    }

    @Test fun repeatedSeqIsCountedOnceAndOtherSharesAreIgnored() {
        val sent = listOf(entry(1, 0), entry(1, 0), entry(2, 60), entry(1, 600, shareId = "share-2"))
        assertEquals(SendStats(2, 3), sendStats(sent, "share-1"))
    }

    @Test fun entriesAreAppendedToCsvAndSurviveARestart() = runTest {
        val file = File(folder.root, "f29/send-log.csv")
        val reports = mutableListOf<String>()
        val log = FileUpdateSendLog(file, StandardTestDispatcher(testScheduler), reports::add)
        log.record(entry(1, 0))
        log.record(SendLogEntry("share-1", 2, start.plusSeconds(90), 15, "MOVING", null, null, 8f))

        val lines = file.readLines()
        assertEquals("shareId,seq,sentAt,intervalSeconds,reason,speedMps,batteryPct,accuracyM", lines[0])
        assertEquals("share-1,2,2026-12-12T08:01:30Z,15,MOVING,,,8.0", lines[2])
        assertEquals("send share=share-1 seq=2 next=15s reason=MOVING sends=2 baseline30s=4", reports.last())

        val restarted = FileUpdateSendLog(file, StandardTestDispatcher(testScheduler))
        assertEquals(
            listOf(entry(1, 0), SendLogEntry("share-1", 2, start.plusSeconds(90), 15, "MOVING", null, null, 8f)),
            restarted.entries().first(),
        )
    }

    @Test fun malformedRowsAreSkipped() = runTest {
        val file = folder.newFile("send-log.csv")
        file.writeText(
            "shareId,seq,sentAt,intervalSeconds,reason,speedMps,batteryPct,accuracyM\n" +
                "share-1,x,2026-12-12T08:00:00Z,90,STATIONARY,,,\n" +
                "share-1,1,not-a-time,90,STATIONARY,,,\n" +
                "share-1,1,2026-12-12T08:00:00Z,90\n" +
                ",1,2026-12-12T08:00:00Z,90,STATIONARY,,,\n" +
                "share-1,1,2026-12-12T08:00:00Z,90,STATIONARY,0.2,80,12.5\n",
        )
        val log = FileUpdateSendLog(file, StandardTestDispatcher(testScheduler))
        assertEquals(listOf(entry(1, 0)), log.entries().first())
    }

    @Test fun anEmptyExistingFileGetsAHeaderSoTheFirstRowSurvivesARestart() = runTest {
        val file = folder.newFile("send-log.csv")
        FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).record(entry(1, 0))

        assertEquals("shareId,seq,sentAt,intervalSeconds,reason,speedMps,batteryPct,accuracyM", file.readLines().first())
        assertEquals(listOf(entry(1, 0)), FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).entries().first())
    }

    @Test fun theLogKeepsOnlyTheNewestRows() = runTest {
        val file = File(folder.root, "send-log.csv")
        val log = FileUpdateSendLog(file, StandardTestDispatcher(testScheduler))
        repeat(2_001) { log.record(entry(it + 1, it * 90L)) }

        val kept = FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).entries().first()
        assertEquals(2_000, kept.size)
        assertEquals(2, kept.first().seq)
        assertEquals(2_001, kept.last().seq)
        assertEquals(2_001, file.readLines().size)
    }

    @Test fun anUnreadableLogReadsAsEmpty() = runTest {
        val directory = folder.newFolder("send-log.csv")
        assertEquals(emptyList<SendLogEntry>(), FileUpdateSendLog(directory, StandardTestDispatcher(testScheduler)).entries().first())
    }

    @Test fun aTornLastLineIsRewrittenInsteadOfAppendedTo() = runTest {
        val file = folder.newFile("send-log.csv")
        file.writeText(
            "shareId,seq,sentAt,intervalSeconds,reason,speedMps,batteryPct,accuracyM\n" +
                "share-1,1,2026-12-12T08:00:00Z,90,STATIONARY,0.2,80,12.5\n" +
                "share-1,2,2026-12-12T08:0",
        )
        FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).record(entry(3, 180))
        FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).record(entry(4, 270))

        assertEquals(
            listOf(entry(1, 0), entry(3, 180), entry(4, 270)),
            FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).entries().first(),
        )
        assertEquals(4, file.readLines().size)
    }

    @Test fun recordingAfterAMissingFileCreatesItWithAHeader() = runTest {
        val file = File(folder.root, "nested/dir/send-log.csv")
        FileUpdateSendLog(file, StandardTestDispatcher(testScheduler)).record(entry(1, 0))
        assertTrue(file.exists())
        assertEquals(2, file.readLines().size)
    }
}
