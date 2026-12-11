package com.hermes.android.wear.complication

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.hermes.android.wear.R
import com.hermes.android.wear.WearHermesApplication
import com.hermes.android.wear.WearLaunchIntents
import com.hermes.android.wear.WearMainActivity
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile

/**
 * Watch-face complication launching a Diaktor chained voice turn in one tap
 * (`WAVE8_WEAR_SPEC.md` §5.3.3 `D14`, `docs/creative/DIRECTION-wear.md` §6.4).
 */
class DiaktorVoiceComplicationService : SuspendingComplicationDataSourceService() {

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val store = (application as? WearHermesApplication)?.preferencesStore
            ?: WearPreferencesStore(applicationContext)
        val snap = store.getSnapshot()
        return buildComplicationData(
            context = this,
            type = request.complicationType,
            profile = snap.effectiveProfile,
            includeTapAction = true,
        )
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildComplicationData(
            context = this,
            type = type,
            profile = WearVoiceProfile.DEFAULT,
            includeTapAction = false,
        )

    companion object {
        private const val REQ_CODE_COMPLICATION_TAP = 4201

        internal fun buildLaunchTapIntent(context: Context): PendingIntent {
            val intent = Intent(context, WearMainActivity::class.java).apply {
                action = WearLaunchIntents.ACTION_START_WATCH_VOICE
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQ_CODE_COMPLICATION_TAP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        internal fun buildComplicationData(
            context: Context,
            type: ComplicationType,
            profile: WearVoiceProfile,
            includeTapAction: Boolean,
        ): ComplicationData? {
            val shortLabel = if (profile == WearVoiceProfile.VOICE) "Voice" else "Hermes"
            val contentDesc = PlainComplicationText.Builder("Start Diaktor ${profile.displayLabel} voice").build()
            val icon = Icon.createWithResource(context, R.drawable.ic_diaktor_mono)
            val monoImage = MonochromaticImage.Builder(icon).build()
            val tapAction = if (includeTapAction) buildLaunchTapIntent(context) else null

            return when (type) {
                ComplicationType.SHORT_TEXT -> {
                    ShortTextComplicationData.Builder(
                        text = PlainComplicationText.Builder(shortLabel).build(),
                        contentDescription = contentDesc,
                    )
                        .setTitle(PlainComplicationText.Builder("Diaktor").build())
                        .setMonochromaticImage(monoImage)
                        .apply { if (tapAction != null) setTapAction(tapAction) }
                        .build()
                }

                ComplicationType.SMALL_IMAGE -> {
                    val smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build()
                    SmallImageComplicationData.Builder(
                        smallImage = smallImage,
                        contentDescription = contentDesc,
                    )
                        .apply { if (tapAction != null) setTapAction(tapAction) }
                        .build()
                }

                ComplicationType.MONOCHROMATIC_IMAGE -> {
                    MonochromaticImageComplicationData.Builder(
                        monochromaticImage = monoImage,
                        contentDescription = contentDesc,
                    )
                        .apply { if (tapAction != null) setTapAction(tapAction) }
                        .build()
                }

                else -> null
            }
        }
    }
}
