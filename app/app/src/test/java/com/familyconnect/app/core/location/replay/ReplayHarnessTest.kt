package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.FixedUpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayHarnessTest {
    private fun fixed30() = IntervalReplayPolicy(FixedUpdatePolicy, "fixed-30s")

    private fun resource(name: String) =
        TraceCsv.parse(name, javaClass.classLoader!!.getResource("f29/$name")!!.readText())

    private fun still(seconds: Int, network: List<NetworkEvent> = emptyList()) = Trace(
        "still",
        (0..seconds).map { TracePoint(it * 1000L, 0.5, 0.5, Observation(0.5, 0.5, 10.0)) },
        network,
    )

    @Test fun handCheckedStationaryFixture() {
        val r = ReplayHarness.run(resource("stationary-handcheck.csv"), fixed30())
        // Sends at 0, 30 and 60 s. Grid 0..60 s = 61 ticks, all known; ages 0..29 twice plus one 0.
        assertEquals(listOf(0L, 30_000L, 60_000L), r.deliveries.map { it.capturedAtMs })
        assertEquals(3, r.attempts)
        assertEquals(0, r.unknownS)
        assertEquals(10.0, r.medianErrorM, 0.01)
        assertEquals(10.0, r.p95ErrorM, 0.01)
        assertEquals(14.0, r.medianAgeS, 0.0) // 31st of 61 sorted ages
        assertEquals(28.0, r.p95AgeS, 0.0) // 58th of 61
        assertEquals(29.0, r.maxAgeS, 0.0)
    }

    @Test fun sameTraceAndPolicyGiveIdenticalResults() {
        SyntheticTraces.all.forEach { spec ->
            val trace = SyntheticTraces.generate(spec)
            val first = ReplayHarness.run(trace, fixed30())
            assertEquals(first, ReplayHarness.run(SyntheticTraces.generate(spec), fixed30()))
            assertEquals(first, ReplayHarness.run(TraceCsv.parse(trace.id, TraceCsv.write(trace)), fixed30()))
        }
    }

    @Test fun anOutageFailsSendsAndAgesWhatTheReceiverHolds() {
        val r = ReplayHarness.run(SyntheticTraces.generate(SyntheticTraces.gapsAndOutage), fixed30())
        // Ticks at 210 and 240 s have no fix (missing 200..259 s); ticks 420..510 s fall in the outage.
        assertEquals(4, r.failed)
        assertTrue(r.deliveries.none { it.capturedAtMs in 200_000 until 260_000 })
        assertEquals(149.0, r.maxAgeS, 0.0) // last delivery captured at 390 s, next at 540 s
        assertEquals(29, r.staleS) // ages 121..149 s
        assertEquals(608_000L, r.deliveries.single { it.capturedAtMs == 600_000L }.deliveredAtMs)
    }

    @Test fun aDelayedOlderSampleNeverReplacesANewerOne() {
        val r = ReplayHarness.run(still(60, listOf(NetworkEvent.Delay(0, 1_000, 50_000))), fixed30())
        assertEquals(30, r.unknownS) // first sample arrives only at 50 s; the 30 s sample arrives at once
        assertEquals(29.0, r.maxAgeS, 0.0) // at 50 s the receiver keeps the 30 s sample, not the delayed 0 s one
    }

    @Test fun rejectsInvalidInputWithTheRow() {
        val header = TraceCsv.HEADER
        fun bad(row: String) = assertThrows(IllegalArgumentException::class.java) { TraceCsv.parse("bad", "$header\n0,0.5,0.5,0.5,0.5,5,,\n$row") }
        assertTrue(bad("0,0.5,0.5,0.5,0.5,5,,").message!!.contains("not after the previous row"))
        assertTrue(bad("1,NaN,0.5,0.5,0.5,5,,").message!!.contains("invalid truth"))
        assertTrue(bad("1,0.5,0.5,0.5,0.5,0,,").message!!.contains("accuracy"))
        assertTrue(bad("1,0.5,0.5,0.5,,5,,").message!!.contains("all present or all empty"))
        assertTrue(bad("1,0.5,0.5,91,0.5,5,,").message!!.contains("invalid observed"))
    }
}
