package com.familyconnect.app.api.routing

import com.familyconnect.app.dto.OsrmRouteResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

internal interface OsrmService {
    @GET("route/v1/driving/{coordinates}")
    suspend fun route(
        @Path("coordinates", encoded = true) coordinates: String,
        @Query("overview") overview: String = "full",
        @Query("geometries") geometries: String = "geojson",
    ): Response<OsrmRouteResponse>
}
