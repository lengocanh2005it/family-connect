package com.familyconnect.app.core.location.replay

/**
 * Trace file format (UTF-8 CSV, one row per point, times relative and strictly increasing):
 *
 * ```
 * # network,outage,<from_s>,<to_s>
 * # network,delay,<from_s>,<to_s>,<delay_s>
 * t_s,truth_lat,truth_lon,obs_lat,obs_lon,accuracy_m,speed_mps,provider
 * 0,0.5,0.5,0.50009,0.5,10,,fused
 * 5,0.5,0.5,,,,,            <- missing fix: all obs columns empty
 * ```
 * Other `#` lines are comments. Coordinates must be synthetic.
 */
internal object TraceCsv {
    const val HEADER = "t_s,truth_lat,truth_lon,obs_lat,obs_lon,accuracy_m,speed_mps,provider"

    fun parse(id: String, text: String): Trace {
        val network = mutableListOf<NetworkEvent>()
        val points = mutableListOf<TracePoint>()
        text.lineSequence().map { it.trim() }.forEachIndexed { n, line ->
            val where = "$id line ${n + 1}"
            when {
                line.isEmpty() || line == HEADER -> Unit
                line.startsWith("# network,") -> network += parseNetwork(where, line.removePrefix("# network,").split(","))
                line.startsWith("#") -> Unit
                else -> points += parsePoint(where, line.split(","))
            }
        }
        return Trace(id, points, network)
    }

    fun write(trace: Trace): String = buildString {
        trace.network.forEach {
            when (it) {
                is NetworkEvent.Outage -> appendLine("# network,outage,${s(it.fromMs)},${s(it.toMs)}")
                is NetworkEvent.Delay -> appendLine("# network,delay,${s(it.fromMs)},${s(it.toMs)},${s(it.delayMs)}")
            }
        }
        appendLine(HEADER)
        trace.points.forEach { p ->
            val o = p.obs
            val obs = if (o == null) ",,,," else "${o.lat},${o.lon},${o.accuracyM},${o.speedMps ?: ""},${o.provider}"
            appendLine("${s(p.tMs)},${p.truthLat},${p.truthLon},$obs")
        }
    }

    private fun parsePoint(where: String, cols: List<String>): TracePoint {
        require(cols.size == 8) { "$where: expected 8 columns, found ${cols.size}" }
        val obsCols = cols.subList(3, 6)
        require(obsCols.all { it.isEmpty() } || obsCols.none { it.isEmpty() }) {
            "$where: obs_lat, obs_lon and accuracy_m must be all present or all empty"
        }
        val obs = if (obsCols[0].isEmpty()) null else Observation(
            lat = num(where, cols[3]),
            lon = num(where, cols[4]),
            accuracyM = num(where, cols[5]),
            speedMps = cols[6].takeIf { it.isNotEmpty() }?.let { num(where, it) },
            provider = cols[7].ifEmpty { "fused" },
        )
        return TracePoint(ms(where, cols[0]), num(where, cols[1]), num(where, cols[2]), obs)
    }

    private fun parseNetwork(where: String, cols: List<String>): NetworkEvent = when (cols.firstOrNull()) {
        "outage" -> NetworkEvent.Outage(ms(where, cols[1]), ms(where, cols[2]))
        "delay" -> NetworkEvent.Delay(ms(where, cols[1]), ms(where, cols[2]), ms(where, cols[3]))
        else -> throw IllegalArgumentException("$where: unknown network event ${cols.firstOrNull()}")
    }

    private fun num(where: String, text: String) =
        text.toDoubleOrNull() ?: throw IllegalArgumentException("$where: '$text' is not a number")

    private fun ms(where: String, seconds: String) = Math.round(num(where, seconds) * 1000)

    private fun s(ms: Long) = if (ms % 1000 == 0L) "${ms / 1000}" else "${ms / 1000.0}"
}
