package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CheckinFixDto
import com.familyconnect.app.dto.CheckinPage
import com.familyconnect.app.dto.CheckinResponse
import com.familyconnect.app.dto.PlaceVisibility
import com.familyconnect.app.dto.SavedPlaceResponse
import com.familyconnect.app.repository.FamilyContext
import com.familyconnect.app.repository.placesrepository.PlaceDraft
import com.familyconnect.app.repository.placesrepository.PlacesRepository

internal fun place(id: String, createdBy: String = ME, name: String = "Place $id", visibility: String = PlaceVisibility.SHARED) =
    SavedPlaceResponse(id, FAMILY, createdBy, name, 10.76, 106.66, visibility, "2026-12-01T08:00:00Z", "2026-12-01T08:00:00Z")

internal fun checkin(id: String, placeId: String = "p1", type: String = "IN", userId: String = ME, verification: String = "UNVERIFIED") =
    CheckinResponse(id, FAMILY, userId, placeId, "Place $placeId", "r-$id", type, "MANUAL", verification, "2026-12-01T09:00:00Z")

/** Results are scripted per call; every call is recorded. */
internal class FakePlacesRepository : PlacesRepository {
    data class CheckinCall(val requestId: String, val placeId: String, val type: String, val fix: CheckinFixDto?)

    var context: ApiResult<FamilyContext?> = ApiResult.Success(FamilyContext(FAMILY, ME, mapOf(ME to "Me", "user-other" to "Other")))
    var placesResult: ApiResult<List<SavedPlaceResponse>> = ApiResult.Success(emptyList())
    var createResult: (String, PlaceDraft) -> ApiResult<SavedPlaceResponse> = { requestId, draft ->
        ApiResult.Success(place("new-$requestId", name = draft.name, visibility = draft.visibility).copy(lat = draft.lat, lon = draft.lon))
    }
    val creates = mutableListOf<Pair<String, PlaceDraft>>()
    var updateResult: (String, PlaceDraft) -> ApiResult<SavedPlaceResponse> = { id, draft -> ApiResult.Success(place(id, name = draft.name)) }
    var deleteResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var checkinResult: (CheckinCall) -> ApiResult<CheckinResponse> = { ApiResult.Success(com.familyconnect.app.testing.checkin("c-${it.requestId}", it.placeId, it.type)) }
    val checkins = mutableListOf<CheckinCall>()
    val timelinePages = mutableMapOf<String?, ApiResult<CheckinPage>>(null to ApiResult.Success(CheckinPage(emptyList(), null)))
    val timelineCursors = mutableListOf<String?>()
    var fix: CheckinFixDto? = null

    override suspend fun context() = context
    override suspend fun places(familyId: String) = placesResult
    override suspend fun createPlace(familyId: String, requestId: String, draft: PlaceDraft) =
        createResult(requestId, draft).also { creates += requestId to draft }
    override suspend fun updatePlace(familyId: String, placeId: String, draft: PlaceDraft) = updateResult(placeId, draft)
    override suspend fun deletePlace(familyId: String, placeId: String) = deleteResult
    override suspend fun checkin(familyId: String, requestId: String, placeId: String, type: String, fix: CheckinFixDto?): ApiResult<CheckinResponse> {
        val call = CheckinCall(requestId, placeId, type, fix)
        checkins += call
        return checkinResult(call)
    }
    override suspend fun timeline(familyId: String, cursor: String?) = timelinePages.getValue(cursor).also { timelineCursors += cursor }
    override suspend fun currentFix() = fix
}
