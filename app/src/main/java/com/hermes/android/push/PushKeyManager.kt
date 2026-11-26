package com.hermes.android.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hermes.android.MainActivity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.crypto.WebPushCrypto
import com.hermes.android.protocol.crypto.WebPushKeyMaterial
import com.hermes.android.protocol.model.DecryptedPushPayload
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.pushKeyDataStore: DataStore<Preferences> by preferencesDataStore(name = "hermes_push_keys_v1")

/**
 * Generates and persists the device's P-256 ECDH keypair and 16-byte WebPush `auth` secret,
 * wrapping private key bytes and auth secret with an Android Keystore AES-GCM key.
 */
class PushKeyManager(
    private val context: Context,
    private val fallbackCipherKey: SecretKey? = null,
) {
    private val mutex = Mutex()

    suspend fun getOrCreateKeyMaterial(): WebPushKeyMaterial = mutex.withLock {
        val prefs = context.pushKeyDataStore.data.first()
        val encPriv = prefs[KEY_ENC_PRIV]
        val pubB64 = prefs[KEY_PUB]
        val encAuth = prefs[KEY_ENC_AUTH]
        if (!encPriv.isNullOrBlank() && !pubB64.isNullOrBlank() && !encAuth.isNullOrBlank()) {
            val existing = runCatching {
                WebPushKeyMaterial(
                    privateKeyPkcs8 = decryptBytes(encPriv),
                    publicKeyUncompressed = WebPushCrypto.decodeBase64Url(pubB64),
                    authSecret = decryptBytes(encAuth),
                )
            }.getOrNull()
            if (existing != null) return existing
        }

        val fresh = WebPushCrypto.generateKeyMaterial()
        context.pushKeyDataStore.edit { edit ->
            edit[KEY_ENC_PRIV] = encryptBytes(fresh.privateKeyPkcs8)
            edit[KEY_PUB] = fresh.p256dhBase64Url
            edit[KEY_ENC_AUTH] = encryptBytes(fresh.authSecret)
        }
        return fresh
    }

    suspend fun saveRegisteredEndpoint(transport: String, endpoint: String) {
        context.pushKeyDataStore.edit { edit ->
            edit[KEY_TRANSPORT] = transport
            edit[KEY_ENDPOINT] = endpoint
        }
    }

    suspend fun getRegisteredEndpoint(): Pair<String, String>? {
        val prefs = context.pushKeyDataStore.data.first()
        val transport = prefs[KEY_TRANSPORT] ?: return null
        val endpoint = prefs[KEY_ENDPOINT] ?: return null
        return transport to endpoint
    }

    suspend fun clearPushRegistration() {
        context.pushKeyDataStore.edit { edit ->
            edit.remove(KEY_TRANSPORT)
            edit.remove(KEY_ENDPOINT)
        }
    }

    private fun getOrCreateWrappingKey(): SecretKey {
        if (fallbackCipherKey != null) return fallbackCipherKey
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            ).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        KEYSTORE_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
        }.getOrElse {
            // Host JVM / Robolectric fallback when AndroidKeyStore provider is unavailable
            testFallbackKey
        }
    }

    private fun encryptBytes(plain: ByteArray): String {
        val key = getOrCreateWrappingKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val combined = ByteArray(1 + iv.size + ct.size)
        combined[0] = iv.size.toByte()
        iv.copyInto(combined, 1)
        ct.copyInto(combined, 1 + iv.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptBytes(encoded: String): ByteArray {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = raw[0].toInt() and 0xFF
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val ct = raw.copyOfRange(1 + ivLen, raw.size)
        val key = getOrCreateWrappingKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "hermes_webpush_wrap_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"

        private val KEY_ENC_PRIV = stringPreferencesKey("enc_priv_pkcs8")
        private val KEY_PUB = stringPreferencesKey("pub_p256dh")
        private val KEY_ENC_AUTH = stringPreferencesKey("enc_auth_secret")
        private val KEY_TRANSPORT = stringPreferencesKey("push_transport")
        private val KEY_ENDPOINT = stringPreferencesKey("push_endpoint")

        private val testFallbackKey: SecretKey by lazy {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            SecretKeySpec(bytes, "AES")
        }
    }
}

/**
 * Decrypts RFC 8291 (`aes128gcm`) push bodies and posts local Android notifications deep-linking
 * directly to the target profile/session.
 */
object HermesPushProcessor {
    const val CHANNEL_ID_APPROVALS = "hermes_approvals_v1"
    const val EXTRA_PROFILE = "hermes_push_profile"
    const val EXTRA_SESSION_ID = "hermes_push_session_id"
    const val EXTRA_PROMPT_ID = "hermes_push_prompt_id"

    suspend fun decryptPayload(
        keyManager: PushKeyManager,
        ciphertextBody: ByteArray,
    ): DecryptedPushPayload {
        val material = keyManager.getOrCreateKeyMaterial()
        val plaintext = WebPushCrypto.decryptAes128Gcm(
            body = ciphertextBody,
            privateKeyPkcs8 = material.privateKeyPkcs8,
            publicKeyUncompressed = material.publicKeyUncompressed,
            authSecret = material.authSecret,
        )
        return HermesJson.decodeFromString(
            DecryptedPushPayload.serializer(),
            String(plaintext, Charsets.UTF_8),
        )
    }

    fun postNotification(context: Context, payload: DecryptedPushPayload) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID_APPROVALS,
                "Hermes Approvals & Prompts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "End-to-end encrypted approval and clarification prompts from your Hermes host."
            }
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROFILE, payload.profile)
            putExtra(EXTRA_SESSION_ID, payload.sessionId)
            putExtra(EXTRA_PROMPT_ID, payload.promptId)
        }
        val pi = PendingIntent.getActivity(
            context,
            payload.promptId.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_APPROVALS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(payload.title)
            .setContentText(payload.preview)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching { nm.notify(payload.promptId.hashCode().takeIf { it != 0 } ?: 7101, notification) }
    }
}
