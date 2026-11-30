package com.familyconnect.app.dto

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ErrorBody
import com.familyconnect.app.core.network.apiError
import com.familyconnect.app.core.network.isSyncCursorInvalid
import com.familyconnect.app.di.NetworkModule
import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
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

    /** Every golden file, by name, and the DTO the app decodes it with. */
    private val dtoByFile: Map<String, KSerializer<*>> = mapOf(
        "health" to HealthResponse.serializer(),
        "auth-register" to RegisteredProfile.serializer(),
        "auth-login" to AuthTokensResponse.serializer(),
        "auth-refresh" to AuthTokensResponse.serializer(),
        "me" to OwnProfileResponse.serializer(),
        "families" to ListSerializer(MyFamilyResponse.serializer()),
        "family-members" to ListSerializer(FamilyMemberResponse.serializer()),
        "conversation-group" to ConversationResponse.serializer(),
        "conversation-direct-open" to DirectConversationResponse.serializer(),
        "conversations-direct" to ListSerializer(DirectConversationResponse.serializer()),
        "message-send" to MessageResponse.serializer(),
        "messages-page" to MessagePageResponse.serializer(),
        "message-changes" to MessageChangesResponse.serializer(),
        "message-send-location" to MessageResponse.serializer(),
        "messages-page-location" to MessagePageResponse.serializer(),
        "message-changes-location" to MessageChangesResponse.serializer(),
        "notifications-page" to NotificationPageDto.serializer(),
        "notifications-unread-count" to UnreadCountDto.serializer(),
        "error-400-validation" to ErrorBody.serializer(),
        "error-400-sync-cursor-invalid" to ErrorBody.serializer(),
        "error-401" to ErrorBody.serializer(),
        "error-404" to ErrorBody.serializer(),
        "error-409-email-exists" to ErrorBody.serializer(),
        "error-409-client-message-id-reused" to ErrorBody.serializer(),
        "error-426" to ErrorBody.serializer(),
    )

    /** How [apiError] must read each error golden file: its status and expected result. */
    private val errorByFile: Map<String, Pair<Int, (ApiError) -> Boolean>> = mapOf(
        "error-400-validation" to (400 to { it is ApiError.Validation }),
        "error-400-sync-cursor-invalid" to (400 to { it.isSyncCursorInvalid }),
        "error-401" to (401 to { it == ApiError.Unauthorized }),
        "error-404" to (404 to { it == ApiError.Unexpected(404, "NOT_FOUND") }),
        "error-409-email-exists" to (409 to { it == ApiError.EmailAlreadyExists }),
        "error-409-client-message-id-reused" to
            (409 to { it == ApiError.Unexpected(409, "CLIENT_MESSAGE_ID_REUSED") }),
        "error-426" to (426 to { it == ApiError.AppUpdateRequired }),
    )

    private val goldenFiles: Map<String, File> by lazy {
        val path = System.getProperty("contracts.golden.dir")
            ?: error("contracts.golden.dir is not set; see testOptions in app/build.gradle.kts")
        val files = File(path).listFiles { file -> file.extension == "json" }.orEmpty()
        assertTrue("No golden files in $path", files.isNotEmpty())
        files.associateBy { it.nameWithoutExtension }
    }

    @Test
    fun `every golden file has a DTO mapping`() {
        val unmapped = goldenFiles.keys - dtoByFile.keys
        assertEquals("Golden files without a DTO mapping", emptySet<String>(), unmapped)
    }

    @Test
    fun `every DTO mapping has a golden file`() {
        val missing = dtoByFile.keys - goldenFiles.keys
        assertEquals("DTO mappings without a golden file", emptySet<String>(), missing)
    }

    @Test
    fun `every golden file decodes with its production DTO`() {
        val failures = goldenFiles.filterKeys { it in dtoByFile }.mapNotNull { (name, file) ->
            runCatching { assertDecodes(name, file.readText(), dtoByFile.getValue(name)) }
                .exceptionOrNull()
                ?.let { "$name.json: ${it.message}" }
        }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    @Test
    fun `error golden files map to the expected ApiError`() {
        errorByFile.forEach { (name, expected) ->
            val (status, matches) = expected
            val error = json.apiError(status, goldenFiles.getValue(name).readText())
            assertTrue("$name.json read as $error", matches(error))
        }
    }

    /**
     * Decodes [body], then checks that every property the DTO writes back is
     * present in the golden JSON. Without this a renamed optional field (one
     * with a default, like `MessageResponse.body`) would decode silently to its
     * default.
     */
    @Suppress("UNCHECKED_CAST")
    private fun assertDecodes(name: String, body: String, serializer: KSerializer<*>) {
        val value = json.decodeFromString(serializer, body)
        val roundTrip = withDefaults.encodeToJsonElement(serializer as KSerializer<Any?>, value)
        assertKeysPresent(name, roundTrip, json.parseToJsonElement(body))
    }

    private val withDefaults = Json(from = json) { encodeDefaults = true }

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
            else -> Unit
        }
    }
}
