package com.familyconnect.app.repository.placesrepository

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinFixDto
import com.familyconnect.app.dto.CheckinPage
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.repository.FamilyContext

/** A place as the editor sends it. */
data class PlaceDraft(val name: String, val lat: Double, val lon: Double, val visibility: String)

interface PlacesRepository {
    /** The caller's first family, or Success(null) when the caller is in none. */
    suspend fun context(): ApiResult<FamilyContext?>

    /** Every SHARED place of the family and the caller's own PRIVATE ones, newest first. */
    suspend fun places(familyId: String): ApiResult<List<SavedPlaceResponse>>

    /** Idempotent by [requestId]. */
    suspend fun createPlace(familyId: String, requestId: String, draft: PlaceDraft): ApiResult<SavedPlaceResponse>
    suspend fun updatePlace(familyId: String, placeId: String, draft: PlaceDraft): ApiResult<SavedPlaceResponse>
    suspend fun deletePlace(familyId: String, placeId: String): ApiResult<Unit>

    /** IN or OUT at [placeId]. Idempotent by [requestId]. The server decides VERIFIED from [fix]. */
    suspend fun checkin(familyId: String, requestId: String, placeId: String, type: String, fix: CheckinFixDto?): ApiResult<CheckinResponse>

    /** One timeline page, newest first. */
    suspend fun timeline(familyId: String, cursor: String?): ApiResult<CheckinPage>

    /** A fresh fix when location is already allowed; null otherwise. Never asks for the permission. */
    suspend fun currentFix(): CheckinFixDto?
}
