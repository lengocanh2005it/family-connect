package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

@Serializable
internal data class OsrmRouteResponse(val code: String, val routes: List<OsrmRoute> = emptyList())

@Serializable
internal data class OsrmRoute(val distance: Double, val duration: Double, val geometry: OsrmGeometry)

@Serializable
internal data class OsrmGeometry(val coordinates: List<List<Double>>)
