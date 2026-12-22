package com.familyconnect.app.core.location.replay

import java.io.File
import org.junit.Test

/**
 * Thin manual entry: `REPLAY_FIXTURE=<file> REPLAY_CONFIG=<file> ./gradlew :app:testDebugUnitTest --tests '*ReplayEntry'`.
 * Without variables it replays every fixture with the default config.
 */
class ReplayEntry {
    @Test fun replay() {
        val resources = listOf(File("src/test/resources/replay"), File("app/app/src/test/resources/replay"))
            .first { it.isDirectory }
        val fixturePath = System.getenv("REPLAY_FIXTURE")
        val configPath = System.getenv("REPLAY_CONFIG")
        val outPath = System.getenv("REPLAY_OUT")
        val fixtures = if (fixturePath != null) listOf(File(fixturePath))
        else resources.resolve("fixtures").listFiles { file -> file.extension == "json" }.orEmpty().sorted()
        for (fixture in fixtures) {
            val config = File(configPath ?: resources.resolve("config/default.json").path)
            val out = File(outPath ?: "build/replay/${fixture.nameWithoutExtension}.report.json")
            ReplayRunner.run(fixture, config, out)
            val movementOut = File(out.parentFile ?: File("."), "${fixture.nameWithoutExtension}.movement.json")
            MovementReplay.run(fixture, movementOut)
        }
    }
}
