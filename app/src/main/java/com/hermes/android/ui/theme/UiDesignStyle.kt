package com.hermes.android.ui.theme

import android.os.Build

/**
 * Adaptive UI design language inspired by Material 3 Expressive and Samsung One UI.
 *
 * - [AUTO]: selects [ONE_UI] on Samsung devices and [EXPRESSIVE] on Pixel / other Android devices.
 * - [EXPRESSIVE]: 24dp outer rounded groups with 2dp tonal gaps and Material 3 switches.
 * - [ONE_UI]: unified 24dp tonal cards with inset hairline dividers and spring One UI switches.
 */
enum class UiDesignStyle(val label: String, val subtitle: String) {
    AUTO("Auto", "One UI on Samsung, Material Expressive elsewhere"),
    EXPRESSIVE("Expressive", "24dp rounded groups with 2dp tonal gaps"),
    ONE_UI("One UI", "Unified tonal cards, inset dividers & spring switches"),
    ;

    fun resolve(manufacturer: String = Build.MANUFACTURER.orEmpty()): UiDesignStyle = when (this) {
        AUTO -> if (manufacturer.equals("samsung", ignoreCase = true)) ONE_UI else EXPRESSIVE
        EXPRESSIVE -> EXPRESSIVE
        ONE_UI -> ONE_UI
    }
}
