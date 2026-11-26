package com.hermes.android.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hermes.android.HermesApplication
import kotlinx.coroutines.launch

/**
 * FOSS flavor push transport: UnifiedPush (ntfy / Sunup / NextPush) — zero Google Play Services.
 */
object FlavorPushTransport {
    const val TRANSPORT_ID = "unifiedpush"
    const val DISPLAY_NAME = "UnifiedPush (FOSS)"

    const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
    const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"
    const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
    const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
    const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"
    const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"

    fun requestDistributorRegistration(context: Context, distributorPackage: String? = null) {
        val intent = Intent(ACTION_REGISTER).apply {
            putExtra("application", context.packageName)
            putExtra("token", "hermes_default")
            if (!distributorPackage.isNullOrBlank()) {
                setPackage(distributorPackage)
            }
        }
        runCatching { context.sendBroadcast(intent) }
    }

    fun unregisterDistributor(context: Context, distributorPackage: String? = null) {
        val intent = Intent(ACTION_UNREGISTER).apply {
            putExtra("token", "hermes_default")
            if (!distributorPackage.isNullOrBlank()) {
                setPackage(distributorPackage)
            }
        }
        runCatching { context.sendBroadcast(intent) }
    }
}

/**
 * Receives standard UnifiedPush connector broadcasts, decrypting RFC 8291 `aes128gcm` push bodies
 * locally via [PushKeyManager] and [HermesPushProcessor].
 */
class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? HermesApplication ?: return
        val pending = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    FlavorPushTransport.ACTION_NEW_ENDPOINT -> {
                        val endpoint = intent.getStringExtra("endpoint").orEmpty().trim()
                        if (endpoint.startsWith("https://")) {
                            app.pushKeyManager.saveRegisteredEndpoint(
                                transport = FlavorPushTransport.TRANSPORT_ID,
                                endpoint = endpoint,
                            )
                            app.syncPushRegistrationIfPaired(endpoint)
                        }
                    }
                    FlavorPushTransport.ACTION_MESSAGE -> {
                        val rawBytes = intent.getByteArrayExtra("bytesMessage")
                            ?: intent.getStringExtra("message")?.toByteArray(Charsets.ISO_8859_1)
                        if (rawBytes != null && rawBytes.isNotEmpty()) {
                            runCatching {
                                val payload = HermesPushProcessor.decryptPayload(app.pushKeyManager, rawBytes)
                                HermesPushProcessor.postNotification(context, payload)
                            }
                        }
                    }
                    FlavorPushTransport.ACTION_UNREGISTERED -> {
                        app.pushKeyManager.clearPushRegistration()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
