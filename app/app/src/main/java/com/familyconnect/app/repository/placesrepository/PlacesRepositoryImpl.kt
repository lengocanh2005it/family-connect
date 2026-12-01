package com.familyconnect.app.repository.placesrepository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.familyconnect.app.api.places.PlacesApi
import com.familyconnect.app.core.location.FusedLocationSource
import com.familyconnect.app.dto.CheckinFixDto
import com.familyconnect.app.dto.CreateCheckinRequest
import com.familyconnect.app.dto.CreateSavedPlaceRequest
import com.familyconnect.app.dto.UpdateSavedPlaceRequest
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.familyContext
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

internal class PlacesRepositoryImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val api: PlacesApi,
    private val chat: ChatRepository,
    private val location: FusedLocationSource,
) : PlacesRepository {
    override suspend fun context() = chat.familyContext(null)

    override suspend fun places(familyId: String) = api.places(familyId)

    override suspend fun createPlace(familyId: String, requestId: String, draft: PlaceDraft) =
        api.createPlace(familyId, CreateSavedPlaceRequest(requestId, draft.name, draft.lat, draft.lon, draft.visibility))

    // The editor always sends every field; PATCH accepts that.
    override suspend fun updatePlace(familyId: String, placeId: String, draft: PlaceDraft) =
        api.updatePlace(familyId, placeId, UpdateSavedPlaceRequest(draft.name, draft.lat, draft.lon, draft.visibility))

    override suspend fun deletePlace(familyId: String, placeId: String) = api.deletePlace(familyId, placeId)

    override suspend fun checkin(familyId: String, requestId: String, placeId: String, type: String, fix: CheckinFixDto?) =
        api.checkin(familyId, CreateCheckinRequest(requestId, placeId, type, fix))

    override suspend fun timeline(familyId: String, cursor: String?) = api.timeline(familyId, cursor, PAGE_SIZE)

    override suspend fun currentFix(): CheckinFixDto? {
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        return try {
            val fix = location.currentLocation(precise = fine)
            CheckinFixDto(fix.latitude, fix.longitude, fix.accuracy.toDouble(), Instant.ofEpochMilli(fix.time).toString())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // No fix: the check-in is still sent and the server records it UNVERIFIED.
            null
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val PAGE_SIZE = 30
    }
}
