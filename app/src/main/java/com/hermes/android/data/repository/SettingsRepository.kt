package com.hermes.android.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * UI & connection appearance preferences (`WAVE2_ANDROID_SPEC.md` §§4.5, 5.1, 7.1).
 *
 * Security invariant: plain-text `password` persistence is removed in Wave 2A; paired device
 * bearer tokens live exclusively in [com.hermes.android.security.AndroidKeystoreTokenStore].
 * Any legacy `"password"` preference key from v0 builds is scrubbed on write and never read back.
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.dataStore)

    companion object {
        private val BASE_URL = stringPreferencesKey("base_url")
        private val LEGACY_PASSWORD = stringPreferencesKey("password")
        private val SELECTED_MODEL = stringPreferencesKey("selected_model")
        private val DARK_THEME = booleanPreferencesKey("dark_theme")
        private val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val ALLOW_INSECURE_LAN = booleanPreferencesKey("allow_insecure_lan")
    }

    val settings: Flow<Settings> = dataStore.data.map { prefs ->
        Settings(
            baseUrl = prefs[BASE_URL] ?: "https://hermes-webui.snakepit.us/v1",
            password = "",
            selectedModel = prefs[SELECTED_MODEL] ?: "hermes-agent",
            isDarkTheme = prefs[DARK_THEME] ?: true,
            dynamicColor = prefs[DYNAMIC_COLOR] ?: false,
            allowInsecureLan = prefs[ALLOW_INSECURE_LAN] ?: false,
        )
    }

    suspend fun saveSettings(
        baseUrl: String,
        password: String = "",
        selectedModel: String,
        isDarkTheme: Boolean = true,
        dynamicColor: Boolean = false,
        allowInsecureLan: Boolean = false,
    ) {
        // Intentional no-op on `password`: Wave 2A forbids plain-text credential storage in DataStore.
        if (password.isNotEmpty()) Unit
        dataStore.edit { prefs ->
            prefs.remove(LEGACY_PASSWORD)
            prefs[BASE_URL] = baseUrl
            prefs[SELECTED_MODEL] = selectedModel
            prefs[DARK_THEME] = isDarkTheme
            prefs[DYNAMIC_COLOR] = dynamicColor
            prefs[ALLOW_INSECURE_LAN] = allowInsecureLan
        }
    }

    suspend fun scrubLegacyPlaintextCredentials() {
        dataStore.edit { prefs ->
            prefs.remove(LEGACY_PASSWORD)
        }
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        dataStore.edit { prefs -> prefs[DARK_THEME] = isDark }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAllowInsecureLan(allowed: Boolean) {
        dataStore.edit { prefs -> prefs[ALLOW_INSECURE_LAN] = allowed }
    }

    data class Settings(
        val baseUrl: String,
        val password: String = "",
        val selectedModel: String,
        val isDarkTheme: Boolean = true,
        val dynamicColor: Boolean = false,
        val allowInsecureLan: Boolean = false,
    )
}
