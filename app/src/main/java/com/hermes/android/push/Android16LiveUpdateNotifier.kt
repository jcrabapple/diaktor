package com.hermes.android.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hermes.android.MainActivity
import com.hermes.android.applock.AppLockStore
import com.hermes.android.os.DiaktorLaunchIntents
import com.hermes.android.protocol.security.SecretRedactor

/**
 * Priority 10: Android 16+ Live Update ongoing turn notification (`Notification.ProgressStyle` +
 * `setRequestPromotedOngoing(true)` via safe reflection on API 36+, falling back cleanly to a
 * standard ongoing progress notification on API 28–35).
 *
 * Hands off cleanly to a completion or approval alert when [cancelLiveTurnUpdate] is called.
 */
object Android16LiveUpdateNotifier {
    const val CHANNEL_ID_LIVE_TURNS = "hermes_live_turns_v2"
    const val LIVE_TURN_NOTIFICATION_ID = 41_901

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID_LIVE_TURNS) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID_LIVE_TURNS,
            "Active Turn Live Updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Ongoing Live Update chip while Hermes runs a long background turn."
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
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
        val appLocked = AppLockStore.blocksNotificationReplies(context)
        val openIntent = if (!sessionId.isNullOrBlank()) {
            DiaktorLaunchIntents.openSessionIntent(
                context = context,
                sessionId = sessionId,
                profileName = profileName?.ifBlank { "default" } ?: "default",
            )
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            LIVE_TURN_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val safeTitle = if (appLocked) {
            "Hermes is working…"
        } else {
            SecretRedactor.redact(title).ifBlank { "Hermes is working…" }
        }
        val safeStatus = if (appLocked) {
            "Unlock Diaktor to view live turn details"
        } else {
            SecretRedactor.redact(statusText).ifBlank { "Running turn in background" }
        }

        val builder = Notification.Builder(context, CHANNEL_ID_LIVE_TURNS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(safeTitle)
            .setContentText(safeStatus)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(if (appLocked) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(pi)

        val clamped = progressPercent?.coerceIn(0, 100)
        if (clamped != null) {
            builder.setProgress(100, clamped, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        // Android 16 (API 36+) Live Update promotion + ProgressStyle (reflection-safe on compileSdk 35).
        applyAndroid16PromotedProgressStyle(builder, clamped)

        return builder.build()
    }

    internal fun applyAndroid16PromotedProgressStyle(builder: Notification.Builder, progress: Int?): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            val requestPromoted = builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
            requestPromoted.invoke(builder, true)
            val styleClass = Class.forName("android.app.Notification\$ProgressStyle")
            val styleInstance = styleClass.getDeclaredConstructor().newInstance()
            if (progress != null) {
                val setProgress = styleClass.getMethod("setProgress", Int::class.javaPrimitiveType)
                setProgress.invoke(styleInstance, progress.coerceIn(0, 100))
            } else {
                val setIndeterminate = styleClass.getMethod("setProgressIndeterminate", Boolean::class.javaPrimitiveType)
                setIndeterminate.invoke(styleInstance, true)
            }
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
