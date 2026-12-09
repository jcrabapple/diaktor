package com.hermes.android.ui.theme

import com.hermes.android.protocol.model.SkinPayload

/**
 * Built-in Diaktor & Hermes skins, including standard palettes and high-contrast (WCAG AAA) themes.
 * Used for default appearance, the Settings theme picker, and the contrast verification gate.
 */
object BuiltinSkins {
    private val hermesBranding = mapOf(
        "agent_name" to "Hermes",
        "welcome" to "☤",
        "goodbye" to "Goodbye! ☤",
        "prompt_symbol" to "❯",
        "response_label" to "Hermes",
        "help_header" to "(^_^)? Available Commands",
    )

    val nous = SkinPayload(
        name = "nous",
        description = "Nous (v1.0) — Hermes Desktop dark obsidian & Nous blue",
        colors = mapOf(
            "background" to "#0D1117",
            "banner_border" to "#30363D", "banner_title" to "#E6EDF3", "banner_accent" to "#4A84FE",
            "banner_dim" to "#7D8590", "banner_text" to "#E6EDF3", "ui_text" to "#E6EDF3",
            "ui_accent" to "#4A84FE", "ui_label" to "#79C0FF", "ui_ok" to "#3FB950",
            "ui_error" to "#F85149", "ui_warn" to "#D29922",
            "prompt" to "#E6EDF3", "input_rule" to "#30363D", "response_border" to "#4A84FE",
            "status_bar_bg" to "#010409", "status_bar_text" to "#E6EDF3",
            "status_bar_strong" to "#4A84FE", "status_bar_dim" to "#7D8590",
            "status_bar_good" to "#3FB950", "status_bar_warn" to "#D29922", "status_bar_bad" to "#FF8C42",
            "status_bar_critical" to "#F85149", "session_label" to "#79C0FF",
            "session_border" to "#30363D", "completion_menu_bg" to "#161B22",
            "completion_menu_current_bg" to "#1D2E4F", "selection_bg" to "#17243A",
            "shell_dollar" to "#BC8CFF", "voice_status_bg" to "#010409",
        ),
        lightColors = mapOf(
            "background" to "#FFFFFF",
            "banner_border" to "#D0D7DE", "banner_title" to "#1F2328", "banner_accent" to "#0053FD",
            "banner_dim" to "#656D76", "banner_text" to "#1F2328", "ui_text" to "#1F2328",
            "ui_accent" to "#0053FD", "ui_label" to "#0969DA", "ui_ok" to "#1A7F37",
            "ui_error" to "#CF222E", "ui_warn" to "#9A6700",
            "prompt" to "#1F2328", "input_rule" to "#D0D7DE", "response_border" to "#0053FD",
            "status_bar_bg" to "#F6F8FA", "status_bar_text" to "#1F2328",
            "status_bar_strong" to "#0053FD", "status_bar_dim" to "#656D76",
            "status_bar_good" to "#1A7F37", "status_bar_warn" to "#9A6700", "status_bar_bad" to "#BC4C00",
            "status_bar_critical" to "#CF222E", "session_label" to "#0969DA",
            "session_border" to "#D0D7DE", "completion_menu_bg" to "#F6F8FA",
            "completion_menu_current_bg" to "#E3EDFF", "selection_bg" to "#DAE7FD",
            "shell_dollar" to "#8250DF", "voice_status_bg" to "#010409",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val tokyoNight = SkinPayload(
        name = "tokyo-night",
        description = "Tokyo Night — deep storm indigo, electric blue, and soft violet",
        colors = mapOf(
            "banner_border" to "#3B4261", "banner_title" to "#BB9AF7", "banner_accent" to "#7AA2F7",
            "banner_dim" to "#565F89", "banner_text" to "#C0CAF5", "ui_accent" to "#7AA2F7",
            "ui_label" to "#BB9AF7", "ui_ok" to "#9ECE6A", "ui_error" to "#F7768E", "ui_warn" to "#E0AF68",
            "prompt" to "#C0CAF5", "input_rule" to "#3B4261", "response_border" to "#7AA2F7",
            "status_bar_bg" to "#1A1B26", "status_bar_text" to "#A9B1D6",
            "status_bar_strong" to "#7AA2F7", "status_bar_dim" to "#565F89",
            "status_bar_good" to "#9ECE6A", "status_bar_warn" to "#E0AF68", "status_bar_bad" to "#FF9E64",
            "status_bar_critical" to "#F7768E", "session_label" to "#BB9AF7",
            "session_border" to "#414868", "completion_menu_bg" to "#1A1B26",
            "completion_menu_current_bg" to "#24283B", "selection_bg" to "#283457",
            "shell_dollar" to "#7DCFFF", "voice_status_bg" to "#16161E",
        ),
        lightColors = mapOf(
            "banner_title" to "#7847BD", "banner_accent" to "#2E7DE9", "banner_dim" to "#6172B0",
            "banner_text" to "#3760BF", "ui_accent" to "#2E7DE9", "ui_label" to "#7847BD",
            "ui_ok" to "#387068", "ui_error" to "#C64343", "ui_warn" to "#8C6C3E", "prompt" to "#3760BF",
            "response_border" to "#2E7DE9", "session_label" to "#7847BD", "status_bar_text" to "#3760BF",
            "status_bar_strong" to "#2E7DE9", "status_bar_dim" to "#6172B0",
            "status_bar_good" to "#387068", "status_bar_warn" to "#8C6C3E", "status_bar_bad" to "#B15C00",
            "status_bar_critical" to "#C64343", "shell_dollar" to "#007197",
            "completion_menu_bg" to "#E1E2E7", "completion_menu_current_bg" to "#D5D6DB",
            "selection_bg" to "#C4C8DA", "status_bar_bg" to "#E1E2E7", "voice_status_bg" to "#E1E2E7",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val catppuccin = SkinPayload(
        name = "catppuccin",
        description = "Catppuccin Mocha — cozy pastel mauve, sapphire, and deep crust",
        colors = mapOf(
            "banner_border" to "#45475A", "banner_title" to "#89B4FA", "banner_accent" to "#CBA6F7",
            "banner_dim" to "#6C7086", "banner_text" to "#CDD6F4", "ui_accent" to "#CBA6F7",
            "ui_label" to "#89B4FA", "ui_ok" to "#A6E3A1", "ui_error" to "#F38BA8", "ui_warn" to "#F9E2AF",
            "prompt" to "#CDD6F4", "input_rule" to "#45475A", "response_border" to "#CBA6F7",
            "status_bar_bg" to "#1E1E2E", "status_bar_text" to "#BAC2DE",
            "status_bar_strong" to "#CBA6F7", "status_bar_dim" to "#6C7086",
            "status_bar_good" to "#A6E3A1", "status_bar_warn" to "#F9E2AF", "status_bar_bad" to "#FAB387",
            "status_bar_critical" to "#F38BA8", "session_label" to "#89B4FA",
            "session_border" to "#585B70", "completion_menu_bg" to "#1E1E2E",
            "completion_menu_current_bg" to "#313244", "selection_bg" to "#45475A",
            "shell_dollar" to "#94E2D5", "voice_status_bg" to "#181825",
        ),
        lightColors = mapOf(
            "banner_title" to "#1E66F5", "banner_accent" to "#8839EF", "banner_dim" to "#6C6F85",
            "banner_text" to "#4C4F69", "ui_accent" to "#8839EF", "ui_label" to "#1E66F5",
            "ui_ok" to "#40A02B", "ui_error" to "#D20F39", "ui_warn" to "#DF8E1D", "prompt" to "#4C4F69",
            "response_border" to "#8839EF", "session_label" to "#1E66F5", "status_bar_text" to "#4C4F69",
            "status_bar_strong" to "#8839EF", "status_bar_dim" to "#6C6F85",
            "status_bar_good" to "#40A02B", "status_bar_warn" to "#DF8E1D", "status_bar_bad" to "#FE640B",
            "status_bar_critical" to "#D20F39", "shell_dollar" to "#179299",
            "completion_menu_bg" to "#EFF1F5", "completion_menu_current_bg" to "#E6E9EF",
            "selection_bg" to "#CCD0DA", "status_bar_bg" to "#EFF1F5", "voice_status_bg" to "#EFF1F5",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val default = SkinPayload(
        name = "default",
        description = "Classic Hermes — gold and kawaii",
        colors = mapOf(
            "banner_border" to "#CD7F32", "banner_title" to "#FFD700", "banner_accent" to "#FFBF00",
            "banner_dim" to "#B8860B", "banner_text" to "#FFF8DC", "ui_accent" to "#FFBF00",
            "ui_label" to "#DAA520", "ui_ok" to "#4caf50", "ui_error" to "#ef5350", "ui_warn" to "#ffa726",
            "prompt" to "#FFF8DC", "input_rule" to "#CD7F32", "response_border" to "#FFD700",
            "status_bar_bg" to "#1a1a2e", "status_bar_text" to "#C0C0C0",
            "status_bar_strong" to "#FFD700", "status_bar_dim" to "#8A7A4A",
            "status_bar_good" to "#8FBC8F", "status_bar_warn" to "#FFD700", "status_bar_bad" to "#FF8C00",
            "status_bar_critical" to "#FF6B6B", "session_label" to "#DAA520",
            "session_border" to "#8B8682", "completion_menu_bg" to "#1a1a2e",
            "completion_menu_current_bg" to "#333355", "selection_bg" to "#3a3a55",
            "shell_dollar" to "#4dabf7", "voice_status_bg" to "#1a1a2e",
        ),
        lightColors = mapOf(
            "banner_title" to "#C8961E", "banner_accent" to "#D89B04", "banner_dim" to "#B8860B",
            "banner_text" to "#5C4718", "ui_accent" to "#D89B04", "ui_label" to "#A97E10",
            "ui_ok" to "#2E7D32", "ui_error" to "#C62828", "ui_warn" to "#D97706", "prompt" to "#5C4718",
            "response_border" to "#C8961E", "session_label" to "#A97E10", "status_bar_text" to "#6F6F6F",
            "status_bar_strong" to "#C8961E", "status_bar_dim" to "#9A8A5A",
            "status_bar_good" to "#2E7D32", "status_bar_warn" to "#C8961E", "status_bar_bad" to "#C2410C",
            "status_bar_critical" to "#B91C1C", "shell_dollar" to "#1E6FC0",
            "completion_menu_bg" to "#F5F5F5", "completion_menu_current_bg" to "#E0D1BF",
            "selection_bg" to "#D4E4F7", "status_bar_bg" to "#F5F5F5", "voice_status_bg" to "#F5F5F5",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val ares = SkinPayload(
        name = "ares",
        description = "War-god theme — crimson and bronze",
        colors = mapOf(
            "banner_border" to "#A93333", "banner_title" to "#C7A96B", "banner_accent" to "#DD4A3A",
            "banner_dim" to "#905151", "banner_text" to "#F1E6CF", "ui_accent" to "#DD4A3A",
            "ui_label" to "#C7A96B", "ui_ok" to "#4caf50", "ui_error" to "#ef5350", "ui_warn" to "#ffa726",
            "prompt" to "#F1E6CF", "input_rule" to "#A93333", "response_border" to "#C7A96B",
            "status_bar_bg" to "#2A1212", "status_bar_text" to "#F1E6CF",
            "status_bar_strong" to "#C7A96B", "status_bar_dim" to "#756054",
            "status_bar_good" to "#7BC96F", "status_bar_warn" to "#C7A96B", "status_bar_bad" to "#DD4A3A",
            "status_bar_critical" to "#EF5350", "session_label" to "#C7A96B",
            "session_border" to "#6E584B", "completion_menu_bg" to "#2A1212",
            "completion_menu_current_bg" to "#5C221D", "selection_bg" to "#692620",
            "shell_dollar" to "#DD4A3A", "voice_status_bg" to "#2A1212",
        ),
        branding = mapOf(
            "agent_name" to "Ares",
            "welcome" to "⚔",
            "goodbye" to "Farewell, warrior! ⚔",
            "prompt_symbol" to "❯",
            "response_label" to "Ares",
        ),
        toolPrefix = "╎",
    )

    val mono = SkinPayload(
        name = "mono",
        description = "Monochrome — clean grayscale",
        colors = mapOf(
            "banner_border" to "#5E5E5E", "banner_title" to "#e6edf3", "banner_accent" to "#aaaaaa",
            "banner_dim" to "#606060", "banner_text" to "#c9d1d9", "ui_accent" to "#aaaaaa",
            "ui_label" to "#888888", "ui_ok" to "#888888", "ui_error" to "#cccccc", "ui_warn" to "#999999",
            "prompt" to "#c9d1d9", "input_rule" to "#606060", "response_border" to "#aaaaaa",
            "status_bar_bg" to "#1F1F1F", "status_bar_text" to "#C9D1D9",
            "status_bar_strong" to "#E6EDF3", "status_bar_dim" to "#777777",
            "status_bar_good" to "#B5B5B5", "status_bar_warn" to "#AAAAAA", "status_bar_bad" to "#D0D0D0",
            "status_bar_critical" to "#F0F0F0", "session_label" to "#888888",
            "session_border" to "#5E5E5E", "completion_menu_bg" to "#1F1F1F",
            "completion_menu_current_bg" to "#464646", "selection_bg" to "#505050",
            "shell_dollar" to "#aaaaaa", "voice_status_bg" to "#1F1F1F",
        ),
        branding = hermesBranding + ("help_header" to "[?] Available Commands"),
        toolPrefix = "┊",
    )

    val slate = SkinPayload(
        name = "slate",
        description = "Cool blue — developer-focused",
        colors = mapOf(
            "banner_border" to "#4169e1", "banner_title" to "#7eb8f6", "banner_accent" to "#8EA8FF",
            "banner_dim" to "#545E6B", "banner_text" to "#c9d1d9", "ui_accent" to "#7eb8f6",
            "ui_label" to "#8EA8FF", "ui_ok" to "#63D0A6", "ui_error" to "#F7A072", "ui_warn" to "#e6a855",
            "prompt" to "#c9d1d9", "input_rule" to "#4169e1", "response_border" to "#7eb8f6",
            "status_bar_bg" to "#151C2F", "status_bar_text" to "#C9D1D9",
            "status_bar_strong" to "#7EB8F6", "status_bar_dim" to "#5D6672",
            "status_bar_good" to "#63D0A6", "status_bar_warn" to "#E6A855", "status_bar_bad" to "#F7A072",
            "status_bar_critical" to "#FF7A7A", "session_label" to "#7eb8f6",
            "session_border" to "#545E6B", "completion_menu_bg" to "#151C2F",
            "completion_menu_current_bg" to "#324867", "selection_bg" to "#3A5375",
            "shell_dollar" to "#7eb8f6", "voice_status_bg" to "#151C2F",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val daylight = SkinPayload(
        name = "daylight",
        description = "Light theme for bright terminals with dark text and cool blue accents",
        colors = mapOf(
            "banner_border" to "#2563EB", "banner_title" to "#0F172A", "banner_accent" to "#1D4ED8",
            "banner_dim" to "#475569", "banner_text" to "#111827", "ui_accent" to "#2563EB",
            "ui_label" to "#0F766E", "ui_ok" to "#15803D", "ui_error" to "#B91C1C", "ui_warn" to "#B45309",
            "prompt" to "#111827", "input_rule" to "#6E94BE", "response_border" to "#2563EB",
            "status_bar_bg" to "#E5EDF8", "status_bar_text" to "#111827",
            "status_bar_strong" to "#2563EB", "status_bar_dim" to "#838890",
            "status_bar_good" to "#15803D", "status_bar_warn" to "#B45309", "status_bar_bad" to "#B45309",
            "status_bar_critical" to "#B91C1C", "session_label" to "#1D4ED8",
            "session_border" to "#64748B", "completion_menu_bg" to "#F8FAFC",
            "completion_menu_current_bg" to "#DBEAFE", "selection_bg" to "#D3E0FB",
            "shell_dollar" to "#2563EB", "voice_status_bg" to "#E5EDF8",
        ),
        branding = hermesBranding + ("help_header" to "[?] Available Commands"),
        toolPrefix = "│",
    )

    val warmLightmode = SkinPayload(
        name = "warm-lightmode",
        description = "Warm light mode — dark brown/gold text for light terminal backgrounds",
        colors = mapOf(
            "banner_border" to "#8B6914", "banner_title" to "#5C3D11", "banner_accent" to "#8B4513",
            "banner_dim" to "#8B7355", "banner_text" to "#2C1810", "ui_accent" to "#8B4513",
            "ui_label" to "#5C3D11", "ui_ok" to "#2E7D32", "ui_error" to "#C62828", "ui_warn" to "#E65100",
            "prompt" to "#2C1810", "input_rule" to "#8B6914", "response_border" to "#8B6914",
            "status_bar_bg" to "#F5F0E8", "status_bar_text" to "#2C1810",
            "status_bar_strong" to "#8B4513", "status_bar_dim" to "#8A8F98",
            "status_bar_good" to "#2E7D32", "status_bar_warn" to "#E65100", "status_bar_bad" to "#DA4D00",
            "status_bar_critical" to "#C62828", "session_label" to "#5C3D11",
            "session_border" to "#A0845C", "completion_menu_bg" to "#F5EFE0",
            "completion_menu_current_bg" to "#E8DCC8", "selection_bg" to "#E8DAD0",
            "shell_dollar" to "#8B4513", "voice_status_bg" to "#F5F0E8",
        ),
        branding = hermesBranding,
        toolPrefix = "┊",
    )

    val poseidon = SkinPayload(
        name = "poseidon",
        description = "Ocean-god theme — deep blue and seafoam",
        colors = mapOf(
            "banner_border" to "#2A6FB9", "banner_title" to "#A9DFFF", "banner_accent" to "#5DB8F5",
            "banner_dim" to "#44638F", "banner_text" to "#EAF7FF", "ui_accent" to "#5DB8F5",
            "ui_label" to "#A9DFFF", "ui_ok" to "#4caf50", "ui_error" to "#ef5350", "ui_warn" to "#ffa726",
            "prompt" to "#EAF7FF", "input_rule" to "#2A6FB9", "response_border" to "#5DB8F5",
            "status_bar_bg" to "#0F2440", "status_bar_text" to "#EAF7FF",
            "status_bar_strong" to "#A9DFFF", "status_bar_dim" to "#52708A",
            "status_bar_good" to "#6ED7B0", "status_bar_warn" to "#5DB8F5", "status_bar_bad" to "#3576BC",
            "status_bar_critical" to "#D94F4F", "session_label" to "#A9DFFF",
            "session_border" to "#496884", "completion_menu_bg" to "#0F2440",
            "completion_menu_current_bg" to "#254D73", "selection_bg" to "#2A587F",
            "shell_dollar" to "#5DB8F5", "voice_status_bg" to "#0F2440",
        ),
        branding = mapOf(
            "agent_name" to "Poseidon",
            "welcome" to "Ψ",
            "goodbye" to "Fair winds! Ψ",
            "prompt_symbol" to "❯",
            "response_label" to "Poseidon",
        ),
        toolPrefix = "│",
    )

    val sisyphus = SkinPayload(
        name = "sisyphus",
        description = "Sisyphean theme — austere grayscale with persistence",
        colors = mapOf(
            "banner_border" to "#B7B7B7", "banner_title" to "#F5F5F5", "banner_accent" to "#E7E7E7",
            "banner_dim" to "#5C5C5C", "banner_text" to "#D3D3D3", "ui_accent" to "#E7E7E7",
            "ui_label" to "#D3D3D3", "ui_ok" to "#919191", "ui_error" to "#E7E7E7", "ui_warn" to "#B7B7B7",
            "prompt" to "#F5F5F5", "input_rule" to "#656565", "response_border" to "#B7B7B7",
            "status_bar_bg" to "#202020", "status_bar_text" to "#D3D3D3",
            "status_bar_strong" to "#F5F5F5", "status_bar_dim" to "#6D6D6D",
            "status_bar_good" to "#B7B7B7", "status_bar_warn" to "#D3D3D3", "status_bar_bad" to "#E7E7E7",
            "status_bar_critical" to "#F5F5F5", "session_label" to "#919191",
            "session_border" to "#656565", "completion_menu_bg" to "#202020",
            "completion_menu_current_bg" to "#585858", "selection_bg" to "#666666",
            "shell_dollar" to "#E7E7E7", "voice_status_bg" to "#202020",
        ),
        branding = mapOf(
            "agent_name" to "Sisyphus",
            "welcome" to "◉",
            "goodbye" to "The boulder waits. ◉",
            "prompt_symbol" to "❯",
            "response_label" to "Sisyphus",
        ),
        toolPrefix = "│",
    )

    val charizard = SkinPayload(
        name = "charizard",
        description = "Volcanic theme — burnt orange and ember",
        colors = mapOf(
            "banner_border" to "#C75B1D", "banner_title" to "#FFD39A", "banner_accent" to "#F29C38",
            "banner_dim" to "#C58A45", "banner_text" to "#FFF0D4", "ui_accent" to "#F29C38",
            "ui_label" to "#FFD39A", "ui_ok" to "#4caf50", "ui_error" to "#ef5350", "ui_warn" to "#ffa726",
            "prompt" to "#FFF0D4", "input_rule" to "#C75B1D", "response_border" to "#F29C38",
            "status_bar_bg" to "#2B160E", "status_bar_text" to "#FFF0D4",
            "status_bar_strong" to "#FFD39A", "status_bar_dim" to "#826144",
            "status_bar_good" to "#6BCB77", "status_bar_warn" to "#F29C38", "status_bar_bad" to "#E2832B",
            "status_bar_critical" to "#EF5350", "session_label" to "#FFD39A",
            "session_border" to "#7B593A", "completion_menu_bg" to "#0B0503",
            "completion_menu_current_bg" to "#4A1B07", "selection_bg" to "#5A260D",
            "shell_dollar" to "#F29C38", "voice_status_bg" to "#2B160E",
        ),
        branding = mapOf(
            "agent_name" to "Charizard",
            "welcome" to "✦",
            "goodbye" to "Flame out! ✦",
            "prompt_symbol" to "❯",
            "response_label" to "Charizard",
        ),
        toolPrefix = "│",
    )

    val hcObsidian = SkinPayload(
        name = "hc-obsidian",
        description = "Obsidian High Contrast — pure black/white canvas with razor-sharp ink and cyan accents",
        colors = mapOf(
            "background" to "#000000",
            "banner_border" to "#D4D4D4", "banner_title" to "#FFFFFF", "banner_accent" to "#7CE8FF",
            "banner_dim" to "#D6DCE6", "banner_text" to "#FFFFFF", "ui_text" to "#FFFFFF",
            "ui_accent" to "#7CE8FF", "ui_label" to "#E2CCFF",
            "ui_ok" to "#5CFF8D", "ui_error" to "#FF708A", "ui_warn" to "#FFE066",
            "prompt" to "#FFFFFF", "input_rule" to "#D4D4D4", "response_border" to "#7CE8FF",
            "status_bar_bg" to "#0A0A0D", "status_bar_text" to "#FFFFFF",
            "status_bar_strong" to "#7CE8FF", "status_bar_dim" to "#D6DCE6",
            "status_bar_good" to "#5CFF8D", "status_bar_warn" to "#FFE066", "status_bar_bad" to "#FF9F43",
            "status_bar_critical" to "#FF708A", "session_label" to "#E2CCFF",
            "session_border" to "#C4C9D4", "completion_menu_bg" to "#111217",
            "completion_menu_current_bg" to "#20232E", "selection_bg" to "#1E3A5F",
            "shell_dollar" to "#7CE8FF", "voice_status_bg" to "#000000",
        ),
        lightColors = mapOf(
            "background" to "#FFFFFF",
            "banner_border" to "#111827", "banner_title" to "#000000", "banner_accent" to "#0044CC",
            "banner_dim" to "#1F2937", "banner_text" to "#000000", "ui_text" to "#000000",
            "ui_accent" to "#0044CC", "ui_label" to "#4C1D95",
            "ui_ok" to "#00662E", "ui_error" to "#B00020", "ui_warn" to "#8A4600",
            "prompt" to "#000000", "input_rule" to "#1F2937", "response_border" to "#0044CC",
            "status_bar_bg" to "#F3F4F6", "status_bar_text" to "#000000",
            "status_bar_strong" to "#0044CC", "status_bar_dim" to "#1F2937",
            "status_bar_good" to "#00662E", "status_bar_warn" to "#8A4600", "status_bar_bad" to "#9A3412",
            "status_bar_critical" to "#B00020", "session_label" to "#4C1D95",
            "session_border" to "#1F2937", "completion_menu_bg" to "#E5E7EB",
            "completion_menu_current_bg" to "#D1D5DB", "selection_bg" to "#BFDBFE",
            "shell_dollar" to "#0044CC", "voice_status_bg" to "#000000",
        ),
        branding = hermesBranding,
        toolPrefix = "│",
    )

    val hcCobalt = SkinPayload(
        name = "hc-cobalt",
        description = "Cobalt High Contrast — deep midnight canvas with electric blue and lilac accents",
        colors = mapOf(
            "background" to "#010409",
            "banner_border" to "#8B9EC2", "banner_title" to "#F0F6FC", "banner_accent" to "#71B7FF",
            "banner_dim" to "#C9D4E3", "banner_text" to "#F0F6FC", "ui_text" to "#FFFFFF",
            "ui_accent" to "#71B7FF", "ui_label" to "#D2A8FF",
            "ui_ok" to "#56D364", "ui_error" to "#FF7B72", "ui_warn" to "#F0B72F",
            "prompt" to "#FFFFFF", "input_rule" to "#99B3DB", "response_border" to "#71B7FF",
            "status_bar_bg" to "#0A0F1A", "status_bar_text" to "#F0F6FC",
            "status_bar_strong" to "#71B7FF", "status_bar_dim" to "#C9D4E3",
            "status_bar_good" to "#56D364", "status_bar_warn" to "#F0B72F", "status_bar_bad" to "#FFA657",
            "status_bar_critical" to "#FF7B72", "session_label" to "#D2A8FF",
            "session_border" to "#99B3DB", "completion_menu_bg" to "#101726",
            "completion_menu_current_bg" to "#1C2942", "selection_bg" to "#1F3B6D",
            "shell_dollar" to "#79C0FF", "voice_status_bg" to "#010409",
        ),
        lightColors = mapOf(
            "background" to "#FFFFFF",
            "banner_border" to "#0349B4", "banner_title" to "#0A0E14", "banner_accent" to "#0349B4",
            "banner_dim" to "#24292F", "banner_text" to "#0A0E14", "ui_text" to "#0A0E14",
            "ui_accent" to "#0349B4", "ui_label" to "#512598",
            "ui_ok" to "#055D20", "ui_error" to "#A0111F", "ui_warn" to "#744500",
            "prompt" to "#0A0E14", "input_rule" to "#24292F", "response_border" to "#0349B4",
            "status_bar_bg" to "#EFF3F9", "status_bar_text" to "#0A0E14",
            "status_bar_strong" to "#0349B4", "status_bar_dim" to "#24292F",
            "status_bar_good" to "#055D20", "status_bar_warn" to "#744500", "status_bar_bad" to "#8A3400",
            "status_bar_critical" to "#A0111F", "session_label" to "#512598",
            "session_border" to "#24292F", "completion_menu_bg" to "#E2E8F0",
            "completion_menu_current_bg" to "#CBD5E1", "selection_bg" to "#BFD7FF",
            "shell_dollar" to "#0349B4", "voice_status_bg" to "#010409",
        ),
        branding = hermesBranding,
        toolPrefix = "│",
    )

    val hcAmber = SkinPayload(
        name = "hc-amber",
        description = "Amber High Contrast — pitch charcoal with bright phosphor gold and warm white text",
        colors = mapOf(
            "background" to "#050402",
            "banner_border" to "#D4A857", "banner_title" to "#FFF7E6", "banner_accent" to "#FFC329",
            "banner_dim" to "#E2C99A", "banner_text" to "#FFF7E6", "ui_text" to "#FFFBF0",
            "ui_accent" to "#FFC329", "ui_label" to "#FFDF80",
            "ui_ok" to "#6BFF8E", "ui_error" to "#FF7474", "ui_warn" to "#FFC329",
            "prompt" to "#FFFBF0", "input_rule" to "#D4B170", "response_border" to "#FFC329",
            "status_bar_bg" to "#110D06", "status_bar_text" to "#FFF7E6",
            "status_bar_strong" to "#FFC329", "status_bar_dim" to "#E2C99A",
            "status_bar_good" to "#6BFF8E", "status_bar_warn" to "#FFC329", "status_bar_bad" to "#FF9A3D",
            "status_bar_critical" to "#FF7474", "session_label" to "#FFDF80",
            "session_border" to "#C9A66B", "completion_menu_bg" to "#19130A",
            "completion_menu_current_bg" to "#2E2210", "selection_bg" to "#3D2D12",
            "shell_dollar" to "#FFD45A", "voice_status_bg" to "#050402",
        ),
        lightColors = mapOf(
            "background" to "#FFFFFF",
            "banner_border" to "#6E3B00", "banner_title" to "#0F0A00", "banner_accent" to "#7A4000",
            "banner_dim" to "#3B280A", "banner_text" to "#0F0A00", "ui_text" to "#0F0A00",
            "ui_accent" to "#7A4000", "ui_label" to "#5C3100",
            "ui_ok" to "#0E6027", "ui_error" to "#A20E1D", "ui_warn" to "#7A4000",
            "prompt" to "#0F0A00", "input_rule" to "#3B280A", "response_border" to "#7A4000",
            "status_bar_bg" to "#F8F3E8", "status_bar_text" to "#0F0A00",
            "status_bar_strong" to "#7A4000", "status_bar_dim" to "#3B280A",
            "status_bar_good" to "#0E6027", "status_bar_warn" to "#7A4000", "status_bar_bad" to "#8A3300",
            "status_bar_critical" to "#A20E1D", "session_label" to "#5C3100",
            "session_border" to "#3B280A", "completion_menu_bg" to "#EFE7D6",
            "completion_menu_current_bg" to "#E2D5BC", "selection_bg" to "#F5DFB0",
            "shell_dollar" to "#7A4000", "voice_status_bg" to "#050402",
        ),
        branding = hermesBranding,
        toolPrefix = "│",
    )

    val hcEmerald = SkinPayload(
        name = "hc-emerald",
        description = "Emerald High Contrast — deep obsidian green with crisp phosphor mint and cyan",
        colors = mapOf(
            "background" to "#020806",
            "banner_border" to "#7CD4AA", "banner_title" to "#F2FFF8", "banner_accent" to "#3DFF9E",
            "banner_dim" to "#BCEAD5", "banner_text" to "#F2FFF8", "ui_text" to "#FFFFFF",
            "ui_accent" to "#3DFF9E", "ui_label" to "#7CEEFF",
            "ui_ok" to "#3DFF9E", "ui_error" to "#FF758F", "ui_warn" to "#FFE066",
            "prompt" to "#FFFFFF", "input_rule" to "#8ADBB4", "response_border" to "#3DFF9E",
            "status_bar_bg" to "#081410", "status_bar_text" to "#F2FFF8",
            "status_bar_strong" to "#3DFF9E", "status_bar_dim" to "#BCEAD5",
            "status_bar_good" to "#3DFF9E", "status_bar_warn" to "#FFE066", "status_bar_bad" to "#FFA35C",
            "status_bar_critical" to "#FF758F", "session_label" to "#7CEEFF",
            "session_border" to "#8ADBB4", "completion_menu_bg" to "#0E1F18",
            "completion_menu_current_bg" to "#183328", "selection_bg" to "#164432",
            "shell_dollar" to "#7CEEFF", "voice_status_bg" to "#020806",
        ),
        lightColors = mapOf(
            "background" to "#FFFFFF",
            "banner_border" to "#005E34", "banner_title" to "#04140C", "banner_accent" to "#006035",
            "banner_dim" to "#1B3B2B", "banner_text" to "#04140C", "ui_text" to "#04140C",
            "ui_accent" to "#006035", "ui_label" to "#005368",
            "ui_ok" to "#006035", "ui_error" to "#A60E23", "ui_warn" to "#7C4300",
            "prompt" to "#04140C", "input_rule" to "#1B3B2B", "response_border" to "#006035",
            "status_bar_bg" to "#ECF5F0", "status_bar_text" to "#04140C",
            "status_bar_strong" to "#006035", "status_bar_dim" to "#1B3B2B",
            "status_bar_good" to "#006035", "status_bar_warn" to "#7C4300", "status_bar_bad" to "#8C3300",
            "status_bar_critical" to "#A60E23", "session_label" to "#005368",
            "session_border" to "#1B3B2B", "completion_menu_bg" to "#DDECE4",
            "completion_menu_current_bg" to "#C8E0D3", "selection_bg" to "#BCEAD2",
            "shell_dollar" to "#005368", "voice_status_bg" to "#020806",
        ),
        branding = hermesBranding,
        toolPrefix = "│",
    )

    val all: List<SkinPayload> = listOf(
        nous,
        tokyoNight,
        catppuccin,
        hcObsidian,
        hcCobalt,
        hcAmber,
        hcEmerald,
        default,
        ares,
        mono,
        slate,
        daylight,
        warmLightmode,
        poseidon,
        sisyphus,
        charizard,
    )

    fun isHighContrast(skinName: String?): Boolean =
        skinName?.trim()?.lowercase()?.startsWith("hc-") == true

    fun findByName(name: String?): SkinPayload? {
        val key = name?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return all.firstOrNull { it.name.equals(key, ignoreCase = true) }
    }

    fun displayLabel(skinName: String): String = when (skinName.lowercase()) {
        "nous" -> "Nous (v1.0)"
        "tokyo-night" -> "Tokyo Night"
        "catppuccin" -> "Catppuccin"
        "hc-obsidian" -> "Obsidian HC"
        "hc-cobalt" -> "Cobalt HC"
        "hc-amber" -> "Amber HC"
        "hc-emerald" -> "Emerald HC"
        "default" -> "Classic Gold"
        "warm-lightmode" -> "Warm Light"
        else -> skinName.replaceFirstChar { it.uppercase() }
    }

    fun byName(name: String?): SkinPayload =
        all.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: default
}
