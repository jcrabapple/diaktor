package com.hermes.android.wear.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.security.wear.WearHostHintPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * Closed 2-profile domain model (`WAVE8_WEAR_SPEC.md` §4.1 `D11`, `REDCHECK-W5`).
 * Only `"default"` and `"voice"` are representable on Wear OS.
 */
enum class WearVoiceProfile(val wireName: String, val displayLabel: String) {
    DEFAULT(wireName = "default", displayLabel = "Default"),
    VOICE(wireName = "voice", displayLabel = "Voice");

    fun toggled(): WearVoiceProfile = when (this) {
        DEFAULT -> VOICE
        VOICE -> DEFAULT
    }

    companion object {
        fun fromWireOrDefault(raw: String?): WearVoiceProfile =
            if (raw?.trim().equals("voice", ignoreCase = true)) VOICE else DEFAULT
    }
}

sealed interface ProfileScopeResolution {
    data class Allowed(
        val initialProfile: WearVoiceProfile,
        val isLocked: Boolean,
    ) : ProfileScopeResolution

    data class Unsupported(val message: String) : ProfileScopeResolution
}

fun resolveWatchProfileScope(
    profileScope: String?,
    defaultProfile: String?,
): ProfileScopeResolution {
    val scope = profileScope?.trim().orEmpty()
    return when {
        scope.isEmpty() || scope.equals("host", ignoreCase = true) ->
            ProfileScopeResolution.Allowed(
                initialProfile = WearVoiceProfile.fromWireOrDefault(defaultProfile),
                isLocked = false,
            )
        scope.equals("profile:voice", ignoreCase = true) ->
            ProfileScopeResolution.Allowed(
                initialProfile = WearVoiceProfile.VOICE,
                isLocked = true,
            )
        scope.equals("profile:default", ignoreCase = true) ->
            ProfileScopeResolution.Allowed(
                initialProfile = WearVoiceProfile.DEFAULT,
                isLocked = true,
            )
        else ->
            ProfileScopeResolution.Unsupported(
                "Token pinned to unsupported profile; pair with host scope or default/voice"
            )
    }
}

/**
 * Non-secret paired host metadata stored in `wear_preferences` DataStore.
 * Bearer/refresh tokens and mTLS/Cloudflare secrets live exclusively in Keystore AES-256-GCM stores
 * (`AndroidKeystoreTokenStore` and `ServerTransportAuthStore`).
 */
@Serializable
data class PairedWatchHost(
    val serverId: String,
    val serverName: String,
    val deviceId: String,
    val profileScope: String = "host",
    val defaultProfile: String = "default",
    val endpoints: List<EndpointDescriptor>,
    val allowInsecureLan: Boolean = false,
    val ownsDistinctDeviceId: Boolean = true,
) {
    val primaryEndpoint: EndpointDescriptor
        get() = endpoints.first()

    val isProfileLocked: Boolean
        get() = (resolveWatchProfileScope(profileScope, defaultProfile) as? ProfileScopeResolution.Allowed)?.isLocked == true

    val lockedProfileOrNull: WearVoiceProfile?
        get() {
            val res = resolveWatchProfileScope(profileScope, defaultProfile) as? ProfileScopeResolution.Allowed
            return if (res?.isLocked == true) res.initialProfile else null
        }
}

data class WearPreferencesSnapshot(
    val activeProfile: WearVoiceProfile = WearVoiceProfile.DEFAULT,
    val pairedHost: PairedWatchHost? = null,
    val lastSessionIdDefault: String? = null,
    val lastSessionIdVoice: String? = null,
    val hostHint: WearHostHintPayload? = null,
) {
    val effectiveProfile: WearVoiceProfile
        get() = pairedHost?.lockedProfileOrNull ?: activeProfile

    val isProfileLocked: Boolean
        get() = pairedHost?.isProfileLocked == true

    fun lastSessionIdFor(profile: WearVoiceProfile): String? = when (profile) {
        WearVoiceProfile.DEFAULT -> lastSessionIdDefault
        WearVoiceProfile.VOICE -> lastSessionIdVoice
    }
}

class WearPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(
        context: Context,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    ) : this(
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { context.applicationContext.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        ),
    )

    val snapshotFlow: Flow<WearPreferencesSnapshot> = dataStore.data.map(::decodeSnapshot)

    suspend fun getSnapshot(): WearPreferencesSnapshot = decodeSnapshot(dataStore.data.first())

    suspend fun setActiveProfile(profile: WearVoiceProfile) {
        dataStore.edit { prefs ->
            val host = prefs[KEY_PAIRED_HOST_JSON]?.let { raw ->
                runCatching { HermesJson.decodeFromString(PairedWatchHost.serializer(), raw) }.getOrNull()
            }
            val locked = host?.lockedProfileOrNull
            prefs[KEY_ACTIVE_PROFILE] = (locked ?: profile).wireName
        }
    }

    suspend fun savePairedHost(
        host: PairedWatchHost,
        initialProfile: WearVoiceProfile = WearVoiceProfile.fromWireOrDefault(host.defaultProfile),
    ) {
        val effective = host.lockedProfileOrNull ?: initialProfile
        val encoded = HermesJson.encodeToString(PairedWatchHost.serializer(), host)
        dataStore.edit { prefs ->
            prefs[KEY_PAIRED_HOST_JSON] = encoded
            prefs[KEY_ACTIVE_PROFILE] = effective.wireName
            prefs.remove(KEY_LAST_SESSION_DEFAULT)
            prefs.remove(KEY_LAST_SESSION_VOICE)
        }
    }

    suspend fun setLastSessionId(profile: WearVoiceProfile, storedSessionId: String?) {
        val key = when (profile) {
            WearVoiceProfile.DEFAULT -> KEY_LAST_SESSION_DEFAULT
            WearVoiceProfile.VOICE -> KEY_LAST_SESSION_VOICE
        }
        dataStore.edit { prefs ->
            val cleaned = storedSessionId?.trim().orEmpty()
            if (cleaned.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = cleaned
            }
        }
    }

    suspend fun saveHostHint(hint: WearHostHintPayload) {
        hint.validateNoSecrets()
        val encoded = HermesJson.encodeToString(WearHostHintPayload.serializer(), hint)
        dataStore.edit { prefs ->
            prefs[KEY_HOST_HINT_JSON] = encoded
        }
    }

    suspend fun clearHostAndSessions() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_PAIRED_HOST_JSON)
            prefs.remove(KEY_LAST_SESSION_DEFAULT)
            prefs.remove(KEY_LAST_SESSION_VOICE)
        }
    }

    private fun decodeSnapshot(prefs: Preferences): WearPreferencesSnapshot {
        val host = prefs[KEY_PAIRED_HOST_JSON]?.let { raw ->
            runCatching { HermesJson.decodeFromString(PairedWatchHost.serializer(), raw) }.getOrNull()
        }
        val rawProfile = WearVoiceProfile.fromWireOrDefault(prefs[KEY_ACTIVE_PROFILE])
        val effectiveProfile = host?.lockedProfileOrNull ?: rawProfile
        val hint = prefs[KEY_HOST_HINT_JSON]?.let { raw ->
            runCatching { HermesJson.decodeFromString(WearHostHintPayload.serializer(), raw) }.getOrNull()
        }
        return WearPreferencesSnapshot(
            activeProfile = effectiveProfile,
            pairedHost = host,
            lastSessionIdDefault = prefs[KEY_LAST_SESSION_DEFAULT]?.takeIf { it.isNotBlank() },
            lastSessionIdVoice = prefs[KEY_LAST_SESSION_VOICE]?.takeIf { it.isNotBlank() },
            hostHint = hint,
        )
    }

    companion object {
        const val DATASTORE_FILE_NAME = "wear_preferences"

        private val KEY_ACTIVE_PROFILE = stringPreferencesKey("active_wear_profile")
        private val KEY_PAIRED_HOST_JSON = stringPreferencesKey("paired_watch_host_json")
        private val KEY_LAST_SESSION_DEFAULT = stringPreferencesKey("last_session_id_default")
        private val KEY_LAST_SESSION_VOICE = stringPreferencesKey("last_session_id_voice")
        private val KEY_HOST_HINT_JSON = stringPreferencesKey("wear_host_hint_json")
    }
}
