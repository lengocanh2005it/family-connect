package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AdaptiveSendController
import com.familyconnect.app.core.location.FixedUpdatePolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The F29 replay experiment. Run it with
 * `./gradlew :app:testDebugUnitTest --tests '*ReplayExperimentTest*'` (from `app/`);
 * the table is written to `app/app/build/reports/f29/replay.md`. No phone, network or real data.
 */
class ReplayExperimentTest {
    /** Every policy under comparison. Each factory gives a fresh instance per replay. */
    private val policies: List<() -> ReplayPolicy> = listOf(
        { IntervalReplayPolicy(FixedUpdatePolicy, "fixed-30s") },
        { AdaptiveReplayPolicy(AdaptiveSendController(acquisition = null), "events-at-15s") },
        { AdaptiveReplayPolicy(AdaptiveSendController(), "events+adaptive-acquisition") },
    )

    @Test fun writesTheComparisonTable() {
        val results = SyntheticTraces.all.flatMap { spec ->
            val trace = SyntheticTraces.generate(spec)
            policies.map { ReplayHarness.run(trace, it()) }
        }
        assertEquals(SyntheticTraces.all.size * policies.size, results.size)
        val report = ReplayReport.markdown(results)
        File("build/reports/f29").apply { mkdirs() }.resolve("replay.md").writeText(report)
        println(report)
    }
}
