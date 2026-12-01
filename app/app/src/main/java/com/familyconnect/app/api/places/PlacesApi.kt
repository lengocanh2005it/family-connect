package com.familyconnect.app.api.places

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinPage
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.CreateCheckinRequest
import com.familyconnect.app.dto.CreateSavedPlaceRequest
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.dto.UpdateSavedPlaceRequest

/** Saved places (F08) and manual check-ins (F09). */
interface PlacesApi {
    suspend fun places(familyId: String): ApiResult<List<SavedPlaceResponse>>
    suspend fun createPlace(familyId: String, request: CreateSavedPlaceRequest): ApiResult<SavedPlaceResponse>
    suspend fun updatePlace(familyId: String, placeId: String, request: UpdateSavedPlaceRequest): ApiResult<SavedPlaceResponse>
    suspend fun deletePlace(familyId: String, placeId: String): ApiResult<Unit>
    suspend fun checkin(familyId: String, request: CreateCheckinRequest): ApiResult<CheckinResponse>
    suspend fun timeline(familyId: String, cursor: String?, limit: Int?): ApiResult<CheckinPage>
}
