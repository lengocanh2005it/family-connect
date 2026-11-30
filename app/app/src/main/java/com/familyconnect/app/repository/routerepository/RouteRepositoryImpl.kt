package com.familyconnect.app.repository.routerepository

import com.familyconnect.app.api.routing.OsrmService
import com.familyconnect.app.model.GeoPoint
import com.familyconnect.app.model.Route
import java.io.IOException
import java.util.Locale
import javax.inject.Inject

internal class RouteRepositoryImpl @Inject constructor(private val service: OsrmService) : RouteRepository {
    override suspend fun drivingRoute(from: GeoPoint, to: GeoPoint): Route {
        val response = service.route("${format(from)};${format(to)}")
        if (!response.isSuccessful) throw IOException("OSRM HTTP ${response.code()}")
        val body = response.body()
        val route = body?.routes?.firstOrNull()
        if (body?.code != "Ok" || route == null || route.geometry.coordinates.size < 2 ||
            route.geometry.coordinates.any { it.size < 2 }
        ) {
            throw IOException("No route")
        }
        return Route(
            distanceMeters = route.distance,
            durationSeconds = route.duration,
            points = route.geometry.coordinates.map { GeoPoint(latitude = it[1], longitude = it[0]) },
        )
    }

    private fun format(point: GeoPoint): String =
        String.format(Locale.US, "%.6f,%.6f", point.longitude, point.latitude)
}
