package com.hermes.android.push

import android.content.Context
import com.hermes.android.protocol.crypto.WebPushCrypto

/**
 * Optional Play flavor push transport adapter (FCM token registration with RFC 8291 E2EE).
 * Still encrypts/decrypts payloads end-to-end with P-256 ECDH so FCM never sees cleartext.
 */
object FlavorPushTransport {
    const val TRANSPORT_ID = "fcm"
    const val DISPLAY_NAME = "Firebase Cloud Messaging (E2EE)"

    fun requestDistributorRegistration(context: Context, distributorPackage: String? = null): Boolean {
        // Play flavor receives FCM registration tokens via FirebaseMessaging callback when configured.
        return false
    }

    fun unregisterDistributor(context: Context, distributorPackage: String? = null) {
        // No-op without FirebaseMessaging runtime.
    }

    suspend fun handleEncryptedFcmData(
        context: Context,
        keyManager: PushKeyManager,
        ciphertextBase64Url: String,
    ) {
        val raw = WebPushCrypto.decodeBase64Url(ciphertextBase64Url)
        val payload = HermesPushProcessor.decryptPayload(keyManager, raw)
        HermesPushProcessor.postNotification(context, payload)
    }
}
