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
import com.hermes.android.ui.theme.UiDesignStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThinkingVerbosity(val label: String, val subtitle: String) {
    OFF("Off", "Hide thinking & reasoning blocks"),
    SUMMARY("Summary", "Collapsed pill; tap to expand"),
    FULL("Full", "Show thinking expanded inline"),
}

enum class ToolCallVerbosity(val label: String, val subtitle: String) {
    OFF("Off", "Hide tool calls in chat"),
    COMPACT("Compact", "Tool name & brief status"),
    DETAILED("Detailed", "Show arguments & output preview inline"),
}

enum class ToolCallLayout(val label: String, val subtitle: String) {
    COLLAPSED_GROUP("Collapsed", "Group consecutive tools into one pill"),
    INDIVIDUAL_LINES("Individual lines", "Show each tool call on its own line"),
}

enum class CronNotificationMode(val label: String, val subtitle: String) {
    OFF("Off", "Never alert for cron runs (check Runs Inbox anytime)"),
    FAILURES_ONLY("Failures", "Only notify when a scheduled job fails"),
    ALL("All runs", "Notify on every completed cron run"),
}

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
        private val CHAT_THINKING_VERBOSITY = stringPreferencesKey("chat_thinking_verbosity")
        private val CHAT_TOOL_VERBOSITY = stringPreferencesKey("chat_tool_verbosity")
        private val CHAT_TOOL_LAYOUT = stringPreferencesKey("chat_tool_layout")
        private val CHAT_TOOL_CALLS_EXPANDED_BY_DEFAULT = booleanPreferencesKey("chat_tool_calls_expanded_by_default")
        private val SMART_START_ENABLED = booleanPreferencesKey("smart_start_enabled")
        private val SMART_START_INSTRUCTION = stringPreferencesKey("smart_start_instruction")
        private val SMART_REPLIES_ENABLED = booleanPreferencesKey("smart_replies_enabled")
        private val PURE_BLACK_OLED = booleanPreferencesKey("pure_black_oled")
        private val FLAT_NO_GLOW = booleanPreferencesKey("flat_no_glow")
        private val HIDE_COMPOSER_MIC = booleanPreferencesKey("hide_composer_mic")
        private val NOTIFY_CHAT_TURN_END = booleanPreferencesKey("notify_chat_turn_end")
        private val CRON_NOTIFICATION_MODE = stringPreferencesKey("cron_notification_mode")
        private val UI_DESIGN_STYLE = stringPreferencesKey("ui_design_style")
        private val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        private val MODEL_PRESETS_JSON = stringPreferencesKey("model_presets_json")
        private val STARRED_MODELS_JSON = stringPreferencesKey("starred_models_json")
        private val INTERACTIVE_CARDS_ENABLED = booleanPreferencesKey("interactive_cards_enabled")
        private val READING_PREFERENCES_JSON = stringPreferencesKey("reading_preferences_json")
        private val SHORT_ANSWERS_ENABLED = booleanPreferencesKey("short_answers_enabled")
        private val CUSTOM_THEMES_JSON = stringPreferencesKey("custom_themes_json")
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
            thinkingVerbosity = prefs[CHAT_THINKING_VERBOSITY]?.let { raw ->
                runCatching { ThinkingVerbosity.valueOf(raw) }.getOrNull()
            } ?: ThinkingVerbosity.SUMMARY,
            toolCallVerbosity = prefs[CHAT_TOOL_VERBOSITY]?.let { raw ->
                runCatching { ToolCallVerbosity.valueOf(raw) }.getOrNull()
            } ?: ToolCallVerbosity.COMPACT,
            toolCallLayout = prefs[CHAT_TOOL_LAYOUT]?.let { raw ->
                runCatching { ToolCallLayout.valueOf(raw) }.getOrNull()
            } ?: ToolCallLayout.COLLAPSED_GROUP,
            toolCallsExpandedByDefault = prefs[CHAT_TOOL_CALLS_EXPANDED_BY_DEFAULT] ?: false,
            smartStartEnabled = prefs[SMART_START_ENABLED] ?: false,
            smartStartInstruction = prefs[SMART_START_INSTRUCTION]
                ?: com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
            smartRepliesEnabled = prefs[SMART_REPLIES_ENABLED] ?: true,
            pureBlackOled = prefs[PURE_BLACK_OLED] ?: false,
            flatNoGlow = prefs[FLAT_NO_GLOW] ?: false,
            hideComposerMic = prefs[HIDE_COMPOSER_MIC] ?: false,
            notifyChatTurnEnd = prefs[NOTIFY_CHAT_TURN_END] ?: true,
            cronNotificationMode = prefs[CRON_NOTIFICATION_MODE]?.let { raw ->
                runCatching { CronNotificationMode.valueOf(raw) }.getOrNull()
            } ?: CronNotificationMode.OFF,
            uiDesignStyle = prefs[UI_DESIGN_STYLE]?.let { raw ->
                runCatching { UiDesignStyle.valueOf(raw) }.getOrNull()
            } ?: UiDesignStyle.AUTO,
            hapticsEnabled = prefs[HAPTICS_ENABLED] ?: true,
            modelPresets = prefs[MODEL_PRESETS_JSON]?.let { raw ->
                runCatching {
                    com.hermes.android.protocol.HermesJson.decodeFromString(
                        MapSerializer(
                            String.serializer(),
                            com.hermes.android.ui.state.ModelPreset.serializer(),
                        ),
                        raw,
                    )
                }.getOrNull()
            } ?: emptyMap(),
            starredModels = prefs[STARRED_MODELS_JSON]?.let { raw ->
                runCatching {
                    com.hermes.android.protocol.HermesJson.decodeFromString(
                        SetSerializer(String.serializer()),
                        raw,
                    )
                }.getOrNull()
            } ?: emptySet(),
            interactiveCardsEnabled = prefs[INTERACTIVE_CARDS_ENABLED] ?: true,
            readingPreferences = prefs[READING_PREFERENCES_JSON]?.let { raw ->
                runCatching {
                    com.hermes.android.protocol.HermesJson.decodeFromString(
                        com.hermes.android.ui.theme.ReadingPreferences.serializer(),
                        raw,
                    ).normalized()
                }.getOrNull()
            } ?: com.hermes.android.ui.theme.ReadingPreferences.DEFAULT,
            shortAnswersEnabled = prefs[SHORT_ANSWERS_ENABLED] ?: false,
            customThemes = prefs[CUSTOM_THEMES_JSON]?.let { raw ->
                runCatching {
                    com.hermes.android.protocol.HermesJson.decodeFromString(
                        kotlinx.serialization.builtins.ListSerializer(
                            com.hermes.android.ui.theme.CustomTheme.serializer(),
                        ),
                        raw,
                    )
                }.getOrNull()
            } ?: emptyList(),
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

    suspend fun setThinkingVerbosity(verbosity: ThinkingVerbosity) {
        dataStore.edit { prefs -> prefs[CHAT_THINKING_VERBOSITY] = verbosity.name }
    }

    suspend fun setToolCallVerbosity(verbosity: ToolCallVerbosity) {
        dataStore.edit { prefs -> prefs[CHAT_TOOL_VERBOSITY] = verbosity.name }
    }

    suspend fun setToolCallLayout(layout: ToolCallLayout) {
        dataStore.edit { prefs -> prefs[CHAT_TOOL_LAYOUT] = layout.name }
    }

    suspend fun setToolCallsExpandedByDefault(expanded: Boolean) {
        dataStore.edit { prefs -> prefs[CHAT_TOOL_CALLS_EXPANDED_BY_DEFAULT] = expanded }
    }

    suspend fun setSmartStartEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[SMART_START_ENABLED] = enabled }
    }

    suspend fun setSmartStartInstruction(instruction: String) {
        dataStore.edit { prefs -> prefs[SMART_START_INSTRUCTION] = instruction }
    }

    suspend fun setSmartRepliesEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[SMART_REPLIES_ENABLED] = enabled }
    }

    suspend fun setPureBlackOled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[PURE_BLACK_OLED] = enabled }
    }

    suspend fun setFlatNoGlow(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[FLAT_NO_GLOW] = enabled }
    }

    suspend fun setHideComposerMic(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[HIDE_COMPOSER_MIC] = enabled }
    }

    suspend fun setNotifyChatTurnEnd(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[NOTIFY_CHAT_TURN_END] = enabled }
    }

    suspend fun setCronNotificationMode(mode: CronNotificationMode) {
        dataStore.edit { prefs -> prefs[CRON_NOTIFICATION_MODE] = mode.name }
    }

    suspend fun setUiDesignStyle(style: UiDesignStyle) {
        dataStore.edit { prefs -> prefs[UI_DESIGN_STYLE] = style.name }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[HAPTICS_ENABLED] = enabled }
    }

    suspend fun saveModelPreset(modelId: String, preset: com.hermes.android.ui.state.ModelPreset) {
        val key = modelId.trim()
        if (key.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[MODEL_PRESETS_JSON]?.let { raw ->
                runCatching {
                    com.hermes.android.protocol.HermesJson.decodeFromString(
                        MapSerializer(
                            String.serializer(),
                            com.hermes.android.ui.state.ModelPreset.serializer(),
                        ),
                        raw,
                    )
                }.getOrNull()
            }?.toMutableMap() ?: mutableMapOf()
            current[key] = preset
            prefs[MODEL_PRESETS_JSON] = com.hermes.android.protocol.HermesJson.encodeToString(
                MapSerializer(
                    String.serializer(),
                    com.hermes.android.ui.state.ModelPreset.serializer(),
                ),
                current,
            )
        }
    }

    suspend fun setModelPresets(presets: Map<String, com.hermes.android.ui.state.ModelPreset>) {
        dataStore.edit { prefs ->
            prefs[MODEL_PRESETS_JSON] = com.hermes.android.protocol.HermesJson.encodeToString(
                MapSerializer(
                    String.serializer(),
                    com.hermes.android.ui.state.ModelPreset.serializer(),
                ),
                presets,
            )
        }
    }

    suspend fun setStarredModels(models: Set<String>) {
        dataStore.edit { prefs ->
            prefs[STARRED_MODELS_JSON] = com.hermes.android.protocol.HermesJson.encodeToString(
                SetSerializer(String.serializer()),
                models.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            )
        }
    }

    suspend fun setInteractiveCardsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[INTERACTIVE_CARDS_ENABLED] = enabled }
    }

    suspend fun setReadingPreferences(preferences: com.hermes.android.ui.theme.ReadingPreferences) {
        val normalized = preferences.normalized()
        dataStore.edit { prefs ->
            prefs[READING_PREFERENCES_JSON] = com.hermes.android.protocol.HermesJson.encodeToString(
                com.hermes.android.ui.theme.ReadingPreferences.serializer(),
                normalized,
            )
        }
    }

    suspend fun setShortAnswersEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[SHORT_ANSWERS_ENABLED] = enabled }
    }

    suspend fun setCustomThemes(themes: List<com.hermes.android.ui.theme.CustomTheme>) {
        dataStore.edit { prefs ->
            prefs[CUSTOM_THEMES_JSON] = com.hermes.android.protocol.HermesJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(
                    com.hermes.android.ui.theme.CustomTheme.serializer(),
                ),
                themes,
            )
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
        val thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
        val toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
        val toolCallLayout: ToolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
        val toolCallsExpandedByDefault: Boolean = false,
        val smartStartEnabled: Boolean = false,
        val smartStartInstruction: String = com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
        val smartRepliesEnabled: Boolean = true,
        val pureBlackOled: Boolean = false,
        val flatNoGlow: Boolean = false,
        val hideComposerMic: Boolean = false,
        val notifyChatTurnEnd: Boolean = true,
        val cronNotificationMode: CronNotificationMode = CronNotificationMode.OFF,
        val uiDesignStyle: UiDesignStyle = UiDesignStyle.AUTO,
        val hapticsEnabled: Boolean = true,
        val modelPresets: Map<String, com.hermes.android.ui.state.ModelPreset> = emptyMap(),
        val starredModels: Set<String> = emptySet(),
        val interactiveCardsEnabled: Boolean = true,
        val readingPreferences: com.hermes.android.ui.theme.ReadingPreferences = com.hermes.android.ui.theme.ReadingPreferences.DEFAULT,
        val shortAnswersEnabled: Boolean = false,
        val customThemes: List<com.hermes.android.ui.theme.CustomTheme> = emptyList(),
    )
}
