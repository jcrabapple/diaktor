package com.hermes.android.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

interface SecretKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
}

class AndroidKeystoreSecretKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretKeyProvider {
    @Synchronized
    override fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            return existing.secretKey
        }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "hermes_device_token_v1"
    }
}

/**
 * Keystore-backed `AES/GCM/NoPadding` implementation of [DeviceCredentialStore] (`WAVE2_ANDROID_SPEC.md` §4.5).
 *
 * Avoids deprecated `androidx.security:security-crypto` while guaranteeing:
 * - Per-server `bearer_token` payloads are AES-256-GCM authenticated & encrypted with `serverId` bound as AAD.
 * - Intermediate UTF-8 `ByteArray` plaintext buffers are zeroed immediately after encrypt/decrypt.
 * - Raw tokens never touch disk in cleartext.
 */
class AndroidKeystoreTokenStore(
    private val dataStore: DataStore<Preferences>,
    private val keyProvider: SecretKeyProvider = AndroidKeystoreSecretKeyProvider(),
) : DeviceCredentialStore {

    constructor(
        context: Context,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    ) : this(
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { context.applicationContext.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        ),
        keyProvider = AndroidKeystoreSecretKeyProvider(),
    )

    @Serializable
    private data class StoredCredentialPayload(
        val serverId: String,
        val deviceId: String,
        val bearerToken: String,
        val profileScope: String,
        val defaultProfile: String,
        val refreshToken: String? = null,
        val accessTokenExpiresAtMs: Long? = null,
        val authProvider: String? = null,
    )

    override suspend fun saveCredential(credential: DeviceCredential) {
        require(credential.serverId.isNotBlank()) { "serverId must not be blank" }
        require(credential.bearerToken.isNotBlank()) { "bearerToken must not be blank" }

        val serialized = HermesJson.encodeToString(
            StoredCredentialPayload.serializer(),
            StoredCredentialPayload(
                serverId = credential.serverId,
                deviceId = credential.deviceId,
                bearerToken = credential.bearerToken,
                profileScope = credential.profileScope,
                defaultProfile = credential.defaultProfile,
                refreshToken = credential.refreshToken?.takeIf { it.isNotBlank() },
                accessTokenExpiresAtMs = credential.accessTokenExpiresAtMs,
                authProvider = credential.authProvider?.takeIf { it.isNotBlank() },
            ),
        )
        val plaintextBytes = serialized.toByteArray(StandardCharsets.UTF_8)
        val aadBytes = credential.serverId.toByteArray(StandardCharsets.UTF_8)
        val encodedBlob = try {
            encryptAesGcm(plaintextBytes, aadBytes)
        } finally {
            plaintextBytes.fill(0)
        }

        val prefKey = keyForServer(credential.serverId)
        dataStore.edit { prefs ->
            prefs[prefKey] = encodedBlob
        }
    }

    override suspend fun getCredential(serverId: String): DeviceCredential? {
        if (serverId.isBlank()) return null
        val prefs = dataStore.data.first()
        val encodedBlob = prefs[keyForServer(serverId)] ?: return null
        val aadBytes = serverId.toByteArray(StandardCharsets.UTF_8)
        val decryptedBytes = try {
            decryptAesGcm(encodedBlob, aadBytes)
        } catch (_: Exception) {
            // Tampered ciphertext, mismatched AAD, or rotated Keystore key: fail closed.
            return null
        }

        return try {
            val jsonStr = String(decryptedBytes, StandardCharsets.UTF_8)
            val parsed = HermesJson.decodeFromString(StoredCredentialPayload.serializer(), jsonStr)
            if (parsed.serverId != serverId) null
            else DeviceCredential(
                serverId = parsed.serverId,
                deviceId = parsed.deviceId,
                bearerToken = parsed.bearerToken,
                profileScope = parsed.profileScope,
                defaultProfile = parsed.defaultProfile,
                refreshToken = parsed.refreshToken?.takeIf { it.isNotBlank() },
                accessTokenExpiresAtMs = parsed.accessTokenExpiresAtMs,
                authProvider = parsed.authProvider?.takeIf { it.isNotBlank() },
            )
        } finally {
            decryptedBytes.fill(0)
        }
    }

    override suspend fun deleteCredential(serverId: String) {
        if (serverId.isBlank()) return
        val prefKey = keyForServer(serverId)
        dataStore.edit { prefs ->
            prefs.remove(prefKey)
        }
    }

    override suspend fun listServerIds(): Set<String> {
        val prefs = dataStore.data.first()
        return prefs.asMap().keys
            .map { it.name }
            .filter { it.startsWith(SERVER_KEY_PREFIX) }
            .map { it.removePrefix(SERVER_KEY_PREFIX) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun encryptAesGcm(plaintext: ByteArray, aad: ByteArray): String {
        val secretKey = keyProvider.getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv.size == GCM_IV_LENGTH_BYTES) { "Unexpected GCM IV length: ${iv.size}" }
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        val packed = ByteBuffer.allocate(1 + iv.size + ciphertext.size)
            .put(BLOB_VERSION)
            .put(iv)
            .put(ciphertext)
            .array()
        return Base64.getEncoder().encodeToString(packed)
    }

    private fun decryptAesGcm(encoded: String, aad: ByteArray): ByteArray {
        val packed = Base64.getDecoder().decode(encoded)
        require(packed.size > 1 + GCM_IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) { "Ciphertext blob truncated" }
        require(packed[0] == BLOB_VERSION) { "Unsupported credential blob version" }
        val iv = packed.copyOfRange(1, 1 + GCM_IV_LENGTH_BYTES)
        val ciphertext = packed.copyOfRange(1 + GCM_IV_LENGTH_BYTES, packed.size)
        val secretKey = keyProvider.getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun keyForServer(serverId: String): Preferences.Key<String> =
        stringPreferencesKey("$SERVER_KEY_PREFIX$serverId")

    companion object {
        const val DATASTORE_FILE_NAME = "device_credentials"
        private const val SERVER_KEY_PREFIX = "cred_v1_"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val BLOB_VERSION: Byte = 1
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BYTES = 16
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
