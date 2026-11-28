package com.hermes.android.os

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.hermes.android.R

/**
 * Android Quick Settings Tile ("Diaktor" / "Voice call").
 *
 * Collapses the Quick Settings shade via [TileLaunchActivity] (unlocking the keyguard first when
 * the device is locked) and launches Diaktor directly into a live voice session.
 */
class DiaktorQuickSettingsTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.app_name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = getString(R.string.qs_tile_subtitle_voice)
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val launch = {
            val trampoline = Intent(this, TileLaunchActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    3201,
                    trampoline,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(trampoline)
            }
        }
        if (isLocked) {
            unlockAndRun { launch() }
        } else {
            launch()
        }
    }
}

/**
 * Translucent trampoline activity so the Quick Settings shade collapses cleanly before routing
 * to [com.hermes.android.MainActivity] in Live Voice mode.
 */
class TileLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(DiaktorLaunchIntents.voiceCallIntent(this))
        finish()
    }
}
