package com.familyconnect.app.ui.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.familyconnect.app.api.profile.DeletionReceiptDto
import com.familyconnect.app.api.profile.PrivacyOverviewDto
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
internal data class SavedSettings(
    val privacy: PrivacyOverviewDto? = null,
    val pendingDeletionId: String? = null,
    val receipt: DeletionReceiptDto? = null,
)

internal interface SettingsStore {
    fun currentProfileId(): String?
    suspend fun read(profileId: String): SavedSettings
    suspend fun write(profileId: String, value: SavedSettings)
}

@Singleton
internal class LocalSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
    private val session: AuthSession,
    private val json: Json,
) : SettingsStore {
    private val data: DataStore<Preferences> = PreferenceDataStoreFactory.create { File(context.noBackupFilesDir, "settings.preferences_pb") }
    override fun currentProfileId() = session.current()?.userId()
    override suspend fun read(profileId: String): SavedSettings {
        val raw = data.data.first()[stringPreferencesKey(profileId)] ?: return SavedSettings()
        return try { json.decodeFromString<SavedSettings>(raw) } catch (error: SerializationException) { throw IOException("Settings storage is unavailable", error) }
    }
    override suspend fun write(profileId: String, value: SavedSettings) {
        val key = stringPreferencesKey(profileId)
        data.edit { it[key] = json.encodeToString(SavedSettings.serializer(), value) }
    }
}
