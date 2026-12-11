package com.hermes.android.wear

import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.hermes.android.wear.complication.DiaktorVoiceComplicationService
import com.hermes.android.wear.tile.DiaktorVoiceTileService

object WearLaunchIntents {
    const val ACTION_START_WATCH_VOICE = "com.hermes.android.wear.action.START_VOICE"
    const val EXTRA_PROFILE = "extra_wear_profile"

    fun watchHardwareDeviceName(): String {
        val model = Build.MODEL?.trim()?.takeIf { it.isNotBlank() } ?: "Pixel Watch 5"
        return if (model.contains("Wear OS", ignoreCase = true)) model else "$model (Wear OS)"
    }
}

object WearSurfaceRefreshRequester {
    fun requestRefreshAll(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            TileService.getUpdater(appCtx).requestUpdate(DiaktorVoiceTileService::class.java)
        }
        runCatching {
            ComplicationDataSourceUpdateRequester.create(
                appCtx,
                ComponentName(appCtx, DiaktorVoiceComplicationService::class.java),
            ).requestUpdateAll()
        }
    }
}
