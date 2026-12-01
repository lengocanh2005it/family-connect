package com.familyconnect.app.core.location

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * F29 setting: fixed 30 s sends (the default) or the adaptive policy. Saved on the device, so it
 * survives restarts. The fixed mode is the baseline the adaptive one is measured against.
 */
internal interface ShareSendModeStore {
    val mode: Flow<ShareSendMode>
    suspend fun set(mode: ShareSendMode)
}

private val Context.sendModeDataStore by preferencesDataStore(name = "share_send_mode")

internal class DataStoreShareSendModeStore(private val dataStore: DataStore<Preferences>) : ShareSendModeStore {
    @Inject constructor(@ApplicationContext context: Context) : this(context.sendModeDataStore)

    override val mode: Flow<ShareSendMode> = dataStore.data
        .map { prefs -> ShareSendMode.entries.firstOrNull { it.name == prefs[MODE] } ?: DEFAULT }
        .distinctUntilChanged()

    override suspend fun set(mode: ShareSendMode) {
        dataStore.edit { it[MODE] = mode.name }
    }

    companion object {
        /** Until real-device runs (#102) show the adaptive policy is worth it, the fixed baseline stays the default. */
        val DEFAULT = ShareSendMode.FIXED_INTERVAL
        private val MODE = stringPreferencesKey("mode")
    }
}
