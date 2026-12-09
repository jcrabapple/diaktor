package com.hermes.android.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.hermes.android.protocol.model.SkinPayload
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

enum class CustomColorRole(val label: String) {
    BACKGROUND("Background"),
    SURFACE("Surface"),
    TEXT("Text"),
    SECONDARY("Secondary"),
    HEADING("Heading"),
    BOLD("Bold"),
    LINK("Link"),
    INLINE_CODE("Inline code"),
    ACCENT("Accent"),
    ERROR("Error"),
}

@Serializable
data class CustomThemePalette(
    val background: String = "#0D1117",
    val surface: String = "#161B22",
    val text: String = "#E6EDF3",
    val secondary: String = "#8B949E",
    val heading: String = "#F0F6FC",
    val bold: String = "#E6EDF3",
    val link: String = "#58A6FF",
    val inlineCode: String = "#F2CC60",
    val accent: String = "#4A84FE",
    val error: String = "#F85149",
) {
    fun hexFor(role: CustomColorRole): String = when (role) {
        CustomColorRole.BACKGROUND -> background
        CustomColorRole.SURFACE -> surface
        CustomColorRole.TEXT -> text
        CustomColorRole.SECONDARY -> secondary
        CustomColorRole.HEADING -> heading
        CustomColorRole.BOLD -> bold
        CustomColorRole.LINK -> link
        CustomColorRole.INLINE_CODE -> inlineCode
        CustomColorRole.ACCENT -> accent
        CustomColorRole.ERROR -> error
    }

    fun withRole(role: CustomColorRole, hex: String): CustomThemePalette = when (role) {
        CustomColorRole.BACKGROUND -> copy(background = hex)
        CustomColorRole.SURFACE -> copy(surface = hex)
        CustomColorRole.TEXT -> copy(text = hex)
        CustomColorRole.SECONDARY -> copy(secondary = hex)
        CustomColorRole.HEADING -> copy(heading = hex)
        CustomColorRole.BOLD -> copy(bold = hex)
        CustomColorRole.LINK -> copy(link = hex)
        CustomColorRole.INLINE_CODE -> copy(inlineCode = hex)
        CustomColorRole.ACCENT -> copy(accent = hex)
        CustomColorRole.ERROR -> copy(error = hex)
    }

    companion object {
        val DEFAULT_DARK = CustomThemePalette()
        val CALM_DARK = CustomThemePalette(
            background = "#12151A",
            surface = "#191D24",
            text = "#E4E8EE",
            secondary = "#9AA4B2",
            heading = "#E4E8EE",
            bold = "#E4E8EE",
            link = "#6CB6FF",
            inlineCode = "#F2CC60",
            accent = "#6CB6FF",
            error = "#F47067",
        )
    }
}

@Serializable
data class CustomTheme(
    val id: String,
    val name: String,
    val palette: CustomThemePalette = CustomThemePalette.DEFAULT_DARK,
) {
    fun toSkinPayload(): SkinPayload {
        val bg = CustomThemeContrastEngine.normalizeHex(palette.background, "#0D1117")
        val surf = CustomThemeContrastEngine.normalizeHex(palette.surface, "#161B22")
        val txt = CustomThemeContrastEngine.normalizeHex(palette.text, "#E6EDF3")
        val sec = CustomThemeContrastEngine.normalizeHex(palette.secondary, "#8B949E")
        val head = CustomThemeContrastEngine.normalizeHex(palette.heading, "#F0F6FC")
        val lnk = CustomThemeContrastEngine.normalizeHex(palette.link, "#58A6FF")
        val acc = CustomThemeContrastEngine.normalizeHex(palette.accent, "#4A84FE")
        val err = CustomThemeContrastEngine.normalizeHex(palette.error, "#F85149")
        val code = CustomThemeContrastEngine.normalizeHex(palette.inlineCode, "#F2CC60")
        val map = mapOf(
            "background" to bg,
            "banner_border" to sec,
            "banner_title" to head,
            "banner_accent" to acc,
            "banner_dim" to sec,
            "banner_text" to txt,
            "ui_text" to txt,
            "ui_accent" to acc,
            "ui_label" to lnk,
            "ui_ok" to "#3FB950",
            "ui_error" to err,
            "ui_warn" to code,
            "prompt" to txt,
            "input_rule" to sec,
            "response_border" to acc,
            "status_bar_bg" to surf,
            "status_bar_text" to txt,
            "status_bar_strong" to acc,
            "status_bar_dim" to sec,
            "status_bar_good" to "#3FB950",
            "status_bar_warn" to code,
            "status_bar_bad" to err,
            "status_bar_critical" to err,
            "session_label" to lnk,
            "session_border" to sec,
            "completion_menu_bg" to surf,
            "completion_menu_current_bg" to surf,
            "selection_bg" to surf,
            "shell_dollar" to lnk,
            "voice_status_bg" to bg,
        )
        return SkinPayload(
            name = id,
            description = "Custom theme — $name",
            colors = map,
            lightColors = map,
            branding = mapOf(
                "agent_name" to "Hermes",
                "welcome" to "☤",
                "goodbye" to "Goodbye! ☤",
                "prompt_symbol" to "❯",
                "response_label" to "Hermes",
            ),
            toolPrefix = "┊",
        )
    }
}

data class ContrastPairAudit(
    val fgRole: CustomColorRole,
    val bgRole: CustomColorRole,
    val ratio: Float,
) {
    val passesAa: Boolean get() = ratio >= 4.5f
    val level: String
        get() = when {
            ratio >= 7.0f -> "AAA"
            ratio >= 4.5f -> "AA"
            else -> "Below AA"
        }
}

object CustomThemeContrastEngine {
    private val HEX_RE = Regex("^#?([0-9a-fA-F]{6})$")

    fun parseHexColor(raw: String): Color? {
        val m = HEX_RE.matchEntire(raw.trim()) ?: return null
        val rgb = m.groupValues[1].toIntOrNull(16) ?: return null
        return Color(0xFF000000.toInt() or rgb)
    }

    fun normalizeHex(raw: String, fallback: String): String {
        val parsed = parseHexColor(raw) ?: return fallback
        return toHex(parsed)
    }

    fun toHex(color: Color): String {
        val argb = color.toArgb() and 0xFFFFFF
        return String.format(java.util.Locale.US, "#%06X", argb)
    }

    fun audit(palette: CustomThemePalette): List<ContrastPairAudit> {
        val bg = parseHexColor(palette.background) ?: return emptyList()
        val surf = parseHexColor(palette.surface) ?: return emptyList()
        val pairs = listOf(
            CustomColorRole.TEXT to CustomColorRole.BACKGROUND,
            CustomColorRole.TEXT to CustomColorRole.SURFACE,
            CustomColorRole.SECONDARY to CustomColorRole.BACKGROUND,
            CustomColorRole.SECONDARY to CustomColorRole.SURFACE,
            CustomColorRole.HEADING to CustomColorRole.BACKGROUND,
            CustomColorRole.BOLD to CustomColorRole.BACKGROUND,
            CustomColorRole.LINK to CustomColorRole.BACKGROUND,
            CustomColorRole.LINK to CustomColorRole.SURFACE,
            CustomColorRole.INLINE_CODE to CustomColorRole.SURFACE,
            CustomColorRole.ACCENT to CustomColorRole.BACKGROUND,
            CustomColorRole.ERROR to CustomColorRole.BACKGROUND,
        )
        return pairs.mapNotNull { (fgRole, bgRole) ->
            val fg = parseHexColor(palette.hexFor(fgRole)) ?: return@mapNotNull null
            val targetBg = if (bgRole == CustomColorRole.SURFACE) surf else bg
            ContrastPairAudit(
                fgRole = fgRole,
                bgRole = bgRole,
                ratio = SkinToColorScheme.contrastRatio(fg, targetBg),
            )
        }
    }

    fun worstPair(palette: CustomThemePalette): ContrastPairAudit? =
        audit(palette).minByOrNull { it.ratio }

    fun failingPairs(palette: CustomThemePalette, targetRatio: Float = 4.5f): List<ContrastPairAudit> =
        audit(palette).filter { it.ratio < targetRatio }

    /**
     * Nudges only failing foreground ink roles toward white (on dark backgrounds) or black
     * (on light backgrounds) until every audited pair reaches [targetRatio].
     */
    fun fixAll(palette: CustomThemePalette, targetRatio: Float = 4.5f): CustomThemePalette {
        val bg = parseHexColor(palette.background) ?: return palette
        val surf = parseHexColor(palette.surface) ?: return palette
        val roleBackgrounds = mapOf(
            CustomColorRole.TEXT to listOf(bg, surf),
            CustomColorRole.SECONDARY to listOf(bg, surf),
            CustomColorRole.HEADING to listOf(bg),
            CustomColorRole.BOLD to listOf(bg),
            CustomColorRole.LINK to listOf(bg, surf),
            CustomColorRole.INLINE_CODE to listOf(surf),
            CustomColorRole.ACCENT to listOf(bg),
            CustomColorRole.ERROR to listOf(bg),
        )
        var next = palette
        for ((role, bgs) in roleBackgrounds) {
            val fg = parseHexColor(next.hexFor(role)) ?: continue
            val alreadyPasses = bgs.all { SkinToColorScheme.contrastRatio(fg, it) >= targetRatio }
            if (!alreadyPasses) {
                val fixed = nudgeInkToPass(fg, bgs, targetRatio)
                next = next.withRole(role, toHex(fixed))
            }
        }
        return next
    }

    private fun nudgeInkToPass(fg: Color, backgrounds: List<Color>, targetRatio: Float): Color {
        val avgLum = backgrounds.map { SkinToColorScheme.relativeLuminance(it) }.average().toFloat()
        val primaryTarget = if (avgLum < 0.35f) Color.White else Color.Black
        val alternateTarget = if (primaryTarget == Color.White) Color.Black else Color.White

        fun searchToward(target: Color): Color? {
            if (backgrounds.all { SkinToColorScheme.contrastRatio(target, it) >= targetRatio }) {
                var lo = 0f
                var hi = 1f
                repeat(18) {
                    val mid = (lo + hi) * 0.5f
                    val candidate = lerp(fg, target, mid)
                    if (backgrounds.all { SkinToColorScheme.contrastRatio(candidate, it) >= targetRatio }) {
                        hi = mid
                    } else {
                        lo = mid
                    }
                }
                return lerp(fg, target, hi)
            }
            return null
        }

        return searchToward(primaryTarget)
            ?: searchToward(alternateTarget)
            ?: primaryTarget
    }
}
