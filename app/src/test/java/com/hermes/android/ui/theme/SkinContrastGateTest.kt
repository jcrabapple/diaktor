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
    fun allBuiltinSkinsMeetWcagContrastInDarkAndLightPolarity() {
        assertTrue("Expected at least 16 built-in skins including Nous v1.0 and 4 high-contrast themes", BuiltinSkins.all.size >= 16)
        assertTrue("Nous (v1.0) should be included as the default Hermes Desktop theme", BuiltinSkins.all.any { it.name == "nous" })
        assertTrue("Tokyo Night should be included as a regular theme choice", BuiltinSkins.all.any { it.name == "tokyo-night" })
        assertTrue("Catppuccin should be included as a regular theme choice", BuiltinSkins.all.any { it.name == "catppuccin" })
        val highContrastSkins = BuiltinSkins.all.filter { BuiltinSkins.isHighContrast(it.name) }
        assertTrue("Expected 4 high-contrast skins", highContrastSkins.size == 4)

        for (skin in BuiltinSkins.all) {
            val isHc = BuiltinSkins.isHighContrast(skin.name)
            val minFg = if (isHc) 7.0f else 4.5f
            val minOutline = if (isHc) 4.5f else 3.0f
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

                // Core text & container pairs (>= 4.5:1 standard, >= 7.0:1 high-contrast; primary body text >= 7.0:1)
                assertRatio("onBackground/background", cs.onBackground, cs.background, 7.0f)
                assertRatio("onSurface/surface", cs.onSurface, cs.surface, 7.0f)
                assertRatio("onSurfaceVariant/surface", cs.onSurfaceVariant, cs.surface, minFg)
                assertRatio("onSurfaceVariant/surfaceContainerHigh", cs.onSurfaceVariant, cs.surfaceContainerHigh, minFg)

                assertRatio("primary/surface", cs.primary, cs.surface, minFg)
                assertRatio("primary/surfaceContainerHigh", cs.primary, cs.surfaceContainerHigh, minFg)
                assertRatio("onPrimary/primary", cs.onPrimary, cs.primary, 4.5f)
                assertRatio("onPrimaryContainer/primaryContainer", cs.onPrimaryContainer, cs.primaryContainer, minFg)

                assertRatio("secondary/surface", cs.secondary, cs.surface, minFg)
                assertRatio("onSecondary/secondary", cs.onSecondary, cs.secondary, 4.5f)
                assertRatio("onSecondaryContainer/secondaryContainer", cs.onSecondaryContainer, cs.secondaryContainer, minFg)

                assertRatio("tertiary/surface", cs.tertiary, cs.surface, minFg)
                assertRatio("onTertiary/tertiary", cs.onTertiary, cs.tertiary, 4.5f)
                assertRatio("onTertiaryContainer/tertiaryContainer", cs.onTertiaryContainer, cs.tertiaryContainer, minFg)

                assertRatio("error/surface", cs.error, cs.surface, minFg)
                assertRatio("error/surfaceContainerHigh", cs.error, cs.surfaceContainerHigh, minFg)
                assertRatio("onError/error", cs.onError, cs.error, 4.5f)
                assertRatio("onErrorContainer/errorContainer", cs.onErrorContainer, cs.errorContainer, minFg)

                assertRatio("outline/surfaceContainerHigh", cs.outline, cs.surfaceContainerHigh, minOutline)

                // Extended semantic roles (>= 4.5:1 standard, >= 7.0:1 high-contrast)
                assertRatio("ok/surface", ext.ok, cs.surface, minFg)
                assertRatio("onOkContainer/okContainer", ext.onOkContainer, ext.okContainer, minFg)
                assertRatio("warn/surfaceContainerHigh", ext.warn, cs.surfaceContainerHigh, minFg)
                assertRatio("onWarnContainer/warnContainer", ext.onWarnContainer, ext.warnContainer, minFg)
                assertRatio("toolAccent/surface", ext.toolAccent, cs.surface, minFg)
                assertRatio("diffAddedFg/diffAddedBg", ext.diffAddedFg, ext.diffAddedBg, minFg)
                assertRatio("diffRemovedFg/diffRemovedBg", ext.diffRemovedFg, ext.diffRemovedBg, minFg)

                // Voice Stage MUST always remain dark-first (luminance <= 0.08) regardless of polarity
                val voiceLum = SkinToColorScheme.relativeLuminance(ext.voiceStageBg)
                assertTrue(
                    "Skin '${skin.name}' ($mode) voiceStageBg must stay dark-first (lum=$voiceLum > 0.08)",
                    voiceLum <= 0.08f,
                )
                assertRatio("voiceStagePrimary/voiceStageBg", ext.voiceStagePrimary, ext.voiceStageBg, minFg)

                if (dark) {
                    val oled = SkinToColorScheme.applyPureBlackOled(bundle)
                    val ocs = oled.colorScheme
                    assertRatio("OLED onBackground/background", ocs.onBackground, ocs.background, 7.0f)
                    assertRatio("OLED onSurfaceVariant/surfaceContainerHigh", ocs.onSurfaceVariant, ocs.surfaceContainerHigh, minFg)
                    assertRatio("OLED primary/surface", ocs.primary, ocs.surface, minFg)
                    assertRatio("OLED error/surface", ocs.error, ocs.surface, minFg)
                }
            }
        }
    }

    @Test
    fun customThemeFixAllRemediatesFailingPaletteToWcagAaAndConvertsToSkin() {
        val lowContrast = CustomThemePalette(
            background = "#10141A",
            surface = "#1A2029",
            text = "#333A45",
            secondary = "#2B313B",
            heading = "#3B424D",
            bold = "#333A45",
            link = "#254070",
            inlineCode = "#5A4B20",
            accent = "#253D73",
            error = "#6A2525",
        )
        assertTrue(
            "Low-contrast fixture must initially fail AA",
            CustomThemeContrastEngine.failingPairs(lowContrast).isNotEmpty(),
        )

        val fixed = CustomThemeContrastEngine.fixAll(lowContrast)
        assertTrue(
            "Fix all must resolve every pair to >= 4.5:1 AA",
            CustomThemeContrastEngine.failingPairs(fixed).isEmpty(),
        )
        val worst = CustomThemeContrastEngine.worstPair(fixed)
        assertTrue("Worst pair must be >= 4.5:1 (got ${worst?.ratio})", (worst?.ratio ?: 0f) >= 4.5f)

        val theme = CustomTheme(id = "custom:test-fixed", name = "Test Fixed", palette = fixed)
        val bundle = SkinToColorScheme.convert(theme.toSkinPayload(), darkTheme = true)
        val cs = bundle.colorScheme
        assertTrue(SkinToColorScheme.contrastRatio(cs.onBackground, cs.background) >= 4.5f)
        assertTrue(SkinToColorScheme.contrastRatio(cs.primary, cs.surface) >= 4.5f)
    }
}
