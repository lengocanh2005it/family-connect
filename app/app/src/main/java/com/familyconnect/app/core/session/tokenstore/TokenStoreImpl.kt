package com.familyconnect.app.core.session.tokenstore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.first

private val Context.authDataStore by preferencesDataStore(name = "auth_session")

class TokenStoreImpl internal constructor(private val dataStore: DataStore<Preferences>) : TokenStore {
    @Inject constructor(@ApplicationContext context: Context) : this(context.authDataStore)

    override suspend fun read(): AuthTokens? {
        val prefs = dataStore.data.first()
        val access = prefs[ACCESS_TOKEN]
        val refresh = prefs[REFRESH_TOKEN]
        val expiresAt = prefs[EXPIRES_AT]
        if (access.isNullOrEmpty() || refresh.isNullOrEmpty() || expiresAt == null) return null
        return AuthTokens(access, refresh, expiresAt)
    }

    override suspend fun write(tokens: AuthTokens) {
        dataStore.edit {
            it[ACCESS_TOKEN] = tokens.accessToken
            it[REFRESH_TOKEN] = tokens.refreshToken
            it[EXPIRES_AT] = tokens.expiresAtMillis
        }
    }

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private companion object {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val EXPIRES_AT = longPreferencesKey("expires_at")
    }
}
