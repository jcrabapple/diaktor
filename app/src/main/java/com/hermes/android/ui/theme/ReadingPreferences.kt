package com.hermes.android.ui.theme

import androidx.compose.ui.text.font.FontFamily
import kotlinx.serialization.Serializable

enum class ReadingBodyFont(val label: String) {
    SYSTEM_SANS("System Sans"),
    SERIF("Serif");

    fun toFontFamily(): FontFamily = when (this) {
        SYSTEM_SANS -> HermesSans
        SERIF -> FontFamily.Serif
    }
}

enum class ReadingWidthMode(val label: String, val baseMaxDp: Int?) {
    FULL("Full", null),
    CH_65("65ch", 560),
    CH_75("75ch", 650),
}

/**
 * User-tunable reading ergonomics for Markdown chat prose and code blocks.
 * Inspired by Readmorph's typography/reading controls, implemented natively for Compose.
 */
@Serializable
data class ReadingPreferences(
    val bodyFont: ReadingBodyFont = ReadingBodyFont.SYSTEM_SANS,
    val textScale: Float = 1.0f,
    val lineHeightMultiplier: Float = 1.50f,
    val paragraphGapDp: Int = 8,
    val wideTextSpacing: Boolean = false,
    val codeTextScale: Float = 1.0f,
    val codeLigatures: Boolean = true,
    val wrapCodeLines: Boolean = false,
    val readingWidth: ReadingWidthMode = ReadingWidthMode.FULL,
    val headingNavigation: Boolean = true,
    val paragraphFocus: Boolean = false,
    val readingRuler: Boolean = false,
    val readingRulerPosition: Float = 0.50f,
    val tablePinnedFirstColumn: Boolean = true,
    val tableStripedRows: Boolean = true,
    val tableRowLines: Boolean = true,
    val announceCompletionOnly: Boolean = false,
) {
    fun normalized(): ReadingPreferences = copy(
        textScale = textScale.coerceIn(0.85f, 1.50f),
        lineHeightMultiplier = lineHeightMultiplier.coerceIn(1.25f, 2.00f),
        paragraphGapDp = paragraphGapDp.coerceIn(6, 20),
        codeTextScale = codeTextScale.coerceIn(0.80f, 1.25f),
        readingRulerPosition = readingRulerPosition.coerceIn(0.05f, 0.95f),
    )

    val isDefault: Boolean
        get() = normalized() == ReadingPreferences()

    companion object {
        val DEFAULT = ReadingPreferences()
    }
}
