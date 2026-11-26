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

class SettingsRepository(context: Context) {

    private val dataStore = context.dataStore

    companion object {
        private val BASE_URL = stringPreferencesKey("base_url")
        private val PASSWORD = stringPreferencesKey("password")
        private val SELECTED_MODEL = stringPreferencesKey("selected_model")
        private val DARK_THEME = booleanPreferencesKey("dark_theme")
        private val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
    }

    val settings: Flow<Settings> = dataStore.data.map { prefs ->
        Settings(
            baseUrl = prefs[BASE_URL] ?: "https://hermes-webui.snakepit.us/v1",
            password = prefs[PASSWORD] ?: "",
            selectedModel = prefs[SELECTED_MODEL] ?: "hermes-agent",
            isDarkTheme = prefs[DARK_THEME] ?: true,
            dynamicColor = prefs[DYNAMIC_COLOR] ?: false
        )
    }

    suspend fun saveSettings(
        baseUrl: String,
        password: String,
        selectedModel: String,
        isDarkTheme: Boolean = true,
        dynamicColor: Boolean = false
    ) {
        dataStore.edit { prefs ->
            prefs[BASE_URL] = baseUrl
            prefs[PASSWORD] = password
            prefs[SELECTED_MODEL] = selectedModel
            prefs[DARK_THEME] = isDarkTheme
            prefs[DYNAMIC_COLOR] = dynamicColor
        }
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        dataStore.edit { prefs -> prefs[DARK_THEME] = isDark }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[DYNAMIC_COLOR] = enabled }
    }

    data class Settings(
        val baseUrl: String,
        val password: String,
        val selectedModel: String,
        val isDarkTheme: Boolean = true,
        val dynamicColor: Boolean = false
    )
}
