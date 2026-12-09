package com.hermes.android.ui.theme

import android.app.Activity
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled

private val DefaultDarkBundle = SkinToColorScheme.convert(BuiltinSkins.nous, darkTheme = true)

val LocalHermesColors = staticCompositionLocalOf { DefaultDarkBundle.extendedColors }
val LocalHermesBranding = staticCompositionLocalOf { DefaultDarkBundle.branding }
val LocalReducedMotion = staticCompositionLocalOf { false }
val LocalFlatNoGlow = staticCompositionLocalOf { false }
val LocalUiDesignStyle = staticCompositionLocalOf { UiDesignStyle.EXPRESSIVE }
val LocalReadingPreferences = staticCompositionLocalOf { ReadingPreferences.DEFAULT }

@Composable
fun HermesTheme(
    skin: SkinPayload = BuiltinSkins.nous,
    themeSource: ThemeSource = ThemeSource.SYNC_WITH_SERVER,
    polarity: ThemePolarity = ThemePolarity.SYSTEM,
    pureBlackOled: Boolean = false,
    flatNoGlow: Boolean = false,
    uiDesignStyle: UiDesignStyle = UiDesignStyle.AUTO,
    hapticsEnabled: Boolean = true,
    readingPreferences: ReadingPreferences = ReadingPreferences.DEFAULT,
    forceDarkStatusBarIcons: Boolean = false,
    reducedMotionOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (polarity) {
        ThemePolarity.SYSTEM -> systemDark
        ThemePolarity.DARK -> true
        ThemePolarity.LIGHT -> false
    }

    val context = LocalContext.current
    val bundle = remember(skin, themeSource, darkTheme, pureBlackOled, context) {
        val raw = if (themeSource == ThemeSource.SYSTEM_WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dynamicScheme = if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            val base = SkinToColorScheme.convert(skin, darkTheme)
            SkinThemeBundle(
                colorScheme = dynamicScheme,
                extendedColors = SkinToColorScheme.extendedColorsForDynamicScheme(dynamicScheme, skin, darkTheme),
                branding = base.branding,
                isDark = darkTheme,
            )
        } else {
            SkinToColorScheme.convert(skin, darkTheme)
        }
        if (pureBlackOled && darkTheme) SkinToColorScheme.applyPureBlackOled(raw) else raw
    }

    val reducedMotion = reducedMotionOverride ?: remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(view, darkTheme, forceDarkStatusBarIcons) {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                val lightIcons = !darkTheme && !forceDarkStatusBarIcons
                controller.isAppearanceLightStatusBars = lightIcons
                controller.isAppearanceLightNavigationBars = lightIcons
            }
        }
    }

    val resolvedUiDesign = remember(uiDesignStyle) { uiDesignStyle.resolve() }
    CompositionLocalProvider(
        LocalHermesColors provides bundle.extendedColors,
        LocalHermesBranding provides bundle.branding,
        LocalReducedMotion provides reducedMotion,
        LocalFlatNoGlow provides flatNoGlow,
        LocalUiDesignStyle provides resolvedUiDesign,
        LocalDiaktorHapticsEnabled provides hapticsEnabled,
        LocalReadingPreferences provides readingPreferences.normalized(),
    ) {
        MaterialTheme(
            colorScheme = bundle.colorScheme,
            typography = HermesTypography,
            shapes = HermesShapes,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides bundle.colorScheme.onBackground,
                content = content,
            )
        }
    }
}
