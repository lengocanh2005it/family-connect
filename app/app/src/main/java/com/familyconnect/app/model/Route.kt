package com.familyconnect.app.model

internal data class Route(
    val distanceMeters: Double,
    val durationSeconds: Double,
    val points: List<GeoPoint>,
)
