package com.hermes.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.hermes.android.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Android 14+ `shortService` foreground service (`<= 3 min` hard limit) used when the user
 * backgrounds Hermes while an active run is awaiting approval.
 *
 * Implements [onTimeout] so the OS 3-minute short-service cap stops cleanly without throwing
 * `ForegroundServiceDidNotStopInTimeException`, plus an internal 170-second self-stop guard.
 */
class ApprovalWatchShortService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var autoStopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopGracefully()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val summary = intent?.getStringExtra(EXTRA_SUMMARY)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Waiting for active Hermes run / approval"
                val notification = buildNotification(summary)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                scheduleSafetyCap()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopGracefully()
    }

    override fun onDestroy() {
        autoStopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun scheduleSafetyCap() {
        autoStopJob?.cancel()
        autoStopJob = serviceScope.launch {
            delay(SAFETY_CAP_MS)
            stopGracefully()
        }
    }

    private fun stopGracefully() {
        autoStopJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(summary: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Run Approval Watch",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Brief background watch while an active Hermes turn awaits approval."
            }
            nm.createNotificationChannel(channel)
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("Hermes Run Active")
            .setContentText(summary)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        const val ACTION_START = "com.hermes.android.action.START_APPROVAL_WATCH"
        const val ACTION_STOP = "com.hermes.android.action.STOP_APPROVAL_WATCH"
        const val EXTRA_SUMMARY = "summary"
        const val CHANNEL_ID = "hermes_short_watch_v1"
        const val NOTIFICATION_ID = 7201
        const val SAFETY_CAP_MS = 170_000L // Strictly under Android 14+'s 3-minute shortService ceiling

        fun start(context: Context, summary: String) {
            val intent = Intent(context, ApprovalWatchShortService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SUMMARY, summary)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ApprovalWatchShortService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }
}
