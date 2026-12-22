package com.familyconnect.app.core.location.replay

import com.familyconnect.app.core.location.EventUpdateConfig
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal class ReplayInputException(message: String) : Exception(message)

@Serializable
internal data class ReplayFixture(
    val schemaVersion: Int = 1,
    val id: String,
    val description: String = "",
    val durationMs: Long,
    val truth: List<TruthPoint>,
    val observations: List<Observation>,
    val battery: List<BatteryEntry>? = null,
    val network: List<NetworkEvent>? = null,
)

@Serializable
internal data class TruthPoint(val tMs: Long, val lat: Double, val lon: Double)

@Serializable
internal data class Observation(
    val tMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val speedMps: Double? = null,
)

@Serializable
internal data class BatteryEntry(val tMs: Long, val pct: Int)

@Serializable
internal data class NetworkEvent(
    val type: NetworkEventType,
    val fromMs: Long,
    val toMs: Long,
    val delayMs: Long = 0,
)

@Serializable
internal enum class NetworkEventType {
    @SerialName("outage") OUTAGE,
    @SerialName("delay") DELAY,
    @SerialName("loss") LOSS,
}

@Serializable
internal data class ReplayConfig(
    val policies: List<PolicyConfig> = listOf(PolicyConfig("fixed"), PolicyConfig("adaptive")),
    val seed: Long = 42,
    val gridMs: Long = 1000,
    val fixWindowMs: Long = 5000,
    val freshnessMs: Long = 120000,
    // Mirrors LocationSharingController.MAX_RESEND_AGE (private there, 2 minutes) on purpose.
    val maxResendAgeMs: Long = 120000,
    val randomLoss: RandomLossConfig = RandomLossConfig(),
)

@Serializable
internal data class PolicyConfig(val name: String)

@Serializable
internal data class RandomLossConfig(val enabled: Boolean = false, val probability: Double = 0.0)

@Serializable
internal data class ReplayReport(
    val schemaVersion: Int = 1,
    val fixture: ReportFixture,
    val config: ReportConfig,
    val policies: List<PolicyReport>,
)

@Serializable
internal data class ReportFixture(val id: String, val sha256: String)

@Serializable
internal data class ReportConfig(
    val policies: List<ReportPolicyConfig>,
    val seed: Long,
    val gridMs: Long,
    val fixWindowMs: Long,
    val freshnessMs: Long,
    val maxResendAgeMs: Long,
    val randomLoss: RandomLossConfig,
)

@Serializable
internal data class ReportPolicyConfig(val name: String)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class PolicyReport(
    val name: String,
    val attempted: Int,
    val fixFailures: Int,
    val failedSends: Int,
    val lost: Int,
    val delivered: Int,
    val gridPoints: Int,
    val knownPoints: Int,
    val unknownSeconds: Double,
    val noUsableInformationSeconds: Double,
    // Null when no grid point is known (nothing delivered): there is no data to summarise.
    val positionErrorM: Percentiles?,
    val captureAgeS: CaptureAge?,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val parameters: EventUpdateConfig? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val decisions: Map<String, Int>? = null,
)

@Serializable
internal data class Percentiles(val median: Double, val p95: Double)

@Serializable
internal data class CaptureAge(val median: Double, val p95: Double, val max: Double)

@Serializable
internal data class MovementStateChange(val tMs: Long, val state: String, val reason: String)

@Serializable
internal data class MovementReport(val schemaVersion: Int, val fixtureId: String, val changes: List<MovementStateChange>)
