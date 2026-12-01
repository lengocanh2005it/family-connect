package com.familyconnect.app.dto

import com.familyconnect.app.di.NetworkModule
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Sample API responses in `src/test/resources/fixtures`, written by hand from the API DTOs of draft
 * PRs until `api/test/golden.e2e-spec.ts` covers those routes. Then they move to `contracts/golden`.
 */
internal object Fixtures {
    /** The same configuration Retrofit uses in the app. */
    val json = NetworkModule.json()
    private val withDefaults = Json(from = json) { encodeDefaults = true }

    fun read(name: String): String =
        checkNotNull(Fixtures::class.java.getResource("/fixtures/$name.json")) { "fixtures/$name.json is missing" }.readText()

    /** Decodes the fixture and checks every property the DTO has is in the JSON (a renamed field fails). */
    @Suppress("UNCHECKED_CAST")
    fun <T> decode(name: String, serializer: KSerializer<T>): T {
        val body = read(name)
        val value = json.decodeFromString(serializer, body)
        assertKeysPresent(name, withDefaults.encodeToJsonElement(serializer, value), json.parseToJsonElement(body))
        return value
    }

    private fun assertKeysPresent(path: String, dto: JsonElement, sample: JsonElement) {
        when (dto) {
            is JsonObject -> dto.forEach { (key, value) ->
                assertKeysPresent("$path.$key", value, (sample as JsonObject)[key] ?: error("$path.$key is missing from the response"))
            }
            is JsonArray -> dto.forEachIndexed { i, item -> assertKeysPresent("$path[$i]", item, (sample as JsonArray)[i]) }
            else -> Unit
        }
    }
}
