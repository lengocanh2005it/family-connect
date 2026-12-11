package com.familyconnect.app.core.session.pendinginvite

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.pendingInviteDataStore by preferencesDataStore(name = "pending_invite")

class PendingInviteStoreImpl internal constructor(
    private val dataStore: DataStore<Preferences>,
) : PendingInviteStore {
    @Inject constructor(@ApplicationContext context: Context) : this(context.pendingInviteDataStore)

    // A damaged store reads as "no pending invite" instead of crashing the join flow.
    override val token: Flow<String?> = dataStore.data
        .map { it[TOKEN] }
        .catch { emit(null) }

    override suspend fun save(token: String) {
        dataStore.edit { it[TOKEN] = token }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(TOKEN) }
    }

    override suspend fun take(): String? {
        var taken: String? = null
        dataStore.edit {
            taken = it[TOKEN]
            it.remove(TOKEN)
        }
        return taken
    }

    private companion object {
        val TOKEN = stringPreferencesKey("pending_invite_token")
    }
}
