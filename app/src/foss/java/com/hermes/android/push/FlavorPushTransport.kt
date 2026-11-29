package com.hermes.android.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.hermes.android.HermesApplication
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * FOSS flavor push transport: UnifiedPush (ntfy / Sunup / NextPush) — zero Google Play Services.
 *
 * Security invariants:
 * - Generates a random 128-bit per-install instance token before registering with an explicitly
 *   resolved distributor package (`setPackage`) — never broadcasts an unscoped static token.
 * - [UnifiedPushReceiver] rejects every connector broadcast unless its `"token"` extra matches
 *   the stored per-install token in constant time (and on API 34+, `sentFromPackage` matches the
 *   configured distributor package when known).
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

    private const val TAG = "DiaktorUnifiedPush"
    private const val AUTH_PREFS = "diaktor_unifiedpush_auth"
    private const val KEY_INSTANCE_TOKEN = "instance_token"
    private const val KEY_DISTRIBUTOR_PACKAGE = "distributor_package"
    private const val BROADCAST_TIMEOUT_MS = 8_000L

    fun findInstalledDistributors(context: Context): List<String> = runCatching {
        context.packageManager
            .queryBroadcastReceivers(Intent(ACTION_REGISTER), 0)
            .mapNotNull { it.activityInfo?.packageName?.trim()?.takeIf { pkg -> pkg.isNotBlank() && pkg != context.packageName } }
            .distinct()
    }.getOrDefault(emptyList())

    fun readStoredToken(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_INSTANCE_TOKEN, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    fun readConfiguredDistributor(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DISTRIBUTOR_PACKAGE, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    internal fun getOrCreateInstanceToken(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_INSTANCE_TOKEN, null)?.trim()?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_INSTANCE_TOKEN, token).apply()
        return token
    }

    internal fun clearAuthState(context: Context) {
        context.applicationContext
            .getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_INSTANCE_TOKEN)
            .remove(KEY_DISTRIBUTOR_PACKAGE)
            .apply()
    }

    internal fun isAuthorizedBroadcast(
        expectedToken: String?,
        expectedDistributor: String?,
        receivedToken: String?,
        senderPackage: String?,
    ): Boolean {
        val expected = expectedToken?.trim().orEmpty()
        val received = receivedToken?.trim().orEmpty()
        if (expected.isEmpty() || received.isEmpty()) return false
        val tokenMatches = MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            received.toByteArray(Charsets.UTF_8),
        )
        if (!tokenMatches) return false
        val configuredDist = expectedDistributor?.trim().orEmpty()
        if (configuredDist.isNotEmpty() && !senderPackage.isNullOrBlank() && senderPackage != configuredDist) {
            return false
        }
        return true
    }

    internal fun isValidHttpsEndpoint(endpoint: String): Boolean {
        if (!endpoint.startsWith("https://")) return false
        val uri = runCatching { Uri.parse(endpoint) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo.isNullOrBlank()
    }

    fun requestDistributorRegistration(context: Context, distributorPackage: String? = null): Boolean {
        val targetPackage = distributorPackage?.trim()?.takeIf { it.isNotBlank() }
            ?: readConfiguredDistributor(context)
            ?: findInstalledDistributors(context).firstOrNull()
        if (targetPackage.isNullOrBlank()) {
            Log.w(TAG, "Refusing unscoped UnifiedPush registration: no distributor package installed or configured")
            return false
        }
        val token = getOrCreateInstanceToken(context)
        context.applicationContext
            .getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISTRIBUTOR_PACKAGE, targetPackage)
            .apply()
        val intent = Intent(ACTION_REGISTER).apply {
            setPackage(targetPackage)
            putExtra("application", context.packageName)
            putExtra("token", token)
        }
        return runCatching {
            context.sendBroadcast(intent)
            true
        }.getOrDefault(false)
    }

    fun unregisterDistributor(context: Context, distributorPackage: String? = null) {
        val token = readStoredToken(context)
        val targetPackage = distributorPackage?.trim()?.takeIf { it.isNotBlank() }
            ?: readConfiguredDistributor(context)
        clearAuthState(context)
        if (token.isNullOrBlank() || targetPackage.isNullOrBlank()) return
        val intent = Intent(ACTION_UNREGISTER).apply {
            setPackage(targetPackage)
            putExtra("token", token)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    internal const val TIMEOUT_MS = BROADCAST_TIMEOUT_MS
}

/**
 * Receives authenticated UnifiedPush connector broadcasts, decrypting RFC 8291 `aes128gcm` push
 * bodies locally via [PushKeyManager] and [HermesPushProcessor].
 */
class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? HermesApplication ?: return
        val expectedToken = FlavorPushTransport.readStoredToken(context)
        val expectedDistributor = FlavorPushTransport.readConfiguredDistributor(context)
        val receivedToken = intent.getStringExtra("token")
        val senderPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sentFromPackage
        } else {
            null
        }
        if (!FlavorPushTransport.isAuthorizedBroadcast(expectedToken, expectedDistributor, receivedToken, senderPackage)) {
            Log.w("DiaktorUnifiedPush", "Rejected unauthorized UnifiedPush broadcast action=${intent.action}")
            return
        }

        val pending = goAsync()
        app.appScope.launch {
            try {
                withTimeout(FlavorPushTransport.TIMEOUT_MS) {
                    when (intent.action) {
                        FlavorPushTransport.ACTION_NEW_ENDPOINT -> {
                            val endpoint = intent.getStringExtra("endpoint").orEmpty().trim()
                            if (FlavorPushTransport.isValidHttpsEndpoint(endpoint)) {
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
                            FlavorPushTransport.clearAuthState(context)
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
