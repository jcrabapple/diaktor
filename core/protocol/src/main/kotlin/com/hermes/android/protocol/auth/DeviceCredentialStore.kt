package com.hermes.android.protocol.auth

import com.hermes.android.protocol.security.SecretRedactor
import java.util.concurrent.ConcurrentHashMap

/**
 * Paired device credential persisted ONLY inside Keystore-encrypted storage (`:app` `AndroidKeystoreTokenStore`),
 * never in Room SQLite, logs, or unencrypted preferences.
 */
data class DeviceCredential(
    val serverId: String,
    val deviceId: String,
    val bearerToken: String,
    val profileScope: String = "host",
    val defaultProfile: String = "default",
    val refreshToken: String? = null,
    val accessTokenExpiresAtMs: Long? = null,
    val authProvider: String? = null,
) {
    override fun toString(): String =
        "DeviceCredential(serverId=$serverId, deviceId=$deviceId, bearerToken=${SecretRedactor.REDACTED}, " +
            "refreshToken=${if (refreshToken.isNullOrBlank()) "none" else SecretRedactor.REDACTED}, " +
            "accessTokenExpiresAtMs=$accessTokenExpiresAtMs, authProvider=$authProvider, " +
            "profileScope=$profileScope, defaultProfile=$defaultProfile)"
}

interface DeviceCredentialStore {
    suspend fun saveCredential(credential: DeviceCredential)
    suspend fun getCredential(serverId: String): DeviceCredential?
    suspend fun deleteCredential(serverId: String)
    suspend fun listServerIds(): Set<String>
}

class InMemoryDeviceCredentialStore : DeviceCredentialStore {
    private val store = ConcurrentHashMap<String, DeviceCredential>()

    override suspend fun saveCredential(credential: DeviceCredential) {
        store[credential.serverId] = credential
    }

    override suspend fun getCredential(serverId: String): DeviceCredential? = store[serverId]

    override suspend fun deleteCredential(serverId: String) {
        store.remove(serverId)
    }

    override suspend fun listServerIds(): Set<String> = store.keys.toSet()
}

sealed class AuthException(rawMessage: String, cause: Throwable? = null) :
    Exception(SecretRedactor.redact(rawMessage), cause) {

    class MissingCredentials(val serverId: String) :
        AuthException("No stored device credentials for server '$serverId'")

    class DeviceRevoked(val serverId: String, reason: String) :
        AuthException("Device credential revoked or rejected for server '$serverId': $reason")
}
