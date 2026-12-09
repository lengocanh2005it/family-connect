package com.familyconnect.app.core.location

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

@Serializable
internal data class PendingCreateShare(
    val commandId: String,
    val familyId: String,
    @Serializable(with = InstantSerializer::class) val expiresAt: Instant,
    val recipientIds: List<String>,
    val everyone: Boolean,
)

internal interface ActiveShareStore {
    suspend fun read(userId: String): LocationSharingState.Active?
    suspend fun write(userId: String, active: LocationSharingState.Active?)
    suspend fun readPendingCreate(userId: String): PendingCreateShare? = null
    suspend fun writePendingCreate(userId: String, pending: PendingCreateShare?) = Unit
    suspend fun readPendingStopAll(userId: String): PendingStopAll?
    suspend fun writePendingStopAll(userId: String, pending: PendingStopAll?)
}

@Singleton
internal class LocalActiveShareStore(
    private val data: DataStore<Preferences>,
    private val json: Json,
    private val clock: Clock,
) : ActiveShareStore {
    @Inject constructor(@ApplicationContext context: Context, json: Json, clock: Clock) : this(
        PreferenceDataStoreFactory.create { File(context.noBackupFilesDir, "location_shares.preferences_pb") },
        json,
        clock,
    )

    override suspend fun read(userId: String): LocationSharingState.Active? {
        var active: LocationSharingState.Active? = null
        val staleCutoff = clock.instant().minus(OTHER_USER_PURGE_GRACE)
        data.edit { preferences ->
            for ((key, value) in preferences.asMap().toList()) {
                if (key.name.startsWith(PENDING_CREATE_PREFIX) || key.name.startsWith(PENDING_STOP_ALL_PREFIX)) continue
                val share = decodeOrNull(value) { json.decodeFromString(LocationSharingState.Active.serializer(), it) }
                if (share == null) {
                    preferences.remove(key)
                } else if (key.name == userId) {
                    active = share
                } else if (share.expiresAt <= staleCutoff) {
                    preferences.remove(key)
                }
            }
        }
        return active
    }

    override suspend fun write(userId: String, active: LocationSharingState.Active?) {
        val key = stringPreferencesKey(userId)
        data.edit { preferences ->
            if (active == null) preferences.remove(key)
            else preferences[key] = json.encodeToString(LocationSharingState.Active.serializer(), active)
        }
    }

    override suspend fun readPendingCreate(userId: String): PendingCreateShare? {
        val key = pendingKey(userId)
        var pending: PendingCreateShare? = null
        data.edit { preferences ->
            val raw = preferences[key]
            if (raw != null) {
                pending = decodeOrNull(raw) { json.decodeFromString(PendingCreateShare.serializer(), it) }
                if (pending == null) preferences.remove(key)
            }
        }
        return pending
    }

    override suspend fun writePendingCreate(userId: String, pending: PendingCreateShare?) {
        val key = pendingKey(userId)
        data.edit { preferences ->
            if (pending == null) preferences.remove(key)
            else preferences[key] = json.encodeToString(PendingCreateShare.serializer(), pending)
        }
    }

    private fun pendingKey(userId: String) = stringPreferencesKey(PENDING_CREATE_PREFIX + userId)

    override suspend fun readPendingStopAll(userId: String): PendingStopAll? {
        val raw = data.data.first()[stringPreferencesKey(PENDING_STOP_ALL_PREFIX + userId)] ?: return null
        return try {
            json.decodeFromString(PendingStopAll.serializer(), raw)
        } catch (error: IllegalArgumentException) {
            throw java.io.IOException("Pending privacy command is unavailable", error)
        }
    }

    override suspend fun writePendingStopAll(userId: String, pending: PendingStopAll?) {
        val key = stringPreferencesKey(PENDING_STOP_ALL_PREFIX + userId)
        data.edit { preferences ->
            if (pending == null) preferences.remove(key)
            else preferences[key] = json.encodeToString(PendingStopAll.serializer(), pending)
        }
    }

    private inline fun <T> decodeOrNull(raw: Any?, decode: (String) -> T): T? = try {
        (raw as? String)?.let(decode)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: java.time.DateTimeException) {
        null
    }

    private companion object {
        const val PENDING_CREATE_PREFIX = "pending_create:"
        const val PENDING_STOP_ALL_PREFIX = "pending_stop_all:"
        val OTHER_USER_PURGE_GRACE: Duration = Duration.ofHours(24)
    }
}

internal object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}
