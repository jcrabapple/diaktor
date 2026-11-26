package com.hermes.android.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * UI & appearance preferences (`docs/DESIGN.md` §3.2, `WAVE2_ANDROID_SPEC.md` §4.5).
 *
 * Security invariant: plain-text `password` persistence is prohibited; paired device bearer tokens
 * live exclusively in [com.hermes.android.security.AndroidKeystoreTokenStore]. Any legacy v0
 * `"password"` key is scrubbed on write and never read back.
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
        private val THEME_SOURCE = stringPreferencesKey("theme_source")
        private val THEME_POLARITY = stringPreferencesKey("theme_polarity")
        private val ALLOW_INSECURE_LAN = booleanPreferencesKey("allow_insecure_lan")
        private val SOFT_WRAP_DIFFS = booleanPreferencesKey("soft_wrap_diffs")
        private val PREVIEW_SKIN_NAME = stringPreferencesKey("preview_skin_name")
        private val VOICE_ENGINE_PREF = stringPreferencesKey("voice_engine_pref")
        private val VOICE_INPUT_MODE = stringPreferencesKey("voice_input_mode")
        private val VOICE_VAD_SPEED = stringPreferencesKey("voice_vad_speed")
        private val VOICE_EARCONS_ENABLED = booleanPreferencesKey("voice_earcons_enabled")
        private val PREFERRED_VOICE_PROFILE = stringPreferencesKey("preferred_voice_profile")
    }

    val settings: Flow<Settings> = dataStore.data.map { prefs ->
        val legacyDynamic = prefs[DYNAMIC_COLOR] ?: false
        val resolvedSource = prefs[THEME_SOURCE]?.let { raw ->
            runCatching { ThemeSource.valueOf(raw) }.getOrNull()
        } ?: if (legacyDynamic) ThemeSource.SYSTEM_WALLPAPER else ThemeSource.SYNC_WITH_SERVER

        val legacyDark = prefs[DARK_THEME]
        val resolvedPolarity = prefs[THEME_POLARITY]?.let { raw ->
            runCatching { ThemePolarity.valueOf(raw) }.getOrNull()
        } ?: when (legacyDark) {
            true -> ThemePolarity.DARK
            false -> ThemePolarity.LIGHT
            null -> ThemePolarity.SYSTEM
        }

        Settings(
            baseUrl = prefs[BASE_URL] ?: "",
            password = "",
            selectedModel = prefs[SELECTED_MODEL] ?: "hermes-agent",
            isDarkTheme = resolvedPolarity != ThemePolarity.LIGHT,
            dynamicColor = resolvedSource == ThemeSource.SYSTEM_WALLPAPER,
            themeSource = resolvedSource,
            themePolarity = resolvedPolarity,
            allowInsecureLan = prefs[ALLOW_INSECURE_LAN] ?: false,
            softWrapDiffs = prefs[SOFT_WRAP_DIFFS] ?: true,
            previewSkinName = prefs[PREVIEW_SKIN_NAME],
            voiceEnginePreference = prefs[VOICE_ENGINE_PREF] ?: "auto",
            voiceInputMode = prefs[VOICE_INPUT_MODE] ?: "HANDS_FREE",
            voiceVadSpeed = prefs[VOICE_VAD_SPEED] ?: "BALANCED",
            voiceEarconsEnabled = prefs[VOICE_EARCONS_ENABLED] ?: true,
            preferredVoiceProfile = prefs[PREFERRED_VOICE_PROFILE],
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
        if (password.isNotEmpty()) Unit
        dataStore.edit { prefs ->
            prefs.remove(LEGACY_PASSWORD)
            prefs[BASE_URL] = baseUrl
            prefs[SELECTED_MODEL] = selectedModel
            prefs[DARK_THEME] = isDarkTheme
            prefs[DYNAMIC_COLOR] = dynamicColor
            prefs[THEME_SOURCE] = if (dynamicColor) ThemeSource.SYSTEM_WALLPAPER.name else ThemeSource.SYNC_WITH_SERVER.name
            prefs[THEME_POLARITY] = if (isDarkTheme) ThemePolarity.DARK.name else ThemePolarity.LIGHT.name
            prefs[ALLOW_INSECURE_LAN] = allowInsecureLan
        }
    }

    suspend fun setThemeSource(source: ThemeSource) {
        dataStore.edit { prefs ->
            prefs[THEME_SOURCE] = source.name
            prefs[DYNAMIC_COLOR] = source == ThemeSource.SYSTEM_WALLPAPER
        }
    }

    suspend fun setThemePolarity(polarity: ThemePolarity) {
        dataStore.edit { prefs ->
            prefs[THEME_POLARITY] = polarity.name
            prefs[DARK_THEME] = polarity != ThemePolarity.LIGHT
        }
    }

    suspend fun setSoftWrapDiffs(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[SOFT_WRAP_DIFFS] = enabled }
    }

    suspend fun setPreviewSkinName(name: String?) {
        dataStore.edit { prefs ->
            if (name.isNullOrBlank()) prefs.remove(PREVIEW_SKIN_NAME) else prefs[PREVIEW_SKIN_NAME] = name
        }
    }

    suspend fun setVoiceEnginePreference(engine: String) {
        dataStore.edit { prefs -> prefs[VOICE_ENGINE_PREF] = engine }
    }

    suspend fun setVoiceInputMode(mode: String) {
        dataStore.edit { prefs -> prefs[VOICE_INPUT_MODE] = mode }
    }

    suspend fun setVoiceVadSpeed(speed: String) {
        dataStore.edit { prefs -> prefs[VOICE_VAD_SPEED] = speed }
    }

    suspend fun setVoiceEarconsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[VOICE_EARCONS_ENABLED] = enabled }
    }

    suspend fun setPreferredVoiceProfile(profileName: String?) {
        dataStore.edit { prefs ->
            if (profileName.isNullOrBlank()) prefs.remove(PREFERRED_VOICE_PROFILE)
            else prefs[PREFERRED_VOICE_PROFILE] = profileName
        }
    }

    suspend fun scrubLegacyPlaintextCredentials() {
        dataStore.edit { prefs ->
            prefs.remove(LEGACY_PASSWORD)
        }
    }

    data class Settings(
        val baseUrl: String,
        val password: String = "",
        val selectedModel: String,
        val isDarkTheme: Boolean = true,
        val dynamicColor: Boolean = false,
        val themeSource: ThemeSource = ThemeSource.SYNC_WITH_SERVER,
        val themePolarity: ThemePolarity = ThemePolarity.SYSTEM,
        val allowInsecureLan: Boolean = false,
        val softWrapDiffs: Boolean = true,
        val previewSkinName: String? = null,
        val voiceEnginePreference: String = "auto",
        val voiceInputMode: String = "HANDS_FREE",
        val voiceVadSpeed: String = "BALANCED",
        val voiceEarconsEnabled: Boolean = true,
        val preferredVoiceProfile: String? = null,
    )
}
