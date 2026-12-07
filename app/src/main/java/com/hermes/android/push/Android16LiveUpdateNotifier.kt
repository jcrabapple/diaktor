package com.hermes.android.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hermes.android.MainActivity

/**
 * Priority 10: Android 16+ Live Update ongoing turn notification (`Notification.ProgressStyle` +
 * `setRequestPromotedOngoing(true)` via safe reflection on API 36+, falling back cleanly to a
 * standard ongoing progress notification on API 28–35).
 *
 * Hands off cleanly to a completion or approval alert when [cancelLiveTurnUpdate] is called.
 */
object Android16LiveUpdateNotifier {
    const val CHANNEL_ID_LIVE_TURNS = "hermes_live_turns_v1"
    const val LIVE_TURN_NOTIFICATION_ID = 41_901

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID_LIVE_TURNS) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID_LIVE_TURNS,
            "Active Turn Live Updates",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing Live Update chip while Hermes runs a long background turn."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun buildLiveTurnNotification(
        context: Context,
        title: String,
        statusText: String,
        progressPercent: Int?,
        sessionId: String?,
        profileName: String?,
    ): Notification {
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!sessionId.isNullOrBlank()) putExtra("session_id", sessionId)
            if (!profileName.isNullOrBlank()) putExtra("profile", profileName)
        }
        val pi = PendingIntent.getActivity(
            context,
            LIVE_TURN_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = Notification.Builder(context, CHANNEL_ID_LIVE_TURNS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title.ifBlank { "Hermes is working…" })
            .setContentText(statusText.ifBlank { "Running turn in background" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(pi)

        val clamped = progressPercent?.coerceIn(0, 100)
        if (clamped != null) {
            builder.setProgress(100, clamped, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        // Android 16 (API 36+) Live Update promotion + ProgressStyle (reflection-safe on compileSdk 35).
        applyAndroid16PromotedProgressStyle(builder, clamped ?: 35)

        return builder.build()
    }

    internal fun applyAndroid16PromotedProgressStyle(builder: Notification.Builder, progress: Int): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            val requestPromoted = builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
            requestPromoted.invoke(builder, true)
            val styleClass = Class.forName("android.app.Notification\$ProgressStyle")
            val styleInstance = styleClass.getDeclaredConstructor().newInstance()
            val setProgress = styleClass.getMethod("setProgress", Int::class.javaPrimitiveType)
            setProgress.invoke(styleInstance, progress.coerceIn(0, 100))
            val setStyle = builder.javaClass.getMethod("setStyle", Notification.Style::class.java)
            setStyle.invoke(builder, styleInstance)
            true
        }.getOrDefault(false)
    }

    fun postLiveTurnUpdate(
        context: Context,
        title: String,
        statusText: String,
        progressPercent: Int? = null,
        sessionId: String? = null,
        profileName: String? = null,
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.notify(
                LIVE_TURN_NOTIFICATION_ID,
                buildLiveTurnNotification(context, title, statusText, progressPercent, sessionId, profileName),
            )
        }
    }

    fun cancelLiveTurnUpdate(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.cancel(LIVE_TURN_NOTIFICATION_ID) }
    }
}
