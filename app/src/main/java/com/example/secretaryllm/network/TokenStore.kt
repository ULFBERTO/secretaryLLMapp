package com.stilted.secretaryllm.network

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "auth_prefs")

data class Tokens(
    val access: String = "",
    val refresh: String = ""
)

class TokenStore(private val context: Context) {
    companion object {
        private val ACCESS = stringPreferencesKey("access_token")
        private val REFRESH = stringPreferencesKey("refresh_token")
    }

    val tokensFlow: Flow<Tokens> = context.dataStore.data.map { prefs: Preferences ->
        Tokens(
            access = prefs[ACCESS] ?: "",
            refresh = prefs[REFRESH] ?: ""
        )
    }

    suspend fun saveTokens(access: String, refresh: String) {
        context.dataStore.edit { prefs ->
            prefs[ACCESS] = access
            prefs[REFRESH] = refresh
        }
    }

    suspend fun clear() {
        context.dataStore.edit { prefs ->
            prefs.remove(ACCESS)
            prefs.remove(REFRESH)
        }
    }
}
