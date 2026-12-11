package com.hermes.android.audio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person

/**
 * Builds the ongoing `Notification.CallStyle.forOngoingCall` notification (via `NotificationCompat.CallStyle`
 * for full API 28–35 compatibility) used by [HermesVoiceService].
 */
object VoiceNotificationFactory {
    const val CHANNEL_ID = "hermes_voice_live_call"
    const val NOTIFICATION_ID = 4101

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Hermes Live Voice",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Ongoing Gemini Live voice session controls"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildOngoingCallNotification(
        context: Context,
        displayName: String = "Hermes Voice",
        statusText: String = "Listening",
        isMuted: Boolean = false,
        privacyCurtainActive: Boolean = false,
        contentIntent: PendingIntent? = null,
    ): Notification {
        ensureChannel(context)

        val caller = Person.Builder()
            .setName(displayName.ifBlank { "Hermes Voice" })
            .setImportant(true)
            .build()

        val hangUpIntent = PendingIntent.getService(
            context,
            REQ_CODE_HANG_UP,
            Intent(context, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_STOP_VOICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val muteIntent = PendingIntent.getService(
            context,
            REQ_CODE_TOGGLE_MUTE,
            Intent(context, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val resolvedStatus = when {
            privacyCurtainActive -> "Mic Muted · Privacy Curtain"
            isMuted -> "Muted"
            else -> statusText.ifBlank { "Live" }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(displayName.ifBlank { "Hermes Voice" })
            .setContentText(resolvedStatus)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(caller, hangUpIntent))
            .addAction(
                if (isMuted) android.R.drawable.ic_lock_silent_mode else android.R.drawable.ic_lock_silent_mode_off,
                if (isMuted) "Unmute" else "Mute",
                muteIntent,
            )

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }

        VoiceServiceRuntimeRegistry.notificationExtender?.invoke(
            context,
            NOTIFICATION_ID,
            builder,
            resolvedStatus,
        )

        return builder.build()
    }

    private const val REQ_CODE_HANG_UP = 41011
    private const val REQ_CODE_TOGGLE_MUTE = 41012
}
