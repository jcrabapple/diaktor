package com.hermes.android.wear.ui.theme

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Typography
import com.hermes.android.wear.R

/**
 * Pure `#000000` AMOLED color palette matched to Diaktor `Nous v1.0` (`docs/creative/DIRECTION-wear.md` Part 3).
 * Zero `androidx.compose.material3` dependencies.
 */
@Immutable
data class WearPalette(
    val background: Color = Color(0xFF000000),
    val surface: Color = Color(0xFF000000),
    val surfaceContainerLow: Color = Color(0xFF0D1117),
    val surfaceContainer: Color = Color(0xFF161B22),
    val surfaceContainerHigh: Color = Color(0xFF1D2E4F),
    val onBackground: Color = Color(0xFFE6EDF3),
    val onSurface: Color = Color(0xFFE6EDF3),
    val onSurfaceVariant: Color = Color(0xFF9198A1),
    val primary: Color = Color(0xFF4A84FE),
    val onPrimary: Color = Color(0xFF0B0D12),
    val secondary: Color = Color(0xFF79C0FF),
    val onSecondary: Color = Color(0xFF0B0D12),
    val thinking: Color = Color(0xFFBC8CFF),
    val ok: Color = Color(0xFF3FB950),
    val onOk: Color = Color(0xFF0B0D12),
    val okContainer: Color = Color(0xFF0E2414),
    val warn: Color = Color(0xFFD29922),
    val warnContainer: Color = Color(0xFF261D09),
    val error: Color = Color(0xFFFF6B65),
    val errorContainer: Color = Color(0xFF2D1618),
    val onErrorContainer: Color = Color(0xFFFF857D),
    val outline: Color = Color(0xFF5E6773),
    val outlineOnContainer: Color = Color(0xFF6E7681),
)

val HermesSans: FontFamily = FontFamily.SansSerif

val HermesMono: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

@Immutable
data class WearTypeScale(
    val wearTitle: TextStyle = TextStyle(
        fontFamily = HermesSans,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    val wearCaption: TextStyle = TextStyle(
        fontFamily = HermesSans,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.1.sp,
    ),
    val wearBody: TextStyle = TextStyle(
        fontFamily = HermesSans,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
    ),
    val wearButton: TextStyle = TextStyle(
        fontFamily = HermesSans,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
    ),
    val wearMonoBody: TextStyle = TextStyle(
        fontFamily = HermesMono,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    val wearMonoLabel: TextStyle = TextStyle(
        fontFamily = HermesMono,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp,
        fontFeatureSettings = "tnum",
    ),
    val wearMicro: TextStyle = TextStyle(
        fontFamily = HermesMono,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
    ),
)

object WearSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val cardRadius: Dp = 16.dp
    val hairline: Dp = 1.dp
    val accentRule: Dp = 2.dp
    val minTouchTarget: Dp = 48.dp
}

val LocalWearPalette = staticCompositionLocalOf { WearPalette() }
val LocalWearTypography = staticCompositionLocalOf { WearTypeScale() }
val LocalReducedMotion = staticCompositionLocalOf { false }

private val NousWearMaterialColors = Colors(
    primary = Color(0xFF4A84FE),
    primaryVariant = Color(0xFF1D2E4F),
    secondary = Color(0xFF79C0FF),
    secondaryVariant = Color(0xFF3FB950),
    background = Color(0xFF000000),
    surface = Color(0xFF161B22),
    error = Color(0xFFFF6B65),
    onPrimary = Color(0xFF0B0D12),
    onSecondary = Color(0xFF0B0D12),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3),
    onSurfaceVariant = Color(0xFF9198A1),
    onError = Color(0xFF0B0D12),
)

@Composable
fun WearHermesTheme(
    reducedMotionOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val palette = remember { WearPalette() }
    val typeScale = remember { WearTypeScale() }
    val systemReducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val reducedMotion = reducedMotionOverride ?: systemReducedMotion

    val wearTypography = remember(typeScale) {
        Typography(
            title2 = typeScale.wearTitle,
            title3 = typeScale.wearTitle,
            body1 = typeScale.wearCaption,
            body2 = typeScale.wearBody,
            button = typeScale.wearButton,
            caption1 = typeScale.wearMonoLabel,
            caption2 = typeScale.wearMicro,
        )
    }

    CompositionLocalProvider(
        LocalWearPalette provides palette,
        LocalWearTypography provides typeScale,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colors = NousWearMaterialColors,
            typography = wearTypography,
            content = content,
        )
    }
}
