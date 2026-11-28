package com.hermes.android.audio.readaloud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

object ReadAloudServiceRegistry {
    @Volatile
    var controller: ReadAloudController? = null

    @Volatile
    var contentIntentFactory: ((Context) -> PendingIntent?)? = null
}

/**
 * Foreground `mediaPlayback` service backing background Read Aloud with Android `MediaSession`
 * lockscreen Play / Pause / Stop controls (including a `CustomAction` for Stop on Android 13+).
 */
class ReadAloudService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var stateJob: Job? = null
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        ensureMediaSession()

        // Always call startForeground() before checking if playback already ended so rapid
        // Start -> Stop taps never trigger Android 12+ ForegroundServiceDidNotStartInTimeException.
        val controller = ReadAloudServiceRegistry.controller
        val currentState = controller?.state?.value ?: ReadAloudState()
        val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: currentState.title.ifBlank { "Hermes Reply" }

        when (intent?.action) {
            ACTION_STOP -> {
                if (!foregroundStarted) {
                    promoteForeground(title, ReadAloudPhase.PAUSED, 0, 0)
                }
                controller?.stop(notifyService = false)
                shutdownService()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                controller?.togglePauseResume()
                if (!foregroundStarted) {
                    val st = controller?.state?.value ?: currentState
                    promoteForeground(st.title.ifBlank { title }, st.phase, st.chunkIndex, st.chunkCount)
                }
            }
            else -> {
                promoteForeground(title, currentState.phase, currentState.chunkIndex, currentState.chunkCount)
                if (controller == null || !controller.state.value.isActive) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                observeController(controller)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stateJob?.cancel()
        stateJob = null
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeController(controller: ReadAloudController) {
        stateJob?.cancel()
        stateJob = serviceScope.launch {
            controller.state.collect { st ->
                if (!st.isActive) {
                    shutdownService()
                } else {
                    updateMediaSessionState(st)
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIFICATION_ID, buildNotification(st.title.ifBlank { "Hermes Reply" }, st.phase, st.chunkIndex, st.chunkCount))
                }
            }
        }
    }

    private fun promoteForeground(title: String, phase: ReadAloudPhase, chunkIdx: Int, chunkCount: Int) {
        val notif = buildNotification(title, phase, chunkIdx, chunkCount)
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, fgType)
        foregroundStarted = true
    }

    private fun shutdownService() {
        stateJob?.cancel()
        stateJob = null
        if (foregroundStarted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        mediaSession?.isActive = false
        stopSelf()
    }

    private fun ensureMediaSession() {
        if (mediaSession != null) return
        val session = MediaSession(this, "DiaktorReadAloud")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                ReadAloudServiceRegistry.controller?.resume()
            }

            override fun onPause() {
                ReadAloudServiceRegistry.controller?.pause()
            }

            override fun onStop() {
                ReadAloudServiceRegistry.controller?.stop(notifyService = false)
                shutdownService()
            }

            override fun onCustomAction(action: String, extras: Bundle?) {
                if (action == CUSTOM_ACTION_STOP) {
                    onStop()
                }
            }
        })
        session.isActive = true
        mediaSession = session
    }

    private fun updateMediaSessionState(st: ReadAloudState) {
        val session = mediaSession ?: return
        val pbState = when (st.phase) {
            ReadAloudPhase.PLAYING -> PlaybackState.STATE_PLAYING
            ReadAloudPhase.PAUSED -> PlaybackState.STATE_PAUSED
            ReadAloudPhase.LOADING -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_STOPPED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP
        val stopCustomAction = PlaybackState.CustomAction.Builder(
            CUSTOM_ACTION_STOP,
            "Stop",
            android.R.drawable.ic_menu_close_clear_cancel,
        ).build()
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(pbState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (pbState == PlaybackState.STATE_PLAYING) 1f else 0f)
                .addCustomAction(stopCustomAction)
                .build()
        )
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, st.title.ifBlank { "Hermes Reply" })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Diaktor · Read Aloud")
                .build()
        )
    }

    private fun buildNotification(
        title: String,
        phase: ReadAloudPhase,
        chunkIdx: Int,
        chunkCount: Int,
    ): Notification {
        val status = when (phase) {
            ReadAloudPhase.LOADING -> "Preparing audio…"
            ReadAloudPhase.PAUSED -> "Paused"
            ReadAloudPhase.PLAYING -> if (chunkCount > 1) "Reading part $chunkIdx of $chunkCount" else "Reading aloud"
            else -> "Read Aloud"
        }
        val toggleIntent = PendingIntent.getService(
            this,
            2001,
            Intent(this, ReadAloudService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2002,
            Intent(this, ReadAloudService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(status)
            .setOngoing(phase == ReadAloudPhase.PLAYING || phase == ReadAloudPhase.LOADING)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    null,
                    if (phase == ReadAloudPhase.PAUSED) "Resume" else "Pause",
                    toggleIntent,
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stopIntent,
                ).build()
            )
        ReadAloudServiceRegistry.contentIntentFactory?.invoke(this)?.let { builder.setContentIntent(it) }
        mediaSession?.sessionToken?.let { token ->
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1)
            )
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Read Aloud",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Background playback controls when Diaktor reads replies aloud"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    companion object {
        const val ACTION_START = "com.hermes.android.audio.readaloud.START"
        const val ACTION_TOGGLE_PAUSE = "com.hermes.android.audio.readaloud.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.hermes.android.audio.readaloud.STOP"
        const val EXTRA_TITLE = "extra_title"

        private const val CUSTOM_ACTION_STOP = "com.hermes.android.audio.readaloud.CUSTOM_STOP"
        private const val CHANNEL_ID = "diaktor_read_aloud"
        private const val NOTIFICATION_ID = 4202
    }
}
