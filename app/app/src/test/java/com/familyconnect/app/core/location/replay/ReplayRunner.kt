package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.AdaptiveUpdatePolicy
import com.familyconnect.app.core.location.EventAction
import com.familyconnect.app.core.location.EventUpdateConfig
import com.familyconnect.app.core.location.EventUpdatePolicy
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.location.MovementEstimator
import com.familyconnect.app.core.location.UpdateContext
import com.familyconnect.app.core.location.UpdatePolicy
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class EventTrace(val attemptTimesMs: List<Long>, val acknowledgedTimesMs: List<Long>)

internal object ReplayRunner {
    private const val MAX_RETRY_MS = 30_000L
    private const val EARTH_RADIUS_M = 6371008.8

    @OptIn(ExperimentalSerializationApi::class)
    private val reportJson = Json {
        prettyPrint = true
        encodeDefaults = true
        allowSpecialFloatingPointValues = true
    }

    fun run(fixtureFile: File, configFile: File, outFile: File?): String {
        val fixture = ReplayFixtureValidator.load(fixtureFile)
        val config = try {
            replayJson.decodeFromString<ReplayConfig>(configFile.readText())
        } catch (e: IllegalArgumentException) {
            throw ReplayInputException("${configFile.name}: cannot parse JSON: ${e.message}")
        }
        val report = reportJson.encodeToString(replay(fixture, config, sha256(fixtureFile))) + "\n"
        outFile?.apply {
            parentFile?.mkdirs()
            writeText(report)
        }
        return report
    }

    fun replay(
        fixture: ReplayFixture,
        config: ReplayConfig,
        fixtureSha256: String,
        eventConfig: EventUpdateConfig = EventUpdateConfig(),
    ): ReplayReport {
        ReplayFixtureValidator.validateConfig(config)
        return ReplayReport(
            fixture = ReportFixture(fixture.id, fixtureSha256),
            config = ReportConfig(
                policies = config.policies.map { ReportPolicyConfig(it.name) },
                seed = config.seed,
                gridMs = config.gridMs,
                fixWindowMs = config.fixWindowMs,
                freshnessMs = config.freshnessMs,
                maxResendAgeMs = config.maxResendAgeMs,
                randomLoss = config.randomLoss,
            ),
            policies = config.policies.map { spec ->
                evaluate(spec.name, fixture, config, eventConfig)
            },
        )
    }

    internal fun eventTrace(
        fixture: ReplayFixture,
        config: ReplayConfig,
        eventConfig: EventUpdateConfig = EventUpdateConfig(),
    ): EventTrace {
        val sender = sendEvent(fixture, config, eventConfig)
        return EventTrace(sender.attemptTimes, sender.acknowledgedTimes)
    }

    private fun policyFor(name: String): UpdatePolicy = when (name) {
        "fixed" -> FixedUpdatePolicy()
        "adaptive" -> AdaptiveUpdatePolicy()
        else -> throw ReplayInputException("config.json: policies: unknown policy \"$name\"")
    }

    private data class Sample(val capturedAt: Long, val lat: Double, val lon: Double, val accuracyM: Double)

    private data class Delivery(val deliveredAt: Long, val capturedAt: Long, val lat: Double, val lon: Double)

    private class SenderResult(
        val attempted: Int,
        val fixFailures: Int,
        val failedSends: Int,
        val lost: Int,
        val deliveries: List<Delivery>,
        val decisions: Map<String, Int>? = null,
        val attemptTimes: List<Long> = emptyList(),
        val acknowledgedTimes: List<Long> = emptyList(),
    )

    private fun evaluate(
        name: String,
        fixture: ReplayFixture,
        config: ReplayConfig,
        eventConfig: EventUpdateConfig,
    ): PolicyReport {
        val sender = if (name == "event") sendEvent(fixture, config, eventConfig) else send(policyFor(name), fixture, config)
        val duration = fixture.durationMs
        val deliveries = sender.deliveries.sortedWith(compareBy({ it.deliveredAt }, { it.capturedAt }))
        var nextDelivery = 0
        var held: Delivery? = null
        var heldDeliveredAt = 0L
        val errors = mutableListOf<Double>()
        val ages = mutableListOf<Double>()
        var gridPoints = 0
        var unknown = 0
        var noUsable = 0

        var t = 0L
        while (t <= duration) {
            while (nextDelivery < deliveries.size && deliveries[nextDelivery].deliveredAt <= t) {
                val delivery = deliveries[nextDelivery++]
                if (held == null || delivery.capturedAt > held!!.capturedAt) {
                    held = delivery
                    heldDeliveredAt = delivery.deliveredAt
                }
            }
            gridPoints++
            val current = held
            if (current == null) {
                unknown++
                noUsable++
            } else {
                val truth = truthAt(fixture.truth, t)
                errors += haversine(truth.lat, truth.lon, current.lat, current.lon)
                ages += (t - current.capturedAt) / 1000.0
                if (t - heldDeliveredAt > config.freshnessMs) noUsable++
            }
            t += config.gridMs
        }

        return PolicyReport(
            name = name,
            attempted = sender.attempted,
            fixFailures = sender.fixFailures,
            failedSends = sender.failedSends,
            lost = sender.lost,
            delivered = deliveries.count { it.deliveredAt <= duration },
            gridPoints = gridPoints,
            knownPoints = errors.size,
            unknownSeconds = round(unknown * config.gridMs / 1000.0),
            noUsableInformationSeconds = round(noUsable * config.gridMs / 1000.0),
            positionErrorM = if (errors.isEmpty()) null else Percentiles(round(percentile(errors, 0.5)), round(percentile(errors, 0.95))),
            captureAgeS = if (ages.isEmpty()) null else CaptureAge(
                median = round(percentile(ages, 0.5)),
                p95 = round(percentile(ages, 0.95)),
                max = round(ages.max()),
            ),
            parameters = if (name == "event") eventConfig else null,
            decisions = sender.decisions?.toSortedMap(),
        )
    }

    private fun send(policy: UpdatePolicy, fixture: ReplayFixture, config: ReplayConfig): SenderResult {
        val random = Random(config.seed)
        var nextAttemptMs = 0L
        var pending: Sample? = null
        var lastContext = UpdateContext()
        var attempted = 0
        var fixFailures = 0
        var failedSends = 0
        var lost = 0
        val deliveries = mutableListOf<Delivery>()

        while (nextAttemptMs <= fixture.durationMs) {
            val t = nextAttemptMs
            var sample = pending?.takeIf { t - it.capturedAt <= config.maxResendAgeMs }
            pending = null
            if (sample == null) {
                val observation = nearestObservation(fixture.observations, t, config.fixWindowMs)
                if (observation == null) {
                    fixFailures++
                    val interval = policy.next(lastContext.copy(batteryPct = batteryAt(fixture.battery, t))).interval
                    nextAttemptMs = t + min(interval.toMillis(), MAX_RETRY_MS)
                    continue
                }
                lastContext = UpdateContext(
                    speedMps = observation.speedMps?.toFloat(),
                    accuracyM = observation.accuracyM.toFloat(),
                )
                sample = Sample(observation.tMs, observation.lat, observation.lon, observation.accuracyM)
            }
            val sentAt = maxOf(t, sample.capturedAt)
            if (sentAt > fixture.durationMs) break
            attempted++
            val interval = policy.next(lastContext.copy(batteryPct = batteryAt(fixture.battery, sentAt))).interval
                .toMillis()
            when {
                windowAt(fixture.network, NetworkEventType.OUTAGE, sentAt) != null -> {
                    failedSends++
                    pending = sample
                    nextAttemptMs = sentAt + min(interval, MAX_RETRY_MS)
                }
                windowAt(fixture.network, NetworkEventType.LOSS, sentAt) != null ||
                    (config.randomLoss.enabled && random.nextDouble() < config.randomLoss.probability) -> {
                    lost++
                    nextAttemptMs = sentAt + interval
                }
                else -> {
                    val delayMs = windowAt(fixture.network, NetworkEventType.DELAY, sentAt)?.delayMs ?: 0L
                    deliveries += Delivery(sentAt + delayMs, sample.capturedAt, sample.lat, sample.lon)
                    nextAttemptMs = sentAt + interval
                }
            }
        }
        return SenderResult(attempted, fixFailures, failedSends, lost, deliveries)
    }

    private fun sendEvent(fixture: ReplayFixture, config: ReplayConfig, eventConfig: EventUpdateConfig): SenderResult {
        val random = Random(config.seed)
        val policy = EventUpdatePolicy(eventConfig)
        var replayMs = 0L
        val estimator = MovementEstimator { replayMs }
        var lastAckMs: Long? = null
        var pending: Sample? = null
        var attempted = 0
        var failedSends = 0
        var lost = 0
        val deliveries = mutableListOf<Delivery>()
        val decisions = sortedMapOf<String, Int>()
        val attemptTimes = mutableListOf<Long>()
        val acknowledgedTimes = mutableListOf<Long>()
        val observations = MovementReplay.firstObservationPerWindow(fixture.observations)
            .filter { it.tMs <= fixture.durationMs }

        for (observation in observations) {
            val t = observation.tMs
            replayMs = t
            val movement = observation.toMovementObservation()
            val reading = estimator.observe(movement)
            val decision = policy.decide(
                movement,
                reading,
                sinceStartMs = t,
                sinceAckMs = lastAckMs?.let { t - it },
                pendingAgeMs = pending?.let { t - it.capturedAt },
                batteryPct = batteryAt(fixture.battery, t),
            )
            val key = "${decision.action}:${decision.reason}"
            decisions[key] = (decisions[key] ?: 0) + 1
            if (decision.action == EventAction.HOLD) continue

            val retry = decision.action == EventAction.RETRY
            val sample = if (retry) pending else Sample(t, observation.lat, observation.lon, observation.accuracyM)
            if (sample == null) continue
            attempted++
            attemptTimes += t
            policy.attemptStarted(movement, reading, retry = retry)
            when {
                windowAt(fixture.network, NetworkEventType.OUTAGE, t) != null -> {
                    failedSends++
                    policy.failed()
                    pending = sample
                }
                windowAt(fixture.network, NetworkEventType.LOSS, t) != null ||
                    (config.randomLoss.enabled && random.nextDouble() < config.randomLoss.probability) -> {
                    lost++
                    policy.acknowledged(sample.lat, sample.lon, sample.accuracyM)
                    acknowledgedTimes += t
                    lastAckMs = t
                    pending = null
                }
                else -> {
                    val delayMs = windowAt(fixture.network, NetworkEventType.DELAY, t)?.delayMs ?: 0L
                    deliveries += Delivery(t + delayMs, sample.capturedAt, sample.lat, sample.lon)
                    policy.acknowledged(sample.lat, sample.lon, sample.accuracyM)
                    acknowledgedTimes += t
                    lastAckMs = t
                    pending = null
                }
            }
        }
        return SenderResult(attempted, 0, failedSends, lost, deliveries, decisions, attemptTimes, acknowledgedTimes)
    }

    private fun nearestObservation(observations: List<Observation>, t: Long, fixWindowMs: Long): Observation? {
        var best: Observation? = null
        for (observation in observations) {
            if (abs(observation.tMs - t) > fixWindowMs) continue
            if (best == null || abs(observation.tMs - t) < abs(best.tMs - t)) best = observation
        }
        return best
    }

    internal fun batteryAt(battery: List<BatteryEntry>?, t: Long): Int? =
        battery?.lastOrNull { it.tMs <= t }?.pct

    internal fun windowAt(network: List<NetworkEvent>?, type: NetworkEventType, t: Long): NetworkEvent? =
        network?.firstOrNull { it.type == type && t >= it.fromMs && t < it.toMs }

    internal fun truthAt(truth: List<TruthPoint>, t: Long): TruthPoint {
        truth.lastOrNull { it.tMs <= t }?.let { before ->
            val after = truth.firstOrNull { it.tMs > t } ?: return before
            val fraction = (t - before.tMs).toDouble() / (after.tMs - before.tMs)
            return TruthPoint(t, before.lat + (after.lat - before.lat) * fraction, before.lon + (after.lon - before.lon) * fraction)
        }
        return truth.first()
    }

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return EARTH_RADIUS_M * 2 * asin(sqrt(a))
    }

    internal fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val rank = ceil(p * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    internal fun round(value: Double): Double = Math.round(value * 1000) / 1000.0

    private fun sha256(file: File): String {
        val bytes = file.readText().replace("\r\n", "\n").toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
