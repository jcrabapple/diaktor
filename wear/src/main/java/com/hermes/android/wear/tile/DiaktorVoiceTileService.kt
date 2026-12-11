package com.hermes.android.wear.tile

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.hermes.android.wear.R
import com.hermes.android.wear.WearHermesApplication
import com.hermes.android.wear.WearLaunchIntents
import com.hermes.android.wear.WearMainActivity
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * One-tap Wear OS Voice Tile (`WAVE8_WEAR_SPEC.md` §5.3.2 `D14`, `docs/creative/DIRECTION-wear.md` §6.4).
 */
class DiaktorVoiceTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest,
    ): ListenableFuture<TileBuilders.Tile> = CallbackToFutureAdapter.getFuture { completer ->
        val job = tileScope.launch {
            try {
                val store = (application as? WearHermesApplication)?.preferencesStore
                    ?: WearPreferencesStore(applicationContext)
                val snap = store.getSnapshot()
                val tile = buildVoiceTile(
                    context = this@DiaktorVoiceTileService,
                    deviceParams = requestParams.deviceConfiguration,
                    isPaired = snap.pairedHost != null,
                    activeProfile = snap.effectiveProfile,
                    isProfileLocked = snap.isProfileLocked,
                )
                completer.set(tile)
            } catch (t: Throwable) {
                completer.setException(t)
            }
        }
        completer.addCancellationListener({ job.cancel() }, Runnable::run)
        "DiaktorVoiceTileRequest"
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { completer ->
        val resources = ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .addIdToImageMapping(
                RES_ID_MIC,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_wear_mic)
                            .build()
                    )
                    .build(),
            )
            .build()
        completer.set(resources)
        "DiaktorVoiceTileResources"
    }

    companion object {
        const val RESOURCES_VERSION = "wear_tile_v1"
        const val RES_ID_MIC = "ic_wear_mic"

        private val NousTileColors = Colors(
            0xFF4A84FE.toInt(), // primary (Nous Blue)
            0xFF0B0D12.toInt(), // onPrimary
            0xFF161B22.toInt(), // surface (surfaceContainer)
            0xFFE6EDF3.toInt(), // onSurface
        )
        private const val COLOR_NOUS_ICE = 0xFF79C0FF.toInt()

        internal fun buildLaunchClickable(
            packageName: String,
            id: String,
            profileWireName: String?,
        ): ModifiersBuilders.Clickable {
            val activityBuilder = ActionBuilders.AndroidActivity.Builder()
                .setPackageName(packageName)
                .setClassName(WearMainActivity::class.java.name)
            if (!profileWireName.isNullOrBlank()) {
                activityBuilder.addKeyToExtraMapping(
                    WearLaunchIntents.EXTRA_PROFILE,
                    ActionBuilders.stringExtra(profileWireName),
                )
            }
            val launchAction = ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(activityBuilder.build())
                .build()
            return ModifiersBuilders.Clickable.Builder()
                .setId(id)
                .setOnClick(launchAction)
                .build()
        }

        internal fun buildVoiceTile(
            context: Context,
            deviceParams: DeviceParametersBuilders.DeviceParameters?,
            isPaired: Boolean,
            activeProfile: WearVoiceProfile,
            isProfileLocked: Boolean,
        ): TileBuilders.Tile {
            val resolvedDevice = deviceParams ?: DeviceParametersBuilders.DeviceParameters.Builder()
                .setScreenWidthDp(192)
                .setScreenHeightDp(192)
                .setScreenDensity(2.0f)
                .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
                .build()

            val primaryChipColors = ChipColors.primaryChipColors(NousTileColors)
            val secondaryChipColors = ChipColors.secondaryChipColors(NousTileColors)

            val layoutBuilder = PrimaryLayout.Builder(resolvedDevice)
                .setResponsiveContentInsetEnabled(true)

            if (!isPaired) {
                layoutBuilder.setPrimaryLabelTextContent(
                    Text.Builder(context, "DIAKTOR")
                        .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                        .setColor(androidx.wear.protolayout.ColorBuilders.argb(COLOR_NOUS_ICE))
                        .build()
                )
                layoutBuilder.setContent(
                    Chip.Builder(
                        context,
                        buildLaunchClickable(context.packageName, "tile_pair_diaktor", profileWireName = null),
                        resolvedDevice,
                    )
                        .setChipColors(primaryChipColors)
                        .setWidth(DimensionBuilders.expand())
                        .setPrimaryLabelContent("Pair Diaktor")
                        .setContentDescription("Pair Diaktor on watch")
                        .build()
                )
            } else {
                val headerText = "DIAKTOR · ${activeProfile.displayLabel.uppercase()}"
                layoutBuilder.setPrimaryLabelTextContent(
                    Text.Builder(context, headerText)
                        .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                        .setColor(androidx.wear.protolayout.ColorBuilders.argb(COLOR_NOUS_ICE))
                        .build()
                )

                val primaryTalkChip = Chip.Builder(
                    context,
                    buildLaunchClickable(
                        packageName = context.packageName,
                        id = "tile_talk_${activeProfile.wireName}",
                        profileWireName = activeProfile.wireName,
                    ),
                    resolvedDevice,
                )
                    .setChipColors(primaryChipColors)
                    .setWidth(DimensionBuilders.expand())
                    .setIconContent(RES_ID_MIC)
                    .setPrimaryLabelContent("Tap to Talk")
                    .setSecondaryLabelContent(activeProfile.displayLabel)
                    .setContentDescription("Start ${activeProfile.displayLabel} voice turn")
                    .build()

                layoutBuilder.setContent(primaryTalkChip)

                if (!isProfileLocked) {
                    val alternate = activeProfile.toggled()
                    val alternateChip = CompactChip.Builder(
                        context,
                        "Use ${alternate.displayLabel}",
                        buildLaunchClickable(
                            packageName = context.packageName,
                            id = "tile_switch_${alternate.wireName}",
                            profileWireName = alternate.wireName,
                        ),
                        resolvedDevice,
                    )
                        .setChipColors(secondaryChipColors)
                        .setContentDescription("Launch ${alternate.displayLabel} voice turn")
                        .build()
                    layoutBuilder.setPrimaryChipContent(alternateChip)
                }
            }

            return TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layoutBuilder.build()))
                .build()
        }
    }
}
