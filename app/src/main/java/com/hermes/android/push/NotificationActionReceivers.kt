package com.hermes.android.push

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.hermes.android.HermesApplication
import com.hermes.android.applock.AppLockStore
import com.hermes.android.applock.ProfileLockStore
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.ApprovalClientResponse
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.IncomingServerRequest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Result of answering an approval directly from the Android notification shade. */
enum class ApprovalShadeOutcome {
    SENT,
    RESOLVED,
    STALE,
    DISCONNECTED,
    FAILED,
    REFUSED_APP_LOCKED,
    REFUSED_DEVICE_LOCKED,
    REFUSED_PROFILE_LOCKED,
    REFUSED_SERVER_MISMATCH,
    REFUSED_INVALID_CHOICE,
}

/** Result of replying directly to a Hermes conversation from a notification RemoteInput. */
enum class NotificationReplyOutcome {
    SENT,
    QUEUED_OFFLINE,
    REFUSED_APP_LOCKED,
    REFUSED_DEVICE_LOCKED,
    REFUSED_PROFILE_LOCKED,
    REFUSED_SERVER_MISMATCH,
    UNKNOWN_SESSION,
    EMPTY_REPLY,
    FAILED,
}

/** Transport seam for unit-testing shade approval actions without a live WebSocket. */
interface ApprovalShadeTransport {
    val isConnected: Boolean
    fun respondLiveRequest(requestId: String, choice: String): Boolean
    suspend fun respondRpc(sessionId: String, executionGeneration: Int, requestId: String, choice: String): Boolean
    suspend fun markResolved(requestId: String)
}

/** Transport seam for unit-testing inline notification replies without a live WebSocket. */
interface NotificationReplyTransport {
    suspend fun sessionExists(serverId: String, profileName: String, sessionId: String): Boolean
    val isConnected: Boolean
    suspend fun submitPrompt(profileName: String, sessionId: String, text: String, submissionId: String): Boolean
    suspend fun enqueueOfflinePrompt(
        serverId: String,
        profileName: String,
        sessionId: String,
        text: String,
        submissionId: String,
    )
    suspend fun recordUserMessage(
        serverId: String,
        profileName: String,
        sessionId: String,
        text: String,
        submissionId: String,
    )
}

/**
 * Shared process-local registry connecting active `MainActivity` foreground state and live
 * server requests to notification shade receivers.
 */
object NotificationActionRegistry {
    @Volatile
    var isAppInForeground: Boolean = false

    val openApprovalRequests = ConcurrentHashMap<String, IncomingServerRequest>()
}

/**
 * Pure decision logic for 1-tap `Allow Once` / `Deny` notification shade actions.
 *
 * Security invariants:
 * - Refuses immediately when App Lock is enabled (even for stale PendingIntents).
 * - Only `"once"` and `"deny"` are permitted from the shade — never `"always"` / permanent allow.
 */
object ApprovalShadeHandler {
    const val CHOICE_ONCE = "once"
    const val CHOICE_DENY = "deny"

    suspend fun handle(
        requestId: String,
        sessionId: String?,
        executionGeneration: Int?,
        choice: String,
        appLocked: Boolean,
        transport: ApprovalShadeTransport,
        profileName: String? = null,
        lockedProfileName: String? = null,
        deviceLocked: Boolean = false,
        originServerId: String? = null,
        activeServerId: String? = null,
    ): ApprovalShadeOutcome {
        if (appLocked) return ApprovalShadeOutcome.REFUSED_APP_LOCKED
        if (deviceLocked) return ApprovalShadeOutcome.REFUSED_DEVICE_LOCKED
        if (!lockedProfileName.isNullOrBlank() &&
            (profileName.isNullOrBlank() || !lockedProfileName.equals(profileName.trim(), ignoreCase = true))
        ) {
            return ApprovalShadeOutcome.REFUSED_PROFILE_LOCKED
        }
        if (!originServerId.isNullOrBlank() && !activeServerId.isNullOrBlank() && originServerId != activeServerId) {
            return ApprovalShadeOutcome.REFUSED_SERVER_MISMATCH
        }
        if (choice != CHOICE_ONCE && choice != CHOICE_DENY) {
            return ApprovalShadeOutcome.REFUSED_INVALID_CHOICE
        }
        if (requestId.isBlank()) return ApprovalShadeOutcome.STALE

        if (transport.respondLiveRequest(requestId, choice)) {
            transport.markResolved(requestId)
            return ApprovalShadeOutcome.SENT
        }

        if (!transport.isConnected) return ApprovalShadeOutcome.DISCONNECTED
        if (sessionId.isNullOrBlank() || executionGeneration == null) {
            return ApprovalShadeOutcome.STALE
        }

        val ok = runCatching {
            transport.respondRpc(sessionId, executionGeneration, requestId, choice)
        }.getOrDefault(false)
        if (!ok) return ApprovalShadeOutcome.FAILED

        transport.markResolved(requestId)
        return ApprovalShadeOutcome.RESOLVED
    }
}

/**
 * Pure decision logic for Android `RemoteInput` direct-reply notifications.
 *
 * Security invariants:
 * - Refuses immediately when App Lock is enabled.
 * - Refuses when Profile Lock pins the app to a different profile.
 * - Validates the target session exists in local Room cache before sending/enqueueing.
 */
object NotificationReplyHandler {
    suspend fun handle(
        serverId: String,
        profileName: String,
        sessionId: String,
        replyText: String,
        appLocked: Boolean,
        lockedProfileName: String?,
        transport: NotificationReplyTransport,
        submissionId: String = "sub-${UUID.randomUUID().toString().take(12)}",
        deviceLocked: Boolean = false,
        originServerId: String? = null,
    ): NotificationReplyOutcome {
        if (appLocked) return NotificationReplyOutcome.REFUSED_APP_LOCKED
        if (deviceLocked) return NotificationReplyOutcome.REFUSED_DEVICE_LOCKED
        if (!originServerId.isNullOrBlank() && originServerId != serverId) {
            return NotificationReplyOutcome.REFUSED_SERVER_MISMATCH
        }
        val cleanText = replyText.trim()
        if (cleanText.isBlank()) return NotificationReplyOutcome.EMPTY_REPLY
        if (!lockedProfileName.isNullOrBlank() && !lockedProfileName.equals(profileName, ignoreCase = true)) {
            return NotificationReplyOutcome.REFUSED_PROFILE_LOCKED
        }
        if (serverId.isBlank() || sessionId.isBlank()) return NotificationReplyOutcome.UNKNOWN_SESSION
        if (!transport.sessionExists(serverId, profileName, sessionId)) {
            return NotificationReplyOutcome.UNKNOWN_SESSION
        }

        return try {
            transport.recordUserMessage(serverId, profileName, sessionId, cleanText, submissionId)
            val sent = transport.isConnected && runCatching {
                transport.submitPrompt(profileName, sessionId, cleanText, submissionId)
            }.getOrDefault(false)
            if (sent) {
                NotificationReplyOutcome.SENT
            } else {
                transport.enqueueOfflinePrompt(serverId, profileName, sessionId, cleanText, submissionId)
                NotificationReplyOutcome.QUEUED_OFFLINE
            }
        } catch (_: Exception) {
            NotificationReplyOutcome.FAILED
        }
    }
}

/**
 * Non-exported receiver for 1-tap `Allow Once` and `Deny` actions on approval notifications.
 */
class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_APPROVAL_DECISION) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)?.takeIf { it.isNotBlank() } ?: return
        val choice = intent.getStringExtra(EXTRA_CHOICE)?.takeIf { it.isNotBlank() } ?: return
        val profile = intent.getStringExtra(EXTRA_PROFILE).orEmpty().ifBlank { "default" }
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
        val originServerId = intent.getStringExtra(EXTRA_SERVER_ID)?.takeIf { it.isNotBlank() }
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, requestId.hashCode())
        val app = context.applicationContext as? HermesApplication ?: return
        val deviceLocked = (app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceLocked == true

        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            var postedOutcome = false
            try {
                withTimeout(ACTION_TIMEOUT_MS) {
                    val activeServer = app.database.serverDao().getActiveServer()
                    val serverId = activeServer?.serverId.orEmpty()
                    val lockedProfile = runCatching { ProfileLockStore(app).readLockedProfile() }.getOrNull()
                    val pendingEntity = if (serverId.isNotBlank()) {
                        runCatching {
                            app.database.pendingRequestDao().getRequest(serverId, requestId)
                        }.getOrNull()
                    } else null

                    val transport = object : ApprovalShadeTransport {
                        override val isConnected: Boolean
                            get() = app.gatewayClient.state.value is ConnectionState.Connected

                        override fun respondLiveRequest(requestId: String, choice: String): Boolean {
                            val req = NotificationActionRegistry.openApprovalRequests.remove(requestId) ?: return false
                            return runCatching {
                                req.respondTyped(
                                    ApprovalClientResponse.serializer(),
                                    ApprovalClientResponse(choice = choice),
                                )
                            }.isSuccess
                        }

                        override suspend fun respondRpc(
                            sessionId: String,
                            executionGeneration: Int,
                            requestId: String,
                            choice: String,
                        ): Boolean {
                            app.gatewayClient.respondApproval(
                                ApprovalRespondParams(
                                    sessionId = sessionId,
                                    executionGeneration = executionGeneration,
                                    promptId = requestId,
                                    choice = choice,
                                )
                            )
                            return true
                        }

                        override suspend fun markResolved(requestId: String) {
                            if (serverId.isNotBlank()) {
                                runCatching {
                                    app.databaseStore.resolvePendingServerRequest(serverId, requestId, status = "submitted")
                                }
                            }
                        }
                    }

                    val outcome = ApprovalShadeHandler.handle(
                        requestId = requestId,
                        sessionId = pendingEntity?.sessionId ?: sessionId,
                        executionGeneration = pendingEntity?.executionGeneration,
                        choice = choice,
                        appLocked = AppLockStore.blocksNotificationReplies(app),
                        transport = transport,
                        profileName = pendingEntity?.profileName ?: profile,
                        lockedProfileName = lockedProfile,
                        deviceLocked = deviceLocked,
                        originServerId = originServerId,
                        activeServerId = serverId.ifBlank { null },
                    )

                    HermesPushProcessor.postApprovalOutcomeNotification(
                        context = app,
                        notificationId = notificationId,
                        profileName = profile,
                        sessionId = pendingEntity?.sessionId ?: sessionId,
                        choice = choice,
                        outcome = outcome,
                    )
                    postedOutcome = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Approval shade action failed: ${SecretRedactor.redact(e.message)}")
                if (!postedOutcome) {
                    HermesPushProcessor.postApprovalOutcomeNotification(
                        context = app,
                        notificationId = notificationId,
                        profileName = profile,
                        sessionId = sessionId,
                        choice = choice,
                        outcome = ApprovalShadeOutcome.FAILED,
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ApprovalActionReceiver"
        private const val ACTION_TIMEOUT_MS = 6_000L
        const val ACTION_APPROVAL_DECISION = "com.hermes.android.action.NOTIFICATION_APPROVAL_DECISION"
        const val EXTRA_REQUEST_ID = "extra_approval_request_id"
        const val EXTRA_CHOICE = "extra_approval_choice"
        const val EXTRA_PROFILE = "extra_approval_profile"
        const val EXTRA_SESSION_ID = "extra_approval_session_id"
        const val EXTRA_SERVER_ID = "extra_approval_server_id"
        const val EXTRA_NOTIFICATION_ID = "extra_approval_notification_id"
    }
}

/**
 * Non-exported receiver for Android `RemoteInput` direct-reply chat notifications.
 */
class NotificationReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INLINE_REPLY) return
        val app = context.applicationContext as? HermesApplication ?: return
        val remoteInput = RemoteInput.getResultsFromIntent(intent)
        val replyText = remoteInput?.getCharSequence(KEY_TEXT_REPLY)?.toString().orEmpty()
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val profile = intent.getStringExtra(EXTRA_PROFILE).orEmpty().ifBlank { "default" }
        val originServerId = intent.getStringExtra(EXTRA_SERVER_ID)?.takeIf { it.isNotBlank() }
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, sessionId.hashCode())
        if (replyText.isBlank() || sessionId.isBlank()) return
        val deviceLocked = (app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceLocked == true

        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            var postedOutcome = false
            try {
                withTimeout(REPLY_TIMEOUT_MS) {
                    val activeServer = app.database.serverDao().getActiveServer()
                    if (activeServer == null) {
                        HermesPushProcessor.postRepliedNotification(
                            context = app,
                            notificationId = notificationId,
                            profileName = profile,
                            sessionId = sessionId,
                            outcome = NotificationReplyOutcome.UNKNOWN_SESSION,
                        )
                        postedOutcome = true
                        return@withTimeout
                    }
                    val serverId = activeServer.serverId
                    val lockedProfile = runCatching { ProfileLockStore(app).readLockedProfile() }.getOrNull()

                    val transport = object : NotificationReplyTransport {
                        override suspend fun sessionExists(
                            serverId: String,
                            profileName: String,
                            sessionId: String,
                        ): Boolean = app.database.sessionDao().getSession(serverId, profileName, sessionId) != null

                        override val isConnected: Boolean
                            get() = app.gatewayClient.state.value is ConnectionState.Connected

                        override suspend fun submitPrompt(
                            profileName: String,
                            sessionId: String,
                            text: String,
                            submissionId: String,
                        ): Boolean {
                            app.gatewayClient.submitPrompt(
                                PromptSubmitParams(
                                    profile = profileName,
                                    sessionId = sessionId,
                                    text = text,
                                    submissionId = submissionId,
                                )
                            )
                            return true
                        }

                        override suspend fun enqueueOfflinePrompt(
                            serverId: String,
                            profileName: String,
                            sessionId: String,
                            text: String,
                            submissionId: String,
                        ) {
                            val safeText = DatabaseSecretGuard.redactSecrets(text)
                            val payloadJson = HermesJson.encodeToString(
                                PromptSubmitParams.serializer(),
                                PromptSubmitParams(
                                    profile = profileName,
                                    sessionId = sessionId,
                                    text = safeText,
                                    submissionId = submissionId,
                                ),
                            )
                            runCatching {
                                app.database.outboundActionDao().enqueue(
                                    PendingOutboundActionEntity(
                                        idempotencyKey = submissionId,
                                        serverId = serverId,
                                        profileName = profileName,
                                        sessionId = sessionId,
                                        actionType = "prompt.submit",
                                        payloadJson = payloadJson,
                                        status = "queued",
                                        createdAt = System.currentTimeMillis(),
                                    )
                                )
                            }
                        }

                        override suspend fun recordUserMessage(
                            serverId: String,
                            profileName: String,
                            sessionId: String,
                            text: String,
                            submissionId: String,
                        ) {
                            val safeText = DatabaseSecretGuard.redactSecrets(text)
                            runCatching {
                                app.database.timelineDao().upsertDeduped(
                                    TimelineItemEntity(
                                        serverId = serverId,
                                        profileName = profileName,
                                        sessionId = sessionId,
                                        itemId = "user:$submissionId",
                                        submissionId = submissionId,
                                        role = "user",
                                        content = safeText,
                                        createdAt = System.currentTimeMillis(),
                                    )
                                )
                            }
                        }
                    }

                    val outcome = NotificationReplyHandler.handle(
                        serverId = serverId,
                        profileName = profile,
                        sessionId = sessionId,
                        replyText = replyText,
                        appLocked = AppLockStore.blocksNotificationReplies(app),
                        lockedProfileName = lockedProfile,
                        transport = transport,
                        deviceLocked = deviceLocked,
                        originServerId = originServerId,
                    )

                    HermesPushProcessor.postRepliedNotification(
                        context = app,
                        notificationId = notificationId,
                        profileName = profile,
                        sessionId = sessionId,
                        outcome = outcome,
                    )
                    postedOutcome = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Notification inline reply failed: ${SecretRedactor.redact(e.message)}")
                if (!postedOutcome) {
                    HermesPushProcessor.postRepliedNotification(
                        context = app,
                        notificationId = notificationId,
                        profileName = profile,
                        sessionId = sessionId,
                        outcome = NotificationReplyOutcome.FAILED,
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "NotificationReplyRx"
        private const val REPLY_TIMEOUT_MS = 6_000L
        const val ACTION_INLINE_REPLY = "com.hermes.android.action.NOTIFICATION_INLINE_REPLY"
        const val KEY_TEXT_REPLY = "key_diaktor_text_reply"
        const val EXTRA_PROFILE = "extra_reply_profile"
        const val EXTRA_SESSION_ID = "extra_reply_session_id"
        const val EXTRA_SERVER_ID = "extra_reply_server_id"
        const val EXTRA_NOTIFICATION_ID = "extra_reply_notification_id"
    }
}
