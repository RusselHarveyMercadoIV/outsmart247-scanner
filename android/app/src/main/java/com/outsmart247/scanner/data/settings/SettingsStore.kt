package com.outsmart247.scanner.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.outsmart247.scanner.BuildConfig
import com.outsmart247.scanner.data.remote.Endpoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * [webAppUrl]/[apiKey] are what's saved on this phone (Settings screen). When empty, the values built into
 * the APK from GitHub secrets are used, so a fresh install connects without any setup.
 */
data class AppSettings(
    val webAppUrl: String = "",
    val apiKey: String = "",
    val lastSyncedAt: Long = 0L,
) {
    val endpoint
        get() = Endpoint(
            webAppUrl.ifBlank { BuildConfig.SHEET_WEB_APP_URL },
            apiKey.ifBlank { BuildConfig.SHEET_API_KEY },
        )

    /** true when the phone uses its own values instead of the built-in ones */
    val isOverridden get() = webAppUrl.isNotBlank() || apiKey.isNotBlank()

    companion object {
        val hasBuiltInConnection get() = BuildConfig.SHEET_WEB_APP_URL.isNotBlank() && BuildConfig.SHEET_API_KEY.isNotBlank()
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val url = stringPreferencesKey("web_app_url")
        val key = stringPreferencesKey("api_key")
        val lastSync = longPreferencesKey("last_synced_at")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            webAppUrl = p[Keys.url].orEmpty(),
            apiKey = p[Keys.key].orEmpty(),
            lastSyncedAt = p[Keys.lastSync] ?: 0L,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun saveConnection(url: String, key: String) {
        context.dataStore.edit {
            it[Keys.url] = url.trim()
            it[Keys.key] = key.trim()
        }
    }

    suspend fun setLastSynced(ms: Long) {
        context.dataStore.edit { it[Keys.lastSync] = ms }
    }
}
