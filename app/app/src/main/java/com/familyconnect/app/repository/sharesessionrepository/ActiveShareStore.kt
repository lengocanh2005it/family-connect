package com.familyconnect.app.repository.sharesessionrepository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Where the active share survives process death. */
internal interface ActiveShareStore {
    suspend fun read(): ActiveShare?
    suspend fun write(share: ActiveShare)
    suspend fun clear()
}

private val Context.activeShareDataStore by preferencesDataStore(name = "active_share")

internal class DataStoreActiveShareStore(private val dataStore: DataStore<Preferences>) : ActiveShareStore {
    @Inject constructor(@ApplicationContext context: Context) : this(context.activeShareDataStore)

    override suspend fun read(): ActiveShare? {
        val prefs = dataStore.data.first()
        val id = prefs[ID] ?: return null
        val owner = prefs[OWNER_ID] ?: return null
        val familyId = prefs[FAMILY_ID] ?: return null
        val expiresAt = prefs[EXPIRES_AT]?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
        // Recipient order does not matter to the server, so a set is enough.
        return ActiveShare(id, owner, familyId, expiresAt, prefs[RECIPIENTS]?.sorted())
    }

    override suspend fun write(share: ActiveShare) {
        dataStore.edit {
            it.clear()
            it[ID] = share.id
            it[OWNER_ID] = share.ownerUserId
            it[FAMILY_ID] = share.familyId
            it[EXPIRES_AT] = share.expiresAt.toString()
            share.recipients?.let { recipients -> it[RECIPIENTS] = recipients.toSet() }
        }
    }

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private companion object {
        val ID = stringPreferencesKey("id")
        val OWNER_ID = stringPreferencesKey("owner_user_id")
        val FAMILY_ID = stringPreferencesKey("family_id")
        val EXPIRES_AT = stringPreferencesKey("expires_at")
        val RECIPIENTS = stringSetPreferencesKey("recipients")
    }
}
