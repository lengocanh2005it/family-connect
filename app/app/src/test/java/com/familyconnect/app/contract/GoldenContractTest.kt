package com.familyconnect.app.contract

import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.chat.MessagePageDto
import com.familyconnect.app.api.family.Family
import com.familyconnect.app.api.family.FamilyInvite
import com.familyconnect.app.api.family.FamilyMember
import com.familyconnect.app.api.family.InvitePreview
import com.familyconnect.app.api.family.MyFamily
import com.familyconnect.app.api.location.CheckInEvent
import com.familyconnect.app.api.location.CheckInPage
import com.familyconnect.app.api.location.FamilyLocationsResponseDto
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.api.location.ShareResponseDto
import com.familyconnect.app.api.moments.CommentDto
import com.familyconnect.app.api.moments.CommentPageDto
import com.familyconnect.app.api.moments.CreatedMoment
import com.familyconnect.app.api.moments.MomentDto
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.api.moments.ReactionStateDto
import com.familyconnect.app.api.moments.UploadedMedia
import com.familyconnect.app.api.notifications.NotificationPageDto
import com.familyconnect.app.api.notifications.UnreadCountDto
import com.familyconnect.app.api.profile.DeletionReceiptDto
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.PrivacyOverviewDto
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ErrorBody
import com.familyconnect.app.core.network.apiError
import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.dto.AuthTokensResponse
import com.familyconnect.app.dto.HealthResponse
import com.familyconnect.app.dto.RegisteredProfile
import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Decodes every golden API response in `contracts/golden` (written by the API
 * e2e spec `api/test/golden.e2e-spec.ts`) with the production DTOs and the
 * production [Json] of [NetworkModule] (#158, SEC-14). A renamed or retyped
 * field on the API side makes this test red.
 */
class GoldenContractTest {
    /** The same configuration Retrofit uses in the app. */
    private val json = NetworkModule.json()
    private val withDefaults = Json(from = json) { encodeDefaults = true }

    /** Every golden file, by name, and the DTO the app decodes it with. */
    private val dtoByFile: Map<String, KSerializer<*>> = mapOf(
        "health" to HealthResponse.serializer(),
        "auth-register" to RegisteredProfile.serializer(),
        "auth-login" to AuthTokensResponse.serializer(),
        "auth-refresh" to AuthTokensResponse.serializer(),
        "me" to OwnProfileDto.serializer(),
        "me-update" to OwnProfileDto.serializer(),
        "me-privacy" to PrivacyOverviewDto.serializer(),
        "deletion-request" to DeletionReceiptDto.serializer(),
        "family-create" to Family.serializer(),
        "families" to ListSerializer(MyFamily.serializer()),
        "family-members" to ListSerializer(FamilyMember.serializer()),
        "invite-create" to FamilyInvite.serializer(),
        "invite-claim" to MyFamily.serializer(),
        "invite-preview" to InvitePreview.serializer(),
        "share-create" to ShareResponseDto.serializer(),
        "share-update" to ShareResponseDto.serializer(),
        "family-locations" to FamilyLocationsResponseDto.serializer(),
        "place-create" to SavedPlace.serializer(),
        "places" to ListSerializer(SavedPlace.serializer()),
        "checkin-create" to CheckInEvent.serializer(),
        "checkins-page" to CheckInPage.serializer(),
        "conversation-group" to ConversationDto.serializer(),
        "message-send" to MessageDto.serializer(),
        "messages-page" to MessagePageDto.serializer(),
        "media-upload" to UploadedMedia.serializer(),
        "moment-create" to CreatedMoment.serializer(),
        "moment-update" to MomentDto.serializer(),
        "moments-page" to MomentPageDto.serializer(),
        "comment-create" to CommentDto.serializer(),
        "comment-update" to CommentDto.serializer(),
        "comments-page" to CommentPageDto.serializer(),
        "reaction-set" to ReactionStateDto.serializer(),
        "reaction-remove" to ReactionStateDto.serializer(),
        "notifications-page" to NotificationPageDto.serializer(),
        "notifications-unread-count" to UnreadCountDto.serializer(),
        "error-400-validation" to ErrorBody.serializer(),
        "error-401" to ErrorBody.serializer(),
        "error-404" to ErrorBody.serializer(),
        "error-409-email-exists" to ErrorBody.serializer(),
        "error-426" to ErrorBody.serializer(),
    )

    /** An error golden file's HTTP status and the [ApiError] the app must read from it. */
    private class ErrorCase(val status: Int, val matches: (ApiError) -> Boolean)

    private val errorByFile: Map<String, ErrorCase> = mapOf(
        "error-400-validation" to ErrorCase(400) { it is ApiError.Validation },
        "error-401" to ErrorCase(401) { it == ApiError.Unauthorized },
        "error-404" to ErrorCase(404) { it == ApiError.Unexpected(404, "NOT_FOUND") },
        "error-409-email-exists" to ErrorCase(409) { it == ApiError.EmailAlreadyExists },
        "error-426" to ErrorCase(426) { it == ApiError.AppUpdateRequired },
    )

    private val goldenFiles: Map<String, File> by lazy {
        val path = System.getProperty("contracts.golden.dir")
            ?: error("contracts.golden.dir is not set; see testOptions in app/build.gradle.kts")
        val files = File(path).listFiles { file -> file.extension == "json" }.orEmpty()
        assertTrue("No golden files in $path", files.isNotEmpty())
        files.associateBy { it.nameWithoutExtension }
    }

    @Test
    fun everyGoldenFileHasADtoMapping() {
        val unmapped = goldenFiles.keys - dtoByFile.keys
        assertEquals("Golden files without a DTO mapping", emptySet<String>(), unmapped)
    }

    @Test
    fun everyDtoMappingHasAGoldenFile() {
        val missing = dtoByFile.keys - goldenFiles.keys
        assertEquals("DTO mappings without a golden file", emptySet<String>(), missing)
    }

    @Test
    fun everyGoldenFileDecodesWithItsProductionDto() {
        val failures = goldenFiles.filterKeys { it in dtoByFile }.mapNotNull { (name, file) ->
            runCatching { assertDecodes(name, file.readText(), dtoByFile.getValue(name)) }
                .exceptionOrNull()
                ?.let { "$name.json: ${it.message}" }
        }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    @Test
    fun errorGoldenFilesMapToTheExpectedApiError() {
        errorByFile.forEach { (name, case) ->
            val error = json.apiError(case.status, goldenFiles.getValue(name).readText())
            assertTrue("$name.json read as $error", case.matches(error))
        }
    }

    /**
     * Decodes [body], then checks that every property the DTO writes back is
     * present in the golden JSON with the same JSON type. `ignoreUnknownKeys`
     * plus a default value (like `MemberLocationDto.batteryPct = null`) would
     * otherwise let a renamed field decode silently to its default, and the
     * decoder also accepts a number sent as a string (`"900"` for a `Long`).
     */
    @Suppress("UNCHECKED_CAST")
    private fun assertDecodes(name: String, body: String, serializer: KSerializer<*>) {
        val value = json.decodeFromString(serializer, body)
        val roundTrip = withDefaults.encodeToJsonElement(serializer as KSerializer<Any?>, value)
        assertKeysPresent(name, roundTrip, json.parseToJsonElement(body))
    }

    private fun assertKeysPresent(path: String, dto: JsonElement, golden: JsonElement) {
        when (dto) {
            is JsonObject -> {
                val goldenObject = golden as JsonObject
                dto.forEach { (key, value) ->
                    val goldenValue = goldenObject[key] ?: error("$path.$key is missing from the response")
                    assertKeysPresent("$path.$key", value, goldenValue)
                }
            }
            is JsonArray -> dto.forEachIndexed { i, item ->
                assertKeysPresent("$path[$i]", item, (golden as JsonArray)[i])
            }
            is JsonPrimitive -> {
                val sameType = dto is JsonNull || golden is JsonNull ||
                    (golden is JsonPrimitive && golden.isString == dto.isString)
                if (!sameType) error("$path is $golden in the response but the DTO writes $dto")
            }
        }
    }
}
