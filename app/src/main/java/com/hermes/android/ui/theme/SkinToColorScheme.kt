package com.hermes.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.hermes.android.protocol.model.SkinPayload
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class ThemeSource {
    SYNC_WITH_SERVER,
    SYSTEM_WALLPAPER,
}

enum class ThemePolarity {
    SYSTEM,
    DARK,
    LIGHT,
}

@Immutable
data class HermesBranding(
    val skinName: String = "default",
    val agentName: String = "Hermes",
    val responseLabel: String = "Hermes",
    val promptSymbol: String = "❯",
    val toolPrefix: String = "┊",
    val welcomeGlyph: String = "☤",
)

@Immutable
data class HermesExtendedColors(
    val ok: Color,
    val okContainer: Color,
    val onOkContainer: Color,
    val warn: Color,
    val warnContainer: Color,
    val onWarnContainer: Color,
    val bad: Color,
    val toolAccent: Color,
    val thinkingText: Color,
    val voiceStageBg: Color,
    val voiceStageSurface: Color,
    val voiceStagePrimary: Color,
    val diffAddedBg: Color,
    val diffAddedFg: Color,
    val diffAddedWordBg: Color,
    val diffRemovedBg: Color,
    val diffRemovedFg: Color,
    val diffRemovedWordBg: Color,
    val privacyCurtainScrim: Color = Color(0xFA090B0F),
)

@Immutable
data class SkinThemeBundle(
    val colorScheme: ColorScheme,
    val extendedColors: HermesExtendedColors,
    val branding: HermesBranding,
    val isDark: Boolean,
)

/**
 * Deterministic `SkinPayload` -> Material 3 `ColorScheme` + `HermesExtendedColors` generator
 * implementing `docs/DESIGN.md` §3 with guaranteed WCAG 2.2 AA (`>= 4.5:1`) contrast clamping
 * across all 9 built-in Hermes skins and arbitrary user YAML skins in both Dark and Light polarity.
 */
object SkinToColorScheme {
    private val DARK_INK = Color(0xFF0B0D12)
    private val LIGHT_INK = Color(0xFFFFFFFF)
    private val DEFAULT_DARK_BG = Color(0xFF0E1015)
    private val DEFAULT_LIGHT_BG = Color(0xFFFAF9F6)

    /**
     * Remaps any dark theme bundle onto a true `#000000` OLED canvas while keeping stepped tonal
     * surfaces crisp and preserving WCAG AA foreground contrast. No-op in Light mode.
     */
    fun applyPureBlackOled(bundle: SkinThemeBundle): SkinThemeBundle {
        if (!bundle.isDark) return bundle
        val cs = bundle.colorScheme
        val ext = bundle.extendedColors
        return bundle.copy(
            colorScheme = cs.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF07070A),
                surfaceContainer = Color(0xFF0E0E12),
                surfaceContainerHigh = Color(0xFF15151B),
                surfaceContainerHighest = Color(0xFF1D1D25),
                surfaceVariant = Color(0xFF14141A),
            ),
            extendedColors = ext.copy(
                voiceStageBg = Color.Black,
                voiceStageSurface = Color(0xFF101014),
                privacyCurtainScrim = Color(0xFC000000),
            ),
        )
    }

    fun convert(skin: SkinPayload, darkTheme: Boolean): SkinThemeBundle {
        val merged = LinkedHashMap<String, String>(skin.colors)
        if (darkTheme) {
            merged.putAll(skin.darkColors)
        } else {
            merged.putAll(skin.lightColors)
        }

        val accentSeed = pick(merged, "ui_accent", "banner_accent", "banner_title")
            ?: if (darkTheme) Color(0xFFFFBF00) else Color(0xFF9E6E00)

        val rawBg = pick(merged, "background", "status_bar_bg")
        val rawBgLum = rawBg?.let(::relativeLuminance)
        val polarityMatches = rawBgLum != null && ((darkTheme && rawBgLum < 0.4f) || (!darkTheme && rawBgLum >= 0.4f))

        val background = when {
            darkTheme && polarityMatches && rawBg != null -> {
                // Keep dark canvas deeply grounded (lum <= 0.08) so tonal steps remain crisp.
                if (relativeLuminance(rawBg) > 0.08f) mix(DEFAULT_DARK_BG, rawBg, 0.45f) else rawBg
            }
            darkTheme -> mix(DEFAULT_DARK_BG, accentSeed, 0.04f)
            skin.lightColors.isNotEmpty() -> {
                val lightBg = pick(merged, "background")
                if (lightBg != null && relativeLuminance(lightBg) >= 0.55f) lightBg else DEFAULT_LIGHT_BG
            }
            polarityMatches && rawBg != null && relativeLuminance(rawBg) >= 0.72f -> rawBg
            else -> mix(DEFAULT_LIGHT_BG, accentSeed, 0.03f)
        }
        val surface = background

        val rawOnBg = pick(merged, "ui_text", "banner_text", "status_bar_text")
            ?: if (darkTheme) Color(0xFFEAECEF) else Color(0xFF14171F)
        val onBackground = clampAA(rawOnBg, background, minRatio = 7.0f, preferLight = darkTheme)
        val onSurface = onBackground

        val surfaceContainerLowest = if (darkTheme) {
            mix(background, Color.Black, 0.25f)
        } else {
            Color.White
        }
        val surfaceContainerLow = if (darkTheme) {
            mix(background, onSurface, 0.03f)
        } else {
            mix(background, Color.Black, 0.02f)
        }

        val rawStatusBg = pick(merged, "status_bar_bg")
        val surfaceContainer = if (rawStatusBg != null && matchesSurfacePolarity(rawStatusBg, darkTheme)) {
            mix(background, rawStatusBg, 0.65f)
        } else if (darkTheme) {
            mix(background, onSurface, 0.055f)
        } else {
            mix(background, Color.Black, 0.04f)
        }

        val rawMenuBg = pick(merged, "completion_menu_bg")
        val surfaceContainerHigh = if (rawMenuBg != null && matchesSurfacePolarity(rawMenuBg, darkTheme)) {
            val blended = mix(background, rawMenuBg, 0.75f)
            if (darkTheme && relativeLuminance(blended) > 0.12f) mix(background, onSurface, 0.085f) else blended
        } else if (darkTheme) {
            mix(background, onSurface, 0.085f)
        } else {
            mix(background, Color.Black, 0.06f)
        }

        val rawCurrentBg = pick(merged, "completion_menu_current_bg")
        val surfaceContainerHighest = if (rawCurrentBg != null && matchesSurfacePolarity(rawCurrentBg, darkTheme)) {
            val blended = mix(surfaceContainerHigh, rawCurrentBg, 0.55f)
            if (darkTheme && relativeLuminance(blended) > 0.16f) mix(background, onSurface, 0.12f) else blended
        } else if (darkTheme) {
            mix(background, onSurface, 0.12f)
        } else {
            mix(background, Color.Black, 0.09f)
        }

        val surfaceVariant = if (darkTheme) {
            mix(background, onSurface, 0.10f)
        } else {
            mix(background, Color.Black, 0.07f)
        }

        // Clamp against the highest-luminance (dark) or lowest-luminance (light) surface container
        // so all foregrounds guarantee >= 4.5:1 across surface, surfaceContainer, AND surfaceContainerHigh!
        val worstCaseSurface = pickWorstCaseBg(listOf(surface, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest), darkTheme)

        val highContrast = BuiltinSkins.isHighContrast(skin.name)
        val fgMinRatio = if (highContrast) 7.0f else 4.6f
        val outlineMinRatio = if (highContrast) 4.6f else 3.1f
        val outlineVariantMix = if (highContrast) 0.65f else 0.42f

        val rawOnSurfaceVariant = pick(merged, "banner_dim", "status_bar_dim")
            ?: mix(onSurface, surface, 0.38f)
        val onSurfaceVariant = clampAgainstAll(
            rawOnSurfaceVariant,
            listOf(surface, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest),
            minRatio = fgMinRatio,
            preferLight = darkTheme,
        )

        val primary = clampAgainstAll(
            accentSeed,
            listOf(surface, surfaceContainer, surfaceContainerHigh),
            minRatio = fgMinRatio,
            preferLight = darkTheme,
        )
        val onPrimary = bestOnColor(primary)

        val primaryContainer = mix(surface, primary, if (darkTheme) 0.22f else 0.14f)
        val rawOnPrimaryContainer = pick(merged, "banner_title") ?: onSurface
        val onPrimaryContainer = clampAA(rawOnPrimaryContainer, primaryContainer, minRatio = fgMinRatio, preferLight = darkTheme)

        val rawSecondary = pick(merged, "ui_label", "session_label") ?: mix(primary, onSurface, 0.30f)
        val secondary = clampAgainstAll(
            rawSecondary,
            listOf(surface, surfaceContainer, surfaceContainerHigh),
            minRatio = fgMinRatio,
            preferLight = darkTheme,
        )
        val onSecondary = bestOnColor(secondary)
        val secondaryContainer = mix(surface, secondary, if (darkTheme) 0.20f else 0.12f)
        val onSecondaryContainer = clampAA(onSurface, secondaryContainer, minRatio = fgMinRatio, preferLight = darkTheme)

        val rawTertiary = pick(merged, "shell_dollar", "banner_border") ?: mix(primary, Color(0xFF4DABF7), 0.50f)
        val tertiary = clampAgainstAll(
            rawTertiary,
            listOf(surface, surfaceContainer, surfaceContainerHigh),
            minRatio = fgMinRatio,
            preferLight = darkTheme,
        )
        val onTertiary = bestOnColor(tertiary)
        val tertiaryContainer = mix(surface, tertiary, if (darkTheme) 0.20f else 0.12f)
        val onTertiaryContainer = clampAA(onSurface, tertiaryContainer, minRatio = fgMinRatio, preferLight = darkTheme)

        val rawOutline = pick(merged, "input_rule", "session_border") ?: mix(onSurface, surface, 0.45f)
        val outline = clampAA(rawOutline, worstCaseSurface, minRatio = outlineMinRatio, preferLight = darkTheme)
        val outlineVariant = mix(surface, outline, outlineVariantMix)

        val rawError = pick(merged, "ui_error", "status_bar_critical")
            ?: if (darkTheme) Color(0xFFFF6B6B) else Color(0xFFB91C1C)
        val error = clampAgainstAll(
            rawError,
            listOf(surface, surfaceContainer, surfaceContainerHigh),
            minRatio = fgMinRatio,
            preferLight = darkTheme,
        )
        val onError = bestOnColor(error)
        val errorContainer = mix(surface, error, if (darkTheme) 0.24f else 0.12f)
        val onErrorContainer = clampAA(onSurface, errorContainer, minRatio = fgMinRatio, preferLight = darkTheme)

        val colorScheme = if (darkTheme) {
            darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                surfaceContainerLowest = surfaceContainerLowest,
                surfaceContainerLow = surfaceContainerLow,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceContainerHighest = surfaceContainerHighest,
                outline = outline,
                outlineVariant = outlineVariant,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
            )
        } else {
            lightColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                surfaceContainerLowest = surfaceContainerLowest,
                surfaceContainerLow = surfaceContainerLow,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceContainerHighest = surfaceContainerHighest,
                outline = outline,
                outlineVariant = outlineVariant,
                error = error,
                onError = onError,
                errorContainer = errorContainer,
                onErrorContainer = onErrorContainer,
            )
        }

        val extended = buildExtendedColors(
            merged = merged,
            darkTheme = darkTheme,
            surface = surface,
            surfaceContainerHigh = surfaceContainerHigh,
            onSurface = onSurface,
            onSurfaceVariant = onSurfaceVariant,
            primary = primary,
            fgMinRatio = fgMinRatio,
        )

        val branding = HermesBranding(
            skinName = skin.name.ifBlank { "default" },
            agentName = skin.branding["agent_name"]?.takeIf { it.isNotBlank() } ?: "Hermes",
            responseLabel = skin.branding["response_label"]?.takeIf { it.isNotBlank() }
                ?: skin.branding["agent_name"]?.takeIf { it.isNotBlank() }
                ?: "Hermes",
            promptSymbol = skin.branding["prompt_symbol"]?.takeIf { it.isNotBlank() } ?: "❯",
            toolPrefix = skin.toolPrefix.ifBlank { "┊" },
            welcomeGlyph = skin.branding["welcome"]?.takeIf { it.isNotBlank() } ?: "☤",
        )

        return SkinThemeBundle(
            colorScheme = colorScheme,
            extendedColors = extended,
            branding = branding,
            isDark = darkTheme,
        )
    }

    fun extendedColorsForDynamicScheme(
        scheme: ColorScheme,
        skin: SkinPayload,
        darkTheme: Boolean,
    ): HermesExtendedColors {
        val merged = LinkedHashMap<String, String>(skin.colors)
        if (darkTheme) merged.putAll(skin.darkColors) else merged.putAll(skin.lightColors)
        return buildExtendedColors(
            merged = merged,
            darkTheme = darkTheme,
            surface = scheme.surface,
            surfaceContainerHigh = scheme.surfaceContainerHigh,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant,
            primary = scheme.primary,
        )
    }

    private fun buildExtendedColors(
        merged: Map<String, String>,
        darkTheme: Boolean,
        surface: Color,
        surfaceContainerHigh: Color,
        onSurface: Color,
        onSurfaceVariant: Color,
        primary: Color,
        fgMinRatio: Float = 4.6f,
    ): HermesExtendedColors {
        val rawOk = pick(merged, "ui_ok", "status_bar_good")
            ?: if (darkTheme) Color(0xFF4CAF50) else Color(0xFF15803D)
        val ok = clampAgainstAll(rawOk, listOf(surface, surfaceContainerHigh), fgMinRatio, darkTheme)
        val okContainer = mix(surface, ok, if (darkTheme) 0.20f else 0.12f)
        val onOkContainer = clampAA(onSurface, okContainer, fgMinRatio, darkTheme)

        val rawWarn = pick(merged, "ui_warn", "status_bar_warn")
            ?: if (darkTheme) Color(0xFFFFA726) else Color(0xFFB45309)
        val warn = clampAgainstAll(rawWarn, listOf(surface, surfaceContainerHigh), fgMinRatio, darkTheme)
        val warnContainer = mix(surface, warn, if (darkTheme) 0.22f else 0.14f)
        val onWarnContainer = clampAA(onSurface, warnContainer, fgMinRatio, darkTheme)

        val rawBad = pick(merged, "status_bar_bad")
            ?: if (darkTheme) Color(0xFFFF8C00) else Color(0xFFC2410C)
        val bad = clampAgainstAll(rawBad, listOf(surface, surfaceContainerHigh), fgMinRatio, darkTheme)

        val rawToolAccent = pick(merged, "ui_tool", "ui_accent") ?: primary
        val toolAccent = clampAgainstAll(rawToolAccent, listOf(surface, surfaceContainerHigh), fgMinRatio, darkTheme)

        val rawThinking = pick(merged, "ui_thinking") ?: onSurfaceVariant
        val thinkingText = clampAgainstAll(rawThinking, listOf(surface, surfaceContainerHigh), fgMinRatio, darkTheme)

        // State 3 Full-Screen Voice Stage is ALWAYS dark-first (luminance <= 0.08).
        val rawVoiceBg = pick(merged, "voice_status_bg") ?: DARK_INK
        val voiceStageBg = if (relativeLuminance(rawVoiceBg) <= 0.07f) {
            rawVoiceBg
        } else {
            mix(DARK_INK, rawVoiceBg, 0.18f)
        }.let { candidate ->
            if (relativeLuminance(candidate) <= 0.08f) candidate else DARK_INK
        }
        val voiceStageSurface = mix(voiceStageBg, Color.White, 0.07f)
        val voiceStagePrimary = clampAA(primary, voiceStageBg, minRatio = fgMinRatio, preferLight = true)

        val diffAddedBg = if (darkTheme) Color(0xFF132B1D) else Color(0xFFE6FFEC)
        val diffAddedFg = clampAA(
            if (darkTheme) Color(0xFF7EE787) else Color(0xFF116329),
            diffAddedBg,
            fgMinRatio,
            darkTheme,
        )
        val diffAddedWordBg = if (darkTheme) Color(0xFF1F4B30) else Color(0xFFABF2BC)

        val diffRemovedBg = if (darkTheme) Color(0xFF33171A) else Color(0xFFFFEBE9)
        val diffRemovedFg = clampAA(
            if (darkTheme) Color(0xFFFFA198) else Color(0xFFCF222E),
            diffRemovedBg,
            fgMinRatio,
            darkTheme,
        )
        val diffRemovedWordBg = if (darkTheme) Color(0xFF5A2227) else Color(0xFFFFCECB)

        return HermesExtendedColors(
            ok = ok,
            okContainer = okContainer,
            onOkContainer = onOkContainer,
            warn = warn,
            warnContainer = warnContainer,
            onWarnContainer = onWarnContainer,
            bad = bad,
            toolAccent = toolAccent,
            thinkingText = thinkingText,
            voiceStageBg = voiceStageBg,
            voiceStageSurface = voiceStageSurface,
            voiceStagePrimary = voiceStagePrimary,
            diffAddedBg = diffAddedBg,
            diffAddedFg = diffAddedFg,
            diffAddedWordBg = diffAddedWordBg,
            diffRemovedBg = diffRemovedBg,
            diffRemovedFg = diffRemovedFg,
            diffRemovedWordBg = diffRemovedWordBg,
        )
    }

    private fun matchesSurfacePolarity(color: Color, darkTheme: Boolean): Boolean {
        val lum = relativeLuminance(color)
        return if (darkTheme) lum < 0.25f else lum > 0.65f
    }

    private fun pickWorstCaseBg(candidates: List<Color>, darkTheme: Boolean): Color =
        if (darkTheme) {
            candidates.maxByOrNull(::relativeLuminance) ?: DEFAULT_DARK_BG
        } else {
            candidates.minByOrNull(::relativeLuminance) ?: DEFAULT_LIGHT_BG
        }

    private fun pick(map: Map<String, String>, vararg keys: String): Color? {
        for (key in keys) {
            val parsed = parseHexColor(map[key])
            if (parsed != null) return parsed
        }
        return null
    }

    fun parseHexColor(raw: String?): Color? {
        val cleaned = raw?.trim()?.removePrefix("#") ?: return null
        if (cleaned.length != 6 && cleaned.length != 8) return null
        val value = cleaned.toLongOrNull(16) ?: return null
        return if (cleaned.length == 6) {
            Color(0xFF000000L or value)
        } else {
            Color(value)
        }
    }

    fun mix(a: Color, b: Color, t: Float): Color {
        val f = t.coerceIn(0f, 1f)
        return Color(
            red = a.red + (b.red - a.red) * f,
            green = a.green + (b.green - a.green) * f,
            blue = a.blue + (b.blue - a.blue) * f,
            alpha = a.alpha + (b.alpha - a.alpha) * f,
        )
    }

    fun relativeLuminance(color: Color): Float {
        fun linearize(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * linearize(color.red) +
            0.7152f * linearize(color.green) +
            0.0722f * linearize(color.blue)
    }

    fun contrastRatio(fg: Color, bg: Color): Float {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    fun bestOnColor(bg: Color): Color {
        val darkRatio = contrastRatio(DARK_INK, bg)
        val lightRatio = contrastRatio(LIGHT_INK, bg)
        return if (darkRatio >= lightRatio) DARK_INK else LIGHT_INK
    }

    private fun clampAgainstAll(
        fg: Color,
        backgrounds: List<Color>,
        minRatio: Float,
        preferLight: Boolean,
    ): Color {
        var current = fg
        for (bg in backgrounds) {
            if (contrastRatio(current, bg) < minRatio) {
                current = clampAA(current, bg, minRatio, preferLight)
            }
        }
        // Final check against all backgrounds; if any still falls slightly short, push further along lightness.
        val worstBg = pickWorstCaseBg(backgrounds, preferLight)
        return if (contrastRatio(current, worstBg) < minRatio) {
            clampAA(current, worstBg, minRatio, preferLight)
        } else {
            current
        }
    }

    /**
     * Adjusts HSL lightness of [fg] while preserving hue (and preserving neutral gray for achromatic
     * skins like `mono`/`sisyphus` where saturation < 0.08) until `contrastRatio(fg, bg) >= minRatio`.
     */
    fun clampAA(
        fg: Color,
        bg: Color,
        minRatio: Float = 4.5f,
        preferLight: Boolean = relativeLuminance(bg) < 0.4f,
    ): Color {
        if (contrastRatio(fg, bg) >= minRatio) return fg
        val hsl = rgbToHsl(fg.red, fg.green, fg.blue)
        val hue = hsl[0]
        val sat = if (hsl[1] < 0.08f) 0f else hsl[1]

        // Binary-search lightness toward white (preferLight) or black (!preferLight).
        val targetLight = if (preferLight) 1f else 0f
        var lo = hsl[2]
        var hi = targetLight
        var best = hslToColor(hue, sat, targetLight)

        repeat(24) {
            val mid = (lo + hi) / 2f
            val candidate = hslToColor(hue, sat, mid)
            if (contrastRatio(candidate, bg) >= minRatio) {
                best = candidate
                hi = mid
            } else {
                lo = mid
            }
        }

        if (contrastRatio(best, bg) >= minRatio) return best

        // Fallback to pure opposite polarity ink if hue-preserving search cannot reach ratio.
        return bestOnColor(bg)
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin
        val l = (cMax + cMin) / 2f
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
        val h = when {
            delta == 0f -> 0f
            cMax == r -> 60f * (((g - b) / delta) % 6f)
            cMax == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    private fun hslToColor(h: Float, s: Float, l: Float): Color {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
}
