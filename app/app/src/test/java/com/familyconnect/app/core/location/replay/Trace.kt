package com.familyconnect.app.core.location.replay

/** What the phone reported: an actual fix with the OS accuracy (68% radius, metres). Speed and provider are optional. */
internal data class Observation(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val speedMps: Double? = null,
    val provider: String = "fused",
)

/**
 * One row of a trace at relative monotonic time [tMs]: the ground-truth position and what the phone
 * observed at that moment. [obs] is null for a missing fix (timeout, GPS off).
 */
internal data class TracePoint(val tMs: Long, val truthLat: Double, val truthLon: Double, val obs: Observation?)

/** Network conditions for sends attempted in `[fromMs, toMs)`. */
internal sealed interface NetworkEvent {
    val fromMs: Long
    val toMs: Long

    /** Sends fail; the sender learns it at once (the HTTP call errors). */
    data class Outage(override val fromMs: Long, override val toMs: Long) : NetworkEvent

    /** Sends succeed but reach the receiver [delayMs] later. */
    data class Delay(override val fromMs: Long, override val toMs: Long, val delayMs: Long) : NetworkEvent
}

/** A replay input. [id] names the fixture (and seed) in every report. Synthetic coordinates only. */
internal class Trace(val id: String, val points: List<TracePoint>, val network: List<NetworkEvent> = emptyList()) {
    init {
        require(points.isNotEmpty()) { "$id: a trace needs at least one point" }
        points.forEachIndexed { i, p ->
            require(i == 0 || p.tMs > points[i - 1].tMs) { "$id row $i: time ${p.tMs} ms is not after the previous row" }
            requireCoordinate(p.truthLat, p.truthLon) { "$id row $i: invalid truth coordinate" }
            p.obs?.let { o ->
                requireCoordinate(o.lat, o.lon) { "$id row $i: invalid observed coordinate" }
                require(o.accuracyM.isFinite() && o.accuracyM > 0) { "$id row $i: accuracy must be a positive number" }
                require(o.speedMps == null || (o.speedMps.isFinite() && o.speedMps >= 0)) { "$id row $i: invalid speed" }
            }
        }
        network.forEach { require(it.toMs > it.fromMs) { "$id: network event $it ends before it starts" } }
    }

    val startMs get() = points.first().tMs
    val endMs get() = points.last().tMs

    fun network(atMs: Long): NetworkEvent? = network.firstOrNull { atMs >= it.fromMs && atMs < it.toMs }

    private inline fun requireCoordinate(lat: Double, lon: Double, message: () -> String) =
        require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0, message)
}
