package com.familyconnect.app.repository.routerepository

import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.model.Route

internal interface RouteRepository {
    /** Throws on network/HTTP error or when OSRM finds no route. */
    suspend fun drivingRoute(from: GeoPoint, to: GeoPoint): Route
}
