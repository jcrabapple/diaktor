package com.hermes.android.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hermes.android.MainActivity
import com.hermes.android.applock.AppLockStore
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
    const val CHANNEL_ID_CHAT_REPLIES = "hermes_chat_replies_v1"
    const val CHANNEL_ID_CRON_RUNS = "hermes_cron_runs_v1"
    const val EXTRA_PROFILE = "hermes_push_profile"
    const val EXTRA_SESSION_ID = "hermes_push_session_id"
    const val EXTRA_PROMPT_ID = "hermes_push_prompt_id"
    const val EXTRA_SERVER_ID = "hermes_push_server_id"

    private fun actionUri(kind: String, vararg segments: String?): Uri =
        Uri.Builder()
            .scheme("diaktor")
            .authority(kind)
            .apply {
                segments.forEach { seg -> appendPath(seg.orEmpty()) }
            }
            .build()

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

    fun buildApprovalNotification(
        context: Context,
        payload: DecryptedPushPayload,
        appLocked: Boolean = AppLockStore.blocksNotificationReplies(context),
        serverId: String? = null,
    ): Notification {
        val notificationId = payload.promptId.hashCode().takeIf { it != 0 } ?: 7101
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = actionUri("open-approval", serverId, payload.profile, payload.sessionId, payload.promptId)
            putExtra(EXTRA_PROFILE, payload.profile)
            putExtra(EXTRA_SESSION_ID, payload.sessionId)
            putExtra(EXTRA_PROMPT_ID, payload.promptId)
            if (!serverId.isNullOrBlank()) putExtra(EXTRA_SERVER_ID, serverId)
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID_APPROVALS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (appLocked) "Diaktor" else payload.title)
            .setContentText(if (appLocked) "Approval waiting — unlock Diaktor to review" else payload.preview)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(if (appLocked) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pi)

        if (!appLocked && payload.kind.equals("approval", ignoreCase = true) && payload.promptId.isNotBlank()) {
            val allowOnceIntent = Intent(context, ApprovalActionReceiver::class.java).apply {
                action = ApprovalActionReceiver.ACTION_APPROVAL_DECISION
                data = actionUri("approval", serverId, payload.promptId, ApprovalShadeHandler.CHOICE_ONCE)
                putExtra(ApprovalActionReceiver.EXTRA_REQUEST_ID, payload.promptId)
                putExtra(ApprovalActionReceiver.EXTRA_CHOICE, ApprovalShadeHandler.CHOICE_ONCE)
                putExtra(ApprovalActionReceiver.EXTRA_PROFILE, payload.profile)
                putExtra(ApprovalActionReceiver.EXTRA_SESSION_ID, payload.sessionId)
                putExtra(ApprovalActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                if (!serverId.isNullOrBlank()) putExtra(ApprovalActionReceiver.EXTRA_SERVER_ID, serverId)
            }
            val allowPi = PendingIntent.getBroadcast(
                context,
                notificationId * 31 + 1,
                allowOnceIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val denyIntent = Intent(context, ApprovalActionReceiver::class.java).apply {
                action = ApprovalActionReceiver.ACTION_APPROVAL_DECISION
                data = actionUri("approval", serverId, payload.promptId, ApprovalShadeHandler.CHOICE_DENY)
                putExtra(ApprovalActionReceiver.EXTRA_REQUEST_ID, payload.promptId)
                putExtra(ApprovalActionReceiver.EXTRA_CHOICE, ApprovalShadeHandler.CHOICE_DENY)
                putExtra(ApprovalActionReceiver.EXTRA_PROFILE, payload.profile)
                putExtra(ApprovalActionReceiver.EXTRA_SESSION_ID, payload.sessionId)
                putExtra(ApprovalActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                if (!serverId.isNullOrBlank()) putExtra(ApprovalActionReceiver.EXTRA_SERVER_ID, serverId)
            }
            val denyPi = PendingIntent.getBroadcast(
                context,
                notificationId * 31 + 2,
                denyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            builder.addAction(
                NotificationCompat.Action.Builder(0, "Allow Once", allowPi)
                    .setAuthenticationRequired(true)
                    .build()
            )
            builder.addAction(
                NotificationCompat.Action.Builder(0, "Deny", denyPi)
                    .setAuthenticationRequired(true)
                    .build()
            )
        }
        return builder.build()
    }

    fun shouldDeliverPush(
        payload: DecryptedPushPayload,
        notifyChatTurnEnd: Boolean,
        cronMode: com.hermes.android.data.repository.CronNotificationMode,
    ): Boolean {
        if (payload.isCronNotification) {
            return when (cronMode) {
                com.hermes.android.data.repository.CronNotificationMode.OFF -> false
                com.hermes.android.data.repository.CronNotificationMode.FAILURES_ONLY -> payload.isCronFailure
                com.hermes.android.data.repository.CronNotificationMode.ALL -> true
            }
        }
        if (payload.isChatTurnEndNotification) {
            return notifyChatTurnEnd
        }
        return true
    }

    fun buildCronNotification(
        context: Context,
        payload: DecryptedPushPayload,
        appLocked: Boolean = AppLockStore.blocksNotificationReplies(context),
        serverId: String? = null,
    ): Notification {
        val notificationId = ("cron:${payload.profile}:${payload.sessionId}:${payload.promptId}").hashCode().takeIf { it != 0 } ?: 7309
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = actionUri("open-cron", serverId, payload.profile, payload.sessionId)
            putExtra(EXTRA_PROFILE, payload.profile)
            if (payload.sessionId.isNotBlank()) putExtra(EXTRA_SESSION_ID, payload.sessionId)
            if (!serverId.isNullOrBlank()) putExtra(EXTRA_SERVER_ID, serverId)
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID_CRON_RUNS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (appLocked) "Diaktor Cron" else payload.title.ifBlank { "Scheduled Job" })
            .setContentText(if (appLocked) "Scheduled job update — unlock Diaktor to view" else payload.preview)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (payload.isCronFailure) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .setVisibility(if (appLocked) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
    }

    fun postNotification(
        context: Context,
        payload: DecryptedPushPayload,
        serverId: String? = null,
    ) {
        val notifyChat = NotificationPreferencesStore.isChatTurnEndEnabled(context)
        val cronMode = NotificationPreferencesStore.getCronNotificationMode(context)
        if (!shouldDeliverPush(payload, notifyChatTurnEnd = notifyChat, cronMode = cronMode)) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        when {
            payload.isCronNotification -> {
                val notificationId = ("cron:${payload.profile}:${payload.sessionId}:${payload.promptId}").hashCode().takeIf { it != 0 } ?: 7309
                val notification = buildCronNotification(context, payload, serverId = serverId)
                runCatching { nm.notify(notificationId, notification) }
            }
            payload.isChatTurnEndNotification -> {
                postChatReplyNotification(
                    context = context,
                    profileName = payload.profile,
                    sessionId = payload.sessionId,
                    title = payload.title,
                    preview = payload.preview,
                    serverId = serverId,
                )
            }
            else -> {
                val notificationId = payload.promptId.hashCode().takeIf { it != 0 } ?: 7101
                val notification = buildApprovalNotification(context, payload, serverId = serverId)
                runCatching { nm.notify(notificationId, notification) }
            }
        }
    }

    fun buildChatReplyNotification(
        context: Context,
        profileName: String,
        sessionId: String,
        title: String,
        preview: String,
        appLocked: Boolean = AppLockStore.blocksNotificationReplies(context),
        serverId: String? = null,
    ): Notification {
        val notificationId = ("reply:$profileName:$sessionId").hashCode().takeIf { it != 0 } ?: 7209
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = actionUri("open-reply", serverId, profileName, sessionId)
            putExtra(EXTRA_PROFILE, profileName)
            putExtra(EXTRA_SESSION_ID, sessionId)
            if (!serverId.isNullOrBlank()) putExtra(EXTRA_SERVER_ID, serverId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID_CHAT_REPLIES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (appLocked) "Diaktor" else title.ifBlank { "Hermes" })
            .setContentText(if (appLocked) "New reply — unlock Diaktor to view" else preview)
            .setStyle(
                if (appLocked) null else NotificationCompat.BigTextStyle().bigText(preview)
            )
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(if (appLocked) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(contentPi)

        if (!appLocked && sessionId.isNotBlank()) {
            val remoteInput = RemoteInput.Builder(NotificationReplyReceiver.KEY_TEXT_REPLY)
                .setLabel("Reply to Hermes…")
                .build()
            val replyIntent = Intent(context, NotificationReplyReceiver::class.java).apply {
                action = NotificationReplyReceiver.ACTION_INLINE_REPLY
                setPackage(context.packageName)
                data = actionUri("reply", serverId, profileName, sessionId)
                putExtra(NotificationReplyReceiver.EXTRA_PROFILE, profileName)
                putExtra(NotificationReplyReceiver.EXTRA_SESSION_ID, sessionId)
                putExtra(NotificationReplyReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                if (!serverId.isNullOrBlank()) putExtra(NotificationReplyReceiver.EXTRA_SERVER_ID, serverId)
            }
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPi = PendingIntent.getBroadcast(
                context,
                notificationId * 31 + 7,
                replyIntent,
                replyFlags,
            )
            val replyAction = NotificationCompat.Action.Builder(0, "Reply", replyPi)
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(false)
                .setAuthenticationRequired(true)
                .build()
            builder.addAction(replyAction)
        }
        return builder.build()
    }

    fun postChatReplyNotification(
        context: Context,
        profileName: String,
        sessionId: String,
        title: String,
        preview: String,
        serverId: String? = null,
    ) {
        if (!NotificationPreferencesStore.isChatTurnEndEnabled(context)) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        val notificationId = ("reply:$profileName:$sessionId").hashCode().takeIf { it != 0 } ?: 7209
        val notification = buildChatReplyNotification(context, profileName, sessionId, title, preview, serverId = serverId)
        runCatching { nm.notify(notificationId, notification) }
    }

    fun postCronRunNotification(
        context: Context,
        profileName: String,
        sessionId: String,
        title: String,
        preview: String,
        isFailure: Boolean,
        serverId: String? = null,
    ) {
        val cronMode = NotificationPreferencesStore.getCronNotificationMode(context)
        val allow = when (cronMode) {
            com.hermes.android.data.repository.CronNotificationMode.OFF -> false
            com.hermes.android.data.repository.CronNotificationMode.FAILURES_ONLY -> isFailure
            com.hermes.android.data.repository.CronNotificationMode.ALL -> true
        }
        if (!allow) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        val payload = DecryptedPushPayload(
            kind = if (isFailure) "cron_failure" else "cron_run",
            sessionId = sessionId,
            profile = profileName,
            title = title,
            preview = preview,
            source = "cron",
            status = if (isFailure) "failed" else "ok",
        )
        val notificationId = ("cron:$profileName:$sessionId").hashCode().takeIf { it != 0 } ?: 7309
        runCatching { nm.notify(notificationId, buildCronNotification(context, payload, serverId = serverId)) }
    }

    fun postApprovalOutcomeNotification(
        context: Context,
        notificationId: Int,
        profileName: String,
        sessionId: String?,
        choice: String,
        outcome: ApprovalShadeOutcome,
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        val statusText = when (outcome) {
            ApprovalShadeOutcome.SENT, ApprovalShadeOutcome.RESOLVED ->
                if (choice == ApprovalShadeHandler.CHOICE_ONCE) "Approved once" else "Denied"
            ApprovalShadeOutcome.REFUSED_APP_LOCKED,
            ApprovalShadeOutcome.REFUSED_DEVICE_LOCKED -> "Unlock device to respond to approvals"
            ApprovalShadeOutcome.REFUSED_PROFILE_LOCKED -> "Blocked by Profile Lock"
            ApprovalShadeOutcome.REFUSED_SERVER_MISMATCH -> "Host changed — open Diaktor to review"
            ApprovalShadeOutcome.DISCONNECTED -> "Disconnected — open Diaktor to respond"
            ApprovalShadeOutcome.STALE -> "Approval request already resolved or expired"
            ApprovalShadeOutcome.REFUSED_INVALID_CHOICE, ApprovalShadeOutcome.FAILED ->
                "Could not send decision — open Diaktor to retry"
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROFILE, profileName)
            if (!sessionId.isNullOrBlank()) putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID_APPROVALS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Diaktor Approval")
            .setContentText(statusText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(notificationId, notification) }
    }

    fun postRepliedNotification(
        context: Context,
        notificationId: Int,
        profileName: String,
        sessionId: String,
        outcome: NotificationReplyOutcome,
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(nm)
        val statusText = when (outcome) {
            NotificationReplyOutcome.SENT -> "Replied"
            NotificationReplyOutcome.QUEUED_OFFLINE -> "Reply queued — will send on reconnect"
            NotificationReplyOutcome.REFUSED_APP_LOCKED,
            NotificationReplyOutcome.REFUSED_DEVICE_LOCKED -> "Unlock device to reply"
            NotificationReplyOutcome.REFUSED_PROFILE_LOCKED -> "Blocked by Profile Lock"
            NotificationReplyOutcome.REFUSED_SERVER_MISMATCH -> "Host changed — open Diaktor to reply"
            NotificationReplyOutcome.UNKNOWN_SESSION,
            NotificationReplyOutcome.EMPTY_REPLY,
            NotificationReplyOutcome.FAILED -> "Could not send reply — open Diaktor"
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROFILE, profileName)
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID_CHAT_REPLIES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Diaktor")
            .setContentText(statusText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(notificationId, notification) }
    }

    private fun ensureChannels(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID_APPROVALS,
                    "Hermes Approvals & Prompts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "End-to-end encrypted approval and clarification prompts from your Hermes host."
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID_CHAT_REPLIES,
                    "Hermes Live Chat Replies",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Background replies from live chats (excludes scheduled cron jobs)."
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID_CRON_RUNS,
                    "Hermes Scheduled Cron Runs",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Optional alerts for scheduled cron job runs, completely separate from live chat replies."
                }
            )
        }
    }
}
