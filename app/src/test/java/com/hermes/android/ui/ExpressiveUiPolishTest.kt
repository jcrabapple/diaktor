package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.dp
import com.hermes.android.security.EncryptedBackupCodec
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.controlplane.SettingsCategory
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import com.hermes.android.ui.theme.UiDesignStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExpressiveUiPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun uiDesignStyleAutoResolvesOneUiOnSamsungAndExpressiveElsewhere() {
        assertEquals(UiDesignStyle.ONE_UI, UiDesignStyle.AUTO.resolve("samsung"))
        assertEquals(UiDesignStyle.ONE_UI, UiDesignStyle.AUTO.resolve("Samsung"))
        assertEquals(UiDesignStyle.EXPRESSIVE, UiDesignStyle.AUTO.resolve("Google"))
        assertEquals(UiDesignStyle.EXPRESSIVE, UiDesignStyle.EXPRESSIVE.resolve("samsung"))
        assertEquals(UiDesignStyle.ONE_UI, UiDesignStyle.ONE_UI.resolve("Google"))
    }

    @Test
    fun appearanceSettingsShowsAllThemesEquallyWithoutDefaultSecondarySplitAndSwitchesUiStyle() {
        var selectedSkin by mutableStateOf(BuiltinSkins.tokyoNight)
        var selectedStyle by mutableStateOf(UiDesignStyle.EXPRESSIVE)
        var hapticsEnabled by mutableStateOf(true)

        composeRule.setContent {
            HermesTheme(
                skin = selectedSkin,
                polarity = ThemePolarity.DARK,
                uiDesignStyle = selectedStyle,
                hapticsEnabled = hapticsEnabled,
                reducedMotionOverride = true,
            ) {
                Box(modifier = Modifier.width(390.dp).height(820.dp)) {
                    SearchableSettingsScreen(
                        themeSource = ThemeSource.SYNC_WITH_SERVER,
                        themePolarity = ThemePolarity.DARK,
                        activeSkin = selectedSkin,
                        pushEndpoint = "",
                        pushStatusMessage = null,
                        onSelectThemeSource = {},
                        onSelectThemePolarity = {},
                        onSelectPreviewSkin = { selectedSkin = it },
                        uiDesignStyle = selectedStyle,
                        hapticsEnabled = hapticsEnabled,
                        onSelectUiDesignStyle = { selectedStyle = it },
                        onToggleHapticsEnabled = { hapticsEnabled = it },
                        onRegisterPushEndpoint = {},
                        onRequestUnifiedPushDistributor = {},
                        onOpenDestination = {},
                        onOpenPairing = {},
                        onBack = {},
                        initialCategory = SettingsCategory.APPEARANCE,
                    )
                }
            }
        }

        // Tokyo Night, Catppuccin, and all 4 new high-contrast themes are regular equal choices.
        composeRule.onNodeWithTag("settings_skin_tokyo-night").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_skin_catppuccin").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_skin_hc-obsidian").assertIsDisplayed().performClick()
        assertEquals("hc-obsidian", selectedSkin.name)

        // No legacy "Secondary" subtitle badge exists anymore.
        composeRule.onNodeWithText("Secondary").assertDoesNotExist()

        // Switch UI style to One UI and toggle Tactile Haptics.
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_haptics_toggle"))
        composeRule.onNodeWithTag("settings_ui_style_ONE_UI").performClick()
        assertEquals(UiDesignStyle.ONE_UI, selectedStyle)

        composeRule.onNodeWithTag("settings_haptics_toggle").performClick()
        assertFalse(hapticsEnabled)
    }

    @Test
    fun encryptedBackupPreservesUiDesignStyleAndHaptics() {
        val original = EncryptedBackupCodec.DiaktorBackupPayload(
            settings = EncryptedBackupCodec.BackupSettingsSnapshot(
                uiDesignStyle = UiDesignStyle.ONE_UI.name,
                hapticsEnabled = false,
            ),
        )
        val bytes = EncryptedBackupCodec.encrypt(original, "expressive-pass-123")
        val decoded = EncryptedBackupCodec.decrypt(bytes, "expressive-pass-123").getOrThrow()
        assertEquals(UiDesignStyle.ONE_UI.name, decoded.settings.uiDesignStyle)
        assertFalse(decoded.settings.hapticsEnabled)

        val diff = EncryptedBackupCodec.computeDiff(
            incoming = decoded,
            existingServerIds = emptySet(),
            currentSettings = EncryptedBackupCodec.BackupSettingsSnapshot(),
        )
        assertTrue(diff.changedSettings.any { it.contains("UI Style") })
        assertTrue(diff.changedSettings.any { it.contains("Haptics") })
    }
}
