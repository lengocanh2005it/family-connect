package com.familyconnect.app.ui.family

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.familyconnect.app.core.network.userId
import com.familyconnect.app.core.session.AuthSession
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal enum class PendingFamilyActionKind { LEAVE, DISSOLVE, REMOVE }

@Serializable
internal data class PendingFamilyAction(
    val kind: PendingFamilyActionKind,
    val requestId: String? = null,
    val transferToUserId: String? = null,
    val targetUserId: String? = null,
) {
    val label: String
        get() = when (kind) {
            PendingFamilyActionKind.LEAVE -> "Leaving"
            PendingFamilyActionKind.DISSOLVE -> "Dissolving"
            PendingFamilyActionKind.REMOVE -> "Removing a member"
        }
}

internal interface FamilyActionStore {
    fun currentProfileId(): String?
    suspend fun read(profileId: String, familyId: String): PendingFamilyAction?
    suspend fun write(profileId: String, familyId: String, pending: PendingFamilyAction?)
}

@Singleton
internal class LocalFamilyActionStore internal constructor(
    private val data: DataStore<Preferences>,
    private val profileId: () -> String?,
    private val json: Json,
) : FamilyActionStore {
    @Inject constructor(@ApplicationContext context: Context, session: AuthSession, json: Json) : this(
        PreferenceDataStoreFactory.create { File(context.noBackupFilesDir, "family_actions.preferences_pb") },
        { session.current()?.userId() },
        json,
    )

    override fun currentProfileId() = profileId()

    override suspend fun read(profileId: String, familyId: String): PendingFamilyAction? {
        val raw = data.data.first()[stringPreferencesKey("$profileId/$familyId")] ?: return null
        return try {
            json.decodeFromString<PendingFamilyAction>(raw)
        } catch (error: SerializationException) {
            throw IOException("Family action storage is unavailable", error)
        }
    }

    override suspend fun write(profileId: String, familyId: String, pending: PendingFamilyAction?) {
        val key = stringPreferencesKey("$profileId/$familyId")
        data.edit { preferences ->
            if (pending == null) preferences.remove(key)
            else preferences[key] = json.encodeToString(PendingFamilyAction.serializer(), pending)
        }
    }
}
