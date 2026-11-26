package com.hermes.android.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 WCAG 2.2 AA Contrast Gate (`docs/DESIGN.md` §11.5):
 * Verifies all 9 built-in Hermes skins (`default`, `ares`, `mono`, `slate`, `daylight`,
 * `warm-lightmode`, `poseidon`, `sisyphus`, `charizard`) in BOTH Dark and Light polarity.
 */
class SkinContrastGateTest {

    @Test
    fun allNineBuiltinSkinsMeetWcagAaContrastInDarkAndLightPolarity() {
        assertTrue("Expected at least 11 built-in skins including Tokyo Night and Catppuccin", BuiltinSkins.all.size >= 11)
        assertTrue("Tokyo Night must be the default first skin", BuiltinSkins.all.first().name == "tokyo-night")
        assertTrue("Catppuccin must be the secondary skin option", BuiltinSkins.all[1].name == "catppuccin")

        for (skin in BuiltinSkins.all) {
            for (dark in listOf(true, false)) {
                val mode = if (dark) "DARK" else "LIGHT"
                val bundle = SkinToColorScheme.convert(skin, darkTheme = dark)
                val cs = bundle.colorScheme
                val ext = bundle.extendedColors

                fun assertRatio(label: String, fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color, min: Float) {
                    val ratio = SkinToColorScheme.contrastRatio(fg, bg)
                    assertTrue(
                        "Skin '${skin.name}' ($mode) failed contrast for $label: ratio=$ratio < $min",
                        ratio >= min,
                    )
                }

                // Core text & container pairs (>= 4.5:1; primary body text >= 7.0:1)
                assertRatio("onBackground/background", cs.onBackground, cs.background, 7.0f)
                assertRatio("onSurface/surface", cs.onSurface, cs.surface, 7.0f)
                assertRatio("onSurfaceVariant/surface", cs.onSurfaceVariant, cs.surface, 4.5f)
                assertRatio("onSurfaceVariant/surfaceContainerHigh", cs.onSurfaceVariant, cs.surfaceContainerHigh, 4.5f)

                assertRatio("primary/surface", cs.primary, cs.surface, 4.5f)
                assertRatio("primary/surfaceContainerHigh", cs.primary, cs.surfaceContainerHigh, 4.5f)
                assertRatio("onPrimary/primary", cs.onPrimary, cs.primary, 4.5f)
                assertRatio("onPrimaryContainer/primaryContainer", cs.onPrimaryContainer, cs.primaryContainer, 4.5f)

                assertRatio("secondary/surface", cs.secondary, cs.surface, 4.5f)
                assertRatio("onSecondary/secondary", cs.onSecondary, cs.secondary, 4.5f)
                assertRatio("onSecondaryContainer/secondaryContainer", cs.onSecondaryContainer, cs.secondaryContainer, 4.5f)

                assertRatio("tertiary/surface", cs.tertiary, cs.surface, 4.5f)
                assertRatio("onTertiary/tertiary", cs.onTertiary, cs.tertiary, 4.5f)
                assertRatio("onTertiaryContainer/tertiaryContainer", cs.onTertiaryContainer, cs.tertiaryContainer, 4.5f)

                assertRatio("error/surface", cs.error, cs.surface, 4.5f)
                assertRatio("error/surfaceContainerHigh", cs.error, cs.surfaceContainerHigh, 4.5f)
                assertRatio("onError/error", cs.onError, cs.error, 4.5f)
                assertRatio("onErrorContainer/errorContainer", cs.onErrorContainer, cs.errorContainer, 4.5f)

                assertRatio("outline/surfaceContainerHigh", cs.outline, cs.surfaceContainerHigh, 3.0f)

                // Extended semantic roles
                assertRatio("ok/surface", ext.ok, cs.surface, 4.5f)
                assertRatio("onOkContainer/okContainer", ext.onOkContainer, ext.okContainer, 4.5f)
                assertRatio("warn/surfaceContainerHigh", ext.warn, cs.surfaceContainerHigh, 4.5f)
                assertRatio("onWarnContainer/warnContainer", ext.onWarnContainer, ext.warnContainer, 4.5f)
                assertRatio("toolAccent/surface", ext.toolAccent, cs.surface, 4.5f)
                assertRatio("diffAddedFg/diffAddedBg", ext.diffAddedFg, ext.diffAddedBg, 4.5f)
                assertRatio("diffRemovedFg/diffRemovedBg", ext.diffRemovedFg, ext.diffRemovedBg, 4.5f)

                // Voice Stage MUST always remain dark-first (luminance <= 0.08) regardless of polarity
                val voiceLum = SkinToColorScheme.relativeLuminance(ext.voiceStageBg)
                assertTrue(
                    "Skin '${skin.name}' ($mode) voiceStageBg must stay dark-first (lum=$voiceLum > 0.08)",
                    voiceLum <= 0.08f,
                )
                assertRatio("voiceStagePrimary/voiceStageBg", ext.voiceStagePrimary, ext.voiceStageBg, 4.5f)
            }
        }
    }
}
