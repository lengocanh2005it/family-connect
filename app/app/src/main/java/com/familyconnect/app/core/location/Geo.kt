package com.familyconnect.app.core.location

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * A local east/north frame in metres around [originLat]/[originLon] (equirectangular).
 * Good to well under 1% over the few kilometres of one sharing session; not for long distances.
 */
internal class LocalFrame(private val originLat: Double, private val originLon: Double) {
    private val metresPerDegLon = METRES_PER_DEG * cos(originLat * PI / 180)

    fun east(lon: Double) = (lon - originLon) * metresPerDegLon
    fun north(lat: Double) = (lat - originLat) * METRES_PER_DEG

    companion object {
        /** Mean Earth radius 6 371 km × π / 180. */
        const val METRES_PER_DEG = 111_194.9

        /** Distance in metres between two nearby points. */
        fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val frame = LocalFrame(lat1, lon1)
            return hypot(frame.east(lon2), frame.north(lat2))
        }
    }
}
