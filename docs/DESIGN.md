# Hermes Agent Android App: Pinned Design System & UI Contract

*Status: Pinned prior to Wave 4*
*Baseline: Android `minSdk = 28`, `targetSdk = 35`, Jetpack Compose + Material 3*
*Creative Direction: `docs/creative/DIRECTION-hermes-android.md` (Instrument Deck + bubble-less assistant prose)*

This document is the authoritative UI/UX specification for Waves 4 and 5 in `projects/hermes-android`. Every color role, layout dimension, gesture detent, interruption rule, and state copy string below is binding.

---

## 1. Hard Invariants

1. **No Separate Voice Tab:** Voice lives in the 3-state Morphing Bottom Live Dock mounted outside the navigation stack.
2. **Touch Targets:** Every interactive control MUST have a minimum `48.dp x 48.dp` layout or `minimumInteractiveComponentSize` hit target (`56.dp+` on primary Full-Screen Voice Stage controls).
3. **Tabular Numerals (`tnum`):** All timers, elapsed durations, token counts, percentages, costs, latency metrics, badge counts, and diff line numbers MUST apply `fontFeatureSettings = "tnum"` using `JetBrains Mono`.
4. **WCAG 2.2 AA Contrast:** All text and meaningful icons MUST meet `>= 4.5:1` contrast against their actual resolved surface across every server-synced skin, dynamic color mode, Dark Mode, and Light Mode. Large display text (`>= 24.sp`) and UI borders/focus rings MUST meet `>= 3.0:1`.
5. **Responsive Width Floor:** Phone layouts (`< 600.dp`) MUST render with zero horizontal clipping, zero squished multi-word buttons, and zero obscured controls at both `320.dp` and `390.dp` widths.
6. **Edge-to-Edge & IME Discipline:** `MainActivity` enables edge-to-edge (`enableEdgeToEdge()`). Content areas separate `navigationBarsPadding()` from `imePadding()` (using `consumeWindowInsets`) so the software keyboard lifts the Composer and Lane A `CardStack` cleanly without double bottom gaps or occluded action buttons.
7. **Reduced Motion:** Respect `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (exposed via `LocalReducedMotion`). When reduced motion is active, disable pulsing rings, spring bounces, and sliding reveals; replace with `0.ms` state swaps or `100.ms` opacity fades.

---

## 2. Visual Character: Instrument Deck

- **Bubble-Less Assistant Prose:** Assistant messages render directly on `background` with full horizontal width (up to `720.dp` measure on tablets) so markdown tables, code blocks, and diffs maximize legibility on `320.dp` phones. Active streaming turns display a `2.dp` vertical left accent bar (`primary` or `toolAccent`).
- **Tonal Depth Over Drop Shadows:** Timeline rows, tool cards, session tiles, and drawer sections use `0.dp` shadow elevation. Hierarchy comes from M3 tonal steps (`surfaceContainerLowest` -> `surfaceContainerHighest`) and `1.dp` hairline borders (`outlineVariant`). Shadow elevation (`3.dp` to `6.dp`) is reserved strictly for floating overlays (Active Live Dock, Lane A `CardStack`, `/`/`@` completion popovers, and modal sheets).
- **Semantic Framing:** User messages sit in compact right-aligned tonal containers (`surfaceContainerHigh`, `1.dp` `outlineVariant` border, `12.dp` radius, max width `88%` on phone / `600.dp` on tablet). Tool calls render as compact inline telemetry strips prefixed by the skin's `tool_prefix` glyph (default `┊`).

---

## 3. Server-Synced Skins & Material 3 Token System

### 3.1 Wire Payload (`gateway.ready.skin` / `skin.changed`)
Derived from `hermes_cli/skin_engine.py` and `tui_gateway/change_watcher.py::skin_payload`:

| Field | Type | Android Usage |
|---|---|---|
| `name` | `String` | Skin identifier (`default`, `ares`, `mono`, `slate`, `daylight`, `warm-lightmode`, `poseidon`, `sisyphus`, `charizard`, or custom YAML slug) |
| `colors` | `Map<String, String>` | Base `#rrggbb` color tokens |
| `light_colors` | `Map<String, String>` | Optional Light Mode overrides (populated e.g. on `default`) |
| `dark_colors` | `Map<String, String>` | Optional Dark Mode overrides |
| `branding` | `Map<String, String>` | `agent_name`, `welcome`, `goodbye`, `response_label`, `prompt_symbol`, `help_header` |
| `tool_prefix` | `String` | Vertical prefix glyph for tool rows (`┊`, `╎`, `│`) |
| `banner_logo` / `banner_hero` | `String` | Ignored on compact phone headers; optional in About/Diagnostics |
| `customCSS` | `String` | Ignored on Android (Desktop-only CSS) |

### 3.2 Theme Resolution Preferences
Users configure two independent settings in `Settings -> Appearance`:
1. **`ThemeSource`:**
   - `SYNC_WITH_SERVER` (default): Uses the active server's cached or live `SkinPayload`.
   - `SYSTEM_WALLPAPER`: Uses Android 12+ (`Build.VERSION.SDK_INT >= 31`) `dynamicDarkColorScheme(context)` / `dynamicLightColorScheme(context)` for M3 `ColorScheme`, while deriving `HermesExtendedColors` status hues safely for the active polarity. Falls back to built-in `default` skin on API 28-30.
2. **`ThemePolarity`:**
   - `SYSTEM` (default): Follows `isSystemInDarkTheme()`.
   - `DARK`: Forces Dark Mode.
   - `LIGHT`: Forces Light Mode.

**Voice Stage Exception:** State 3 (Full-Screen Voice Stage) ALWAYS renders on a dark-first canvas (`luminance < 0.08`) regardless of `ThemePolarity`, to support eyes-free, bedside, and vehicle use without blinding glare.

### 3.3 Polarity Adaptation for Single-Mode Skins
Most Hermes skins (`ares`, `poseidon`, `charizard`, `slate`, `mono`, `sisyphus`) author only `colors` with dark backgrounds (`status_bar_bg` luminance `< 0.4`), while `daylight` and `warm-lightmode` author light backgrounds (`luminance >= 0.4`).

1. **Select source map:**
   - Target Dark: `skin.colors + skin.dark_colors`
   - Target Light: `skin.colors + skin.light_colors`
2. **Check authored polarity:** Read `rawBg = pickHex("background", "status_bar_bg")`.
   - If `targetDark == true` and `rawBg` has `luminance >= 0.4` (e.g., `daylight` viewed in Dark Mode): synthesize `background = mix("#0E1015", accentSeed, 0.04f)` and re-clamp `onSurface`, `onSurfaceVariant`, and `primary` against the dark surface.
   - If `targetDark == false` and `rawBg` has `luminance < 0.4` and `skin.light_colors` is empty (e.g., `ares` viewed in Light Mode): synthesize `background = mix("#FAF9F7", accentSeed, 0.03f)` and re-clamp `onSurface`, `onSurfaceVariant`, and `primary` against the light surface.
   - If `skin.light_colors` is present (e.g., `default`'s goldenrod ladder), use `light_colors` directly and synthesize `background = "#FAF9F6"` if `background` key is omitted.

### 3.4 Complete Mapping Table: `SkinPayload` -> Material 3 `ColorScheme`

`pick(k1, k2, ...)` returns the first valid `#rrggbb` hex in the merged palette; `mix(a, b, t)` linearly interpolates in sRGB; `clampAA(fg, bg, minRatio)` adjusts HSL lightness of `fg` while preserving hue until `contrastRatio(fg, bg) >= minRatio`.

| M3 `ColorScheme` Role | Skin Source Priority | Fallback Derivation | Contrast Invariant |
|---|---|---|---|
| `background` | `background` -> `status_bar_bg` (if polarity matches) | Dark `#0E1015`, Light `#FAF9F6` | Base canvas |
| `onBackground` | `ui_text` -> `banner_text` -> `status_bar_text` | Dark `#EAECEF`, Light `#14171F` | `clampAA(>= 7.0f)` vs `background` |
| `surface` | `background` | Equals `background` | Base |
| `onSurface` | `ui_text` -> `banner_text` | Equals `onBackground` | `clampAA(>= 7.0f)` vs `surface` |
| `surfaceContainerLowest` | Derived | Dark `mix(bg, "#000000", 0.25f)`, Light `#FFFFFF` | Timeline prose canvas |
| `surfaceContainerLow` | Derived | Dark `mix(bg, onSurface, 0.03f)`, Light `mix(bg, "#000000", 0.02f)` | Navigation drawer / rail |
| `surfaceContainer` | `status_bar_bg` (if polarity matches) | Dark `mix(bg, onSurface, 0.055f)`, Light `mix(bg, "#000000", 0.04f)` | Tool chips, subagent cards |
| `surfaceContainerHigh` | `completion_menu_bg` (if polarity matches) | Dark `mix(bg, onSurface, 0.085f)`, Light `mix(bg, "#000000", 0.06f)` | User bubbles, Active Live Dock, Lane A cards |
| `surfaceContainerHighest` | `completion_menu_current_bg` | Dark `mix(bg, onSurface, 0.12f)`, Light `mix(bg, "#000000", 0.09f)` | Selected completion row, pressed chips |
| `surfaceVariant` | `selection_bg` | Dark `mix(bg, onSurface, 0.10f)`, Light `mix(bg, "#000000", 0.07f)` | Track backgrounds |
| `onSurfaceVariant` | `banner_dim` -> `status_bar_dim` | `mix(onSurface, surface, 0.38f)` | `clampAA(>= 4.5f)` vs `surfaceContainerHigh` |
| `primary` | `ui_accent` -> `banner_accent` -> `banner_title` | Dark `#FFBF00`, Light `#9E6E00` | `clampAA(>= 4.5f)` vs `surfaceContainerHigh` |
| `onPrimary` | Computed | Pick `#0B0D12` or `#FFFFFF` with higher ratio | `>= 4.5:1` vs `primary` |
| `primaryContainer` | `completion_menu_current_bg` -> `selection_bg` | `mix(surface, primary, dark ? 0.22f : 0.14f)` | Container fill |
| `onPrimaryContainer` | `banner_title` -> `onSurface` | `onSurface` | `clampAA(>= 4.5f)` vs `primaryContainer` |
| `secondary` | `ui_label` -> `session_label` | `mix(primary, onSurface, 0.30f)` | `clampAA(>= 4.5f)` vs `surface` |
| `onSecondary` | Computed | Pick `#0B0D12` or `#FFFFFF` | `>= 4.5:1` vs `secondary` |
| `secondaryContainer` | Derived | `mix(surface, secondary, dark ? 0.20f : 0.12f)` | Chip / pill fill |
| `onSecondaryContainer` | `onSurface` | `onSurface` | `clampAA(>= 4.5f)` vs `secondaryContainer` |
| `tertiary` | `shell_dollar` -> `banner_border` | `mix(primary, "#4DABF7", 0.50f)` | `clampAA(>= 4.5f)` vs `surface` |
| `onTertiary` | Computed | Pick `#0B0D12` or `#FFFFFF` | `>= 4.5:1` vs `tertiary` |
| `tertiaryContainer` | Derived | `mix(surface, tertiary, dark ? 0.20f : 0.12f)` | `@ref` / code highlight chip |
| `onTertiaryContainer` | `onSurface` | `onSurface` | `clampAA(>= 4.5f)` vs `tertiaryContainer` |
| `outline` | `input_rule` -> `session_border` | `mix(onSurface, surface, 0.45f)` | `clampAA(>= 3.0f)` vs `surfaceContainerHigh` |
| `outlineVariant` | `banner_border` mixed | `mix(surface, outline, 0.38f)` | Hairline `1.dp` structural rules |
| `error` | `ui_error` -> `status_bar_critical` | Dark `#FF6B6B`, Light `#B91C1C` | `clampAA(>= 4.5f)` vs `surfaceContainerHigh` |
| `onError` | Computed | Pick `#0B0D12` or `#FFFFFF` | `>= 4.5:1` vs `error` |
| `errorContainer` | Derived | `mix(surface, error, dark ? 0.24f : 0.12f)` | Offline banner, Deny fill |
| `onErrorContainer` | `onSurface` | `onSurface` | `clampAA(>= 4.5f)` vs `errorContainer` |

*Special Case for `mono` and `sisyphus` (Achromatic Skins):* If `saturation(primary) < 0.08f`, `clampAA` preserves neutral gray and avoids introducing artificial hue; `onSurfaceVariant` MUST still clamp to `>= 4.5:1` (boosting `#545E6B` / `#5C5C5C` / `#606060` up to `#9A9FA6`+ on dark backgrounds).

### 3.5 Extended Semantic Colors (`HermesExtendedColors`)

Provided via `LocalHermesColors`:

| Token | Skin Source | Fallback (Dark / Light) | Contrast Rule |
|---|---|---|---|
| `ok` | `ui_ok` -> `status_bar_good` | `#4CAF50` / `#15803D` | `clampAA(>= 4.5f)` vs `surface` |
| `okContainer` / `onOkContainer` | Derived from `ok` | `mix(surface, ok, 0.20 / 0.12)` | `>= 4.5:1` |
| `warn` | `ui_warn` -> `status_bar_warn` | `#FFA726` / `#B45309` | `clampAA(>= 4.5f)` vs `surfaceContainerHigh` |
| `warnContainer` / `onWarnContainer` | Derived from `warn` | `mix(surface, warn, 0.22 / 0.14)` | `>= 4.5:1` |
| `bad` | `status_bar_bad` | `#FF8C00` / `#C2410C` | `clampAA(>= 4.5f)` vs `surface` |
| `toolAccent` | `ui_tool` -> `ui_accent` | Equals `primary` | `clampAA(>= 4.5f)` vs `surface` |
| `thinkingText` | `ui_thinking` -> `onSurfaceVariant` | `onSurfaceVariant` | `>= 4.5:1` |
| `voiceStageBg` | `voice_status_bg` (clamped `lum <= 0.08`) | `#0B0D12` | Always dark-first |
| `voiceStageSurface` | `mix(voiceStageBg, "#FFFFFF", 0.07f)` | `#181B22` | Always dark-first |
| `voiceStagePrimary` | `primary` clamped vs `voiceStageBg` | `#FFBF00` | `>= 4.5:1` vs `voiceStageBg` |
| `diffAddedBg` / `diffAddedFg` | `diff_added` | Dark `#132B1D` / `#7EE787`, Light `#E6FFEC` / `#116329` | `>= 4.5:1` (`Fg` vs `Bg`) |
| `diffAddedWordBg` | `diff_added_word` | Dark `#1F4B30`, Light `#ABF2BC` | `>= 4.5:1` with `diffAddedFg` |
| `diffRemovedBg` / `diffRemovedFg` | `diff_removed` | Dark `#33171A` / `#FFA198`, Light `#FFEBE9` / `#CF222E` | `>= 4.5:1` (`Fg` vs `Bg`) |
| `diffRemovedWordBg` | `diff_removed_word` | Dark `#5A2227`, Light `#FFCECB` | `>= 4.5:1` with `diffRemovedFg` |
| `syntaxKeyword` / `String` / `Number` / `Comment` | `syntax_*` | Catppuccin / GitHub polarity-matched defaults | `>= 4.5:1` on code block bg |
| `privacyCurtainScrim` | Fixed | `#090B0F` (98% alpha) | Opaque concealment |

### 3.6 Offline / Cold-Start Baseline (`default` Skin Reference Values)
Before the first `gateway.ready` arrives (and cached per `server_id` in DataStore once connected):
- **Default Dark:** `background = #12131F`, `surfaceContainer = #1A1A2E`, `surfaceContainerHigh = #22243B`, `onSurface = #FFF8DC`, `onSurfaceVariant = #B8AE8C` (boosted from `#8A7A4A` to clear 4.5:1), `primary = #FFBF00`, `onPrimary = #0B0D12`, `error = #FF6B6B`.
- **Default Light:** `background = #FAF9F6`, `surfaceContainer = #F2F0EC`, `surfaceContainerHigh = #E8E5DF`, `onSurface = #231C0B`, `onSurfaceVariant = #5C4E2B`, `primary = #996D00` (goldenrod darkened from `#D89B04` to clear 4.5:1 on `#FAF9F6`), `onPrimary = #FFFFFF`, `error = #B91C1C`.

---

## 4. Typography, Numeric Formatting & Shapes

### 4.1 Font Families
- **UI & Prose (`HermesSans`):** `FontFamily.SansSerif` (platform Roboto / OEM system sans with full emoji support).
- **Telemetry, Code, Paths, Diffs (`HermesMono`):** Bundled `JetBrains Mono` (`res/font/jetbrains_mono_regular.ttf`, `medium`, `bold`).

### 4.2 Type Scale

| Role | Family | Size / Line Height | Weight | Tracking | Notes |
|---|---|---|---|---|---|
| `displaySmall` | `HermesMono` | `32.sp` / `38.sp` | `Medium` | `-0.2.sp` | Voice Stage session timer (`tnum`) |
| `headlineSmall` | `HermesSans` | `22.sp` / `28.sp` | `SemiBold` | `0.sp` | Pairing / Onboarding titles |
| `titleLarge` | `HermesSans` | `18.sp` / `24.sp` | `SemiBold` | `0.sp` | Voice Stage live agent caption |
| `titleMedium` | `HermesSans` | `16.sp` / `22.sp` | `Medium` | `0.1.sp` | Top bar session title, Sheet titles |
| `titleSmall` | `HermesSans` | `14.sp` / `20.sp` | `Medium` | `0.1.sp` | Lane A card titles, Subagent goal |
| `bodyLarge` | `HermesSans` | `15.sp` / `22.sp` | `Normal` | `0.15.sp` | Chat prose, Clarify question text |
| `bodyMedium` | `HermesSans` | `14.sp` / `20.sp` | `Normal` | `0.2.sp` | Secondary prose, drawer rows |
| `bodySmall` | `HermesMono` | `12.sp` / `17.sp` | `Normal` | `0.sp` | Code blocks, diffs, `subagent.tail`, commands (`tnum` on gutters) |
| `labelLarge` | `HermesSans` | `14.sp` / `20.sp` | `Medium` | `0.1.sp` | 48dp+ button labels |
| `labelMedium` | `HermesMono` | `12.sp` / `16.sp` | `Medium` | `0.2.sp` | Tool chips, model pill, timers (`tnum`) |
| `labelSmall` | `HermesMono` | `11.sp` / `14.sp` | `Medium` | `0.4.sp` | Live Dock state label, badge counts (`tnum`) |

### 4.3 Shapes
- `extraSmall = RoundedCornerShape(4.dp)` (badges, status pills, diff word spans)
- `small = RoundedCornerShape(8.dp)` (buttons, text fields, code blocks, inline tool cards)
- `medium = RoundedCornerShape(12.dp)` (Lane A cards, session tiles, subagent cards, user message containers)
- `large = RoundedCornerShape(16.dp)` (top corners of Bottom Live Dock, modal sheets, drawers)
- `extraLarge = RoundedCornerShape(24.dp)` (Text-Ready Composer pill container)

---

## 5. Adaptive Shell Chrome (`< 600dp` vs `>= 600dp`)

### 5.1 Phone Layout (`WindowWidthSizeClass.Compact`, `< 600.dp`, verified at `320.dp` & `390.dp`)

```
+------------------------------------------+
| [P*]  Session Title [2⚡]        [Hub #] |  Top Bar (56.dp)
+------------------------------------------+
| [Optional: Reconnecting / Offline Strip] |  36-44.dp
+------------------------------------------+
|                                          |
|  Unified Chat & Voice Transcript         |  LazyColumn (weight 1f)
|  (bubble-less assistant prose,           |  12.dp horizontal pad (320dp)
|   inline tool chips, user pills)         |  16.dp horizontal pad (>=360dp)
|                                          |
+------------------------------------------+
| [Lane A CardStack (when pending > 0)]    |  Pinned above Dock, imePadding()
+------------------------------------------+
| [Morphing Bottom Live Dock (State 1/2)]  |  Outside NavHost, imePadding()
+------------------------------------------+
```

- **Top App Bar (`56.dp` height, `surfaceContainerLow`, `1.dp` bottom `outlineVariant`):**
  - **Left Slot (`minWidth = 48.dp`, `minHeight = 48.dp`):** Profile/Bot button containing:
    - `28.dp` circular avatar (or `branding.prompt_symbol` / initial glyph)
    - `8.dp` connection health dot anchored bottom-end (`ok` connected, `warn` reconnecting, `error` offline)
    - Unread/open-request counter badge (`error` fill if any `open_request_count > 0` across profiles, else `primaryContainer`)
    - At `>= 360.dp`, optional compact profile name (`maxWidth = 84.dp`, `maxLines = 1`, `Ellipsis`). At `< 360.dp` (including `320.dp`), omit text label so center title has full room.
    - Action: Opens Left `ModalNavigationDrawer`.
  - **Center Slot (`Modifier.weight(1f)`):**
    - Session title (`titleMedium`, `maxLines = 1`, `Ellipsis`)
    - Inline subagent/worker pill (`[2⚡]`, `labelSmall` `tnum`) shown only when `activeSubagents + activeBackground > 0`; tapping jumps straight to Command Center.
    - Tapping title opens Session Inspector sheet (Rename, Model/Reasoning switcher, Checkpoint Rollback, Export/New Chat).
  - **Right Slot (`48.dp x 48.dp`):** Workspace Hub button (`Icons.Outlined.GridView` / `Layers`) with notification dot if unread artifacts/cron errors exist. Opens Workspace Hub modal sheet/overlay.
- **320dp Horizontal Budget Check:** `8dp` start + `48dp` profile + `8dp` gap + `192dp` title/badge + `8dp` gap + `48dp` hub + `8dp` end = `320dp` exact, zero overflow.
- **Left `ModalNavigationDrawer` (`width = min(304.dp, screenWidth - 56.dp)`):**
  - Header: Active Host Name + Endpoint kind badge (`Tailscale` / `LAN` / `Public`) + `+ Switch/Pair Host` (`48.dp`).
  - Section 1: **Profiles & Bot Roster** (collapsible if `profiles.size == 1`; each row `56.dp` min height).
  - Section 2: **Sessions** (Search filter bar `48.dp` height, `+ New Chat` primary `48.dp` tonal button, Pinned sessions, Recent sessions with `relative time` + `message_count` in `tnum`).
  - Footer: `Settings` (`48.dp` row).
- **Workspace Hub Overlay (Phone):**
  - Draggable or full-height modal overlay with 2-column grid of `72.dp`-tall destination tiles (never narrower than `136.dp` at `320.dp` with `12.dp` padding and `8.dp` gap: `(320 - 24 - 8) / 2 = 144.dp` per tile!):
    - Session-Attached: `Command Center`, `Files & Git`, `Artifacts & Diffs`, `Terminal Output`
    - Control Plane: `Starmap`, `Cron Jobs`, `Skills & MCP`, `Memory`, `Connectors & Webhooks`, `Analytics & Billing`, `Settings`
  - **Voice Continuity:** Opening any Workspace Hub screen overlays the Chat list while keeping State 2 (`56.dp` Active Live Dock) pinned at the bottom.

### 5.2 Tablet / Unfolded Layout (`WindowWidthSizeClass.Medium` / `Expanded`, `>= 600.dp`)

```
+--------+-----------------------------------+------------------------+
| Rail   | Top Strip (56.dp)                 | Context Tabs (48.dp)   |
| (80dp) | [Profile] Title [Model]  [Pane ↔] | Agents | Files | Map   |
|  or    +-----------------------------------+------------------------+
| Sidebar|                                   |                        |
| (260dp)|  Center Primary Stage             | Right Context Pane     |
|        |  (max prose width 720.dp)         | (320-380.dp,           |
|        |                                   |  toggleable,           |
|        |  [Lane A CardStack]               |  streams kept alive    |
|        |  [Morphing Bottom Live Dock]      |  when collapsed)       |
+--------+-----------------------------------+------------------------+
```

- **`600.dp - 839.dp` (Medium / Unfolded Portrait):**
  - Left `80.dp` `NavigationRail` (expandable via `48.dp` hamburger to `260.dp` `ModalNavigationSheet` for Session/Bot Roster).
  - Center Primary Stage (`weight(1f)`).
  - Right Context Pane defaults to **collapsed** (toggled via `48.dp` `[Pane]` button in Top Strip, opening as a `340.dp` docked side panel or overlay sheet).
- **`>= 840.dp` (Expanded / Tablet Landscape):**
  - Left `260.dp` persistent Session & Bot Roster sidebar (1-tap collapsible to `80.dp` rail).
  - Center Primary Stage (`weight(1f)`, inner transcript column constrained to `widthIn(max = 720.dp)` centered).
  - Right Context Pane (`340.dp`–`380.dp` adjustable or `360.dp` fixed, `1.dp` start `outlineVariant` divider), defaults **open**.
- **Stream Retention Invariant:** The Right Context Pane's view state (`CommandCenterState`, `TerminalBuffer`, `ArtifactPreviewState`) lives in a screen-scoped `StateHolder`/`ViewModel` above the collapse conditional. Collapsing the pane hides its UI composable without cancelling `subagent.tail` or `agent.terminal.output` collectors.

### 5.3 Canonical Bot Roster Resolution Rule
1. Query `profiles.list(include_sessions = true)`.
2. For each `ProfileRow`:
   - Display `display_name` (fallback `name`), cached avatar (`profiles.get_asset`), and model badge.
   - **Canonical Bot Chat target:** Resolve using `profile.canonical_session?.resolved_id`. If absent (older backend), match the non-archived session in that profile whose `title.trim() == "Bot Chat"`. **Never** pin a raw `stored_session_id` across session compression/rotation boundaries.
   - **Live Status Indicators:**
     - If `worker_session != null`: show pulsing `toolAccent` dot + `"Working"` sub-label.
     - Fold `profiles.activity` event counts onto the row: `unread_count` (`tnum` pill) and `open_request_count` (`warn` / `error` pill if `> 0`).
   - Tapping a Bot row switches active profile + navigates directly to its resolved canonical Bot Chat.

---

## 6. Three-State Morphing Bottom Live Dock

**Placement Invariant:** Mounted in the root `MainActivity` `Box` **outside** `NavHost` and Workspace Hub overlays.

### 6.1 State 1: Text-Ready Composer (Voice Off)
- **Container:** `surfaceContainerHigh`, `RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)` (floating `16.dp` horizontal pill on Tablet `maxWidth = 720.dp`), `1.dp` top/side `outlineVariant` border, `3.dp` tonal elevation. Height `64.dp` min to `168.dp` max.
- **Top Context Strip (visible only when non-empty, `32.dp` compact row):**
  - Queued prompts pill (`"2 queued"` `tnum`, tap to view/cancel queued items).
  - Queued attachment chips (`image`, `pdf`, `@file:path` with `24.dp` remove `✕` inside `48.dp` touch target).
  - Active Model + Reasoning Effort chip (e.g. `claude-sonnet · high`; if `reasoning_effort_wire` differs from `reasoning_effort`, show tooltip/suffix `"(clamped: max)"`).
- **Input Row (`minHeight = 52.dp`, `padding(horizontal = 8.dp, vertical = 6.dp)`):**
  - **Left (`48.dp x 48.dp`):** `+` Attach / Action menu button (`Image`, `Camera`, `PDF`, `File`, `Insert /`, `Insert @`).
  - **Center (`weight(1f)`):** Borderless `BasicTextField` (`bodyLarge`, `minLines = 1`, `maxLines = 5`), placeholder `"Message <agent_name>… (/ for commands)"`.
    - Typing `/` at token start opens the **Slash Command Drawer** directly above the composer (powered by `commands.catalog` + `complete.slash`, max height `240.dp`, keyboard-navigable, `48.dp` rows showing `/command`, `meta`, and `kind` badge `command | skill | plugin`).
    - Typing `@` opens the **`@` Reference Popover** (powered by `complete.path`, `48.dp` rows for files/folders/profiles).
  - **Right Action (`minWidth = 48.dp`, `minHeight = 48.dp`):**
    - *Text empty & idle:* **Live Waveform Pill (`56.dp x 48.dp`)**, `primaryContainer` fill, `onPrimaryContainer` 3-bar waveform icon, `contentDescription = "Start Gemini Live voice"`. **Tapping this pill is the required Android 15 foreground user gesture to launch `HermesVoiceService`.**
    - *Text non-empty & idle:* **Send (`48.dp x 48.dp`)**, `primary` circle, `onPrimary` up-arrow.
    - *Generating & text empty:* **Stop / Interrupt (`48.dp x 48.dp`)**, `errorContainer` circle, `onErrorContainer` stop square.
    - *Generating & text non-empty:* **Steer (`48.dp x 48.dp`)** primary send + secondary `Queue` chip (`48.dp` height) above.

### 6.2 State 2: Active Live Dock (`56.dp` Mini-Bar)
- **Container:** Exact `56.dp` height above `navigationBarsPadding()`, full width (`padding(horizontal = 12.dp)` on Phone; `maxWidth = 560.dp` centered pill on Tablet), `RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)`, `surfaceContainerHigh`, `1.dp` top accent border (`primary` when active, `outlineVariant` when muted), `4.dp` shadow elevation.
- **Horizontal Layout (safe at `320.dp`):**
  - **Left (`48.dp x 48.dp` touch target):** Animated 24.dp State Ring + subtle `24.dp x 3.dp` drag-handle pill above center or chevron-up icon.
    - `Listening`: pulsing ring in `primary`
    - `Thinking / Tool`: rotating segmented arc in `tertiary`
    - `Speaking`: amplitude-modulated ring in `ok`
    - `Muted`: broken dashed ring in `outline`
  - **Center (`weight(1f)`, tappable to expand to State 3):**
    - Row 1 (`labelSmall` `tnum`): `LIVE · LISTENING` / `SPEAKING` / `MUTED` + audio route icon (`BT` / `SPK`).
    - Row 2 (`bodyMedium`, `maxLines = 1`, `Ellipsis`, `liveRegion = Polite`): Live scrolling caption from user STT or Gemini output.
  - **Right (`48.dp x 48.dp` each, `4.dp` gap):**
    - **Mute Toggle (`48.dp x 48.dp`):** `Icons.Mic` (`surfaceContainerHighest`) / `Icons.MicOff` (`errorContainer` + `onErrorContainer`).
    - **Keyboard Slide-In (`48.dp x 48.dp`):** `Icons.Keyboard`. Tapping slides open a compact single-line text input bar directly above the `56.dp` dock (with `imePadding()`) so the user can paste links/code or type silently without dropping the Live call.

### 6.3 State 3: Full-Screen Voice Stage
- **Surface:** Always dark-first `voiceStageBg` (`#0B0D12` or skin-derived dark `lum <= 0.08`), `statusBar` icons forced light (`isAppearanceLightStatusBars = false`), full screen (`fillMaxSize()`, inner content `widthIn(max = 560.dp)` centered on Tablet).
- **Vertical Layout (safe down to `320dp x 568dp`):**
  1. **Top Strip (`56.dp` + `statusBarsPadding()`):**
     - Collapse to Mini-Bar (`48.dp x 48.dp` down-chevron).
     - Center: Session Title (`1 line ellipsis`) + Profile pill.
     - Audio Route Picker (`48.dp x 48.dp` button -> bottom sheet/menu: `Speaker`, `Earpiece`, or connected Bluetooth SCO/BLE device name).
     - Elapsed Voice Timer (`labelMedium`, `tnum`, e.g., `04:18`).
  2. **Delegation & Tool Activity Strip (`minHeight = 36.dp`, horizontal scroll):**
     - Displays active `hermes_delegate` / `tool.start` / `subagent.*` chips (`HermesMono`, `12.sp`, `tnum`). Tapping a chip opens a lightweight bottom sheet detail view without disconnecting Voice.
  3. **Spatial Voice Ring (`160.dp` at `< 640dp` screen height, `210.dp` on larger displays):**
     - Procedural Compose `Canvas`: concentric vector ring + 24 radial tick marks whose amplitude tracks real 16kHz input / 24kHz output RMS (`0f..1f`) in `voiceStagePrimary` (listening) or `ok` (speaking).
     - **Barge-In Contract:** On `interrupted` or `toolCallCancellation`, amplitude collapses to baseline within `< 20ms` (`snap()`), visually mirroring `AudioTrack.pause()/flush()`.
     - **Reduced Motion:** Static crisp ring changing stroke width (`2.dp` idle -> `4.dp` active) and semantic color without animation.
  4. **Dual Live Captions (`Modifier.weight(1f)`, vertical scroll anchored to bottom):**
     - Shows last 2-3 spoken turns in `voiceStageSurface` / transparent cards so spoken history stays legible.
     - User partial/committed transcript: `onSurfaceVariant`, prefixed `YOU`.
     - Gemini Live / Hermes delegated spoken reply: `titleLarge` (`18.sp`/`24.sp`), `#F2F4F8` high-contrast (`>= 12:1` on `#0B0D12`), `liveRegion = Polite`.
  5. **Lane A Interlock Slot:** If a Lane A `approval` or `clarify` arrives while on Voice Stage, the `CardStack` docks immediately above the Bottom Transport Bar so the user can tap `Allow Once` / `Deny` without leaving the Stage.
  6. **Bottom Transport Bar (`96.dp` + `navigationBarsPadding()`):**
     - **Type (`56.dp x 56.dp` tonal circle):** Collapses to State 2 and focuses inline keyboard composer.
     - **Mute (`72.dp x 72.dp` primary circle):** Centered eyes-free anchor (`Mic` in `voiceStagePrimary` when live; `MicOff` in `errorContainer` + `"MUTED"` pill label when muted). Distinct haptic feedback (`LongPress` on mute, `Confirm` on unmute).
     - **End (`56.dp x 56.dp` `errorContainer` circle):** Stops `HermesVoiceService` and transitions to State 1 (Text-Ready Composer).
- **Homescreen Shortcut (`ACTION_START_VOICE_STAGE`):**
  - Opens directly on State 3. If `RECORD_AUDIO` is already granted and Android allows foreground mic start from activity launch, connects immediately; if an OS background-start restriction or first-time permission gate applies, renders a single centered `72.dp` `"Tap to Connect Voice"` button in the Spatial Ring slot.

### 6.4 Transition Physics
- State 1 <-> State 2: Crossfade + vertical height morph (`220.ms`, `FastOutSlowInEasing`).
- State 2 <-> State 3: `AnchoredDraggableState` vertical swipe (threshold `48.dp` or `300.dp/s` velocity) + `300.ms` `FastOutSlowInEasing` bounds transition.

---

## 7. Two-Lane Server Request Interruptions

**Security Invariant:** Voice input (`GeminiLiveSocket`) can NEVER approve `approval`, `clarify`, `sudo`, `secret`, or `vault.*`. Only explicit UI taps (or notification actions) resolve server requests.

### 7.1 Lane A: `approval` & `clarify` (`CardStack`)
- **Host:** Pinned `CardStack` directly above the Live Dock / Composer (with `imePadding()`), max `2` stacked card edges visible behind the active card.
- **Session Scoping:** Only requests for the **active foreground session** enter the `CardStack`. Pending requests on inactive profiles/sessions update the profile's `open_request_count` badge and post a local OS notification.
- **Handshake:** Immediately send `approval.received(session_id, request_id)` when an `approval` card mounts on screen. Clear matching card immediately on `request.cancel` or `approval.cancelled`.

#### Approval Card (`command` | `access` | `network`)
- **Shape & Surface:** `12.dp` radius, `surfaceContainerHigh`, `1.dp` `outlineVariant` border + `3.dp` top accent bar (`warn`).
- **Header:** `[Shield icon]` + `"Approval Required"` (`titleSmall`) + `tool_name` monospace pill (`labelSmall`) + `"1 of N"` stack pill if `N > 1`.
- **Body by `kind`:**
  - `command` (default): `description` (`bodyMedium`) + redacted `command` in `surfaceContainerLowest` `JetBrains Mono` box (`maxLines = 4`, horizontal scroll + `"Expand"` toggle if longer).
  - `access`: `path` in `JetBrains Mono` + `access` level badge (`read` vs `read_write` in `warnContainer`) + `risk` one-liner.
  - `network`: `host` (+ `label`) in `JetBrains Mono` + `risk` one-liner.
- **Action Bar (`minHeight = 48.dp` per button):**
  - `320.dp` Wrapping Rule: Use `FlowRow` (max 2 items per row when `choices.size > 2` or width `< 380.dp`) so `Deny`, `Allow Once`, `Session`, and `Always` NEVER truncate into illegible 2-letter pills and always keep `>= 48.dp` height.
  - Visual Hierarchy: `Deny` (`OutlinedButton`, `error` text/border); `Allow Once` (`Button`, `primary`); `Session` (`FilledTonalButton`); `Always` (`TextButton`/`OutlinedButton` muted so permanent grants require deliberate choice).
  - For `access` / `network` denials, optional `"Add reason (optional)"` collapsed toggle expands an inline `OutlinedTextField` lifted by `imePadding()`.
- **Voice Behavior:** Speak one short prompt when Voice is active (`"Approval needed for <tool_name>. Check your screen to allow or deny."`). Do NOT mute the mic.

#### Clarify Card (1-5 Questions)
- **Header:** `"Clarification"` + `Q <index>/<total>` (`tnum`) + `Cancel` (`48.dp` text button).
- **Body:** `question` (`bodyLarge`), interactive choice list (`48.dp` minimum row height; radio-style single select auto-locks via `clarify.lock`, or checkbox `multi_select` + `48.dp` `Lock Answer` button), plus `"Type custom answer…"` input (`imePadding()`).
- **Replay State:** Questions already present in `params.answers` render with a `Locked` check badge and remain editable until the final question locks.

### 7.2 Lane B: Privacy Curtain (`secret`, `sudo`, `vault.*`, `display.install.sudo`)
Lane B interrupts take absolute Z-order priority over Chat, Workspace Hub, Voice Stage, and Lane A `CardStack`.

**Atomic Entry Sequence:**
1. Mute `AudioRecord` immediately and call `GeminiLiveSocket.sendAudioStreamEnd()` (`audioStreamEnd: true`).
2. Apply `WindowManager.LayoutParams.FLAG_SECURE` to `MainActivity.window`.
3. Render full-screen opaque **Privacy Curtain** (`privacyCurtainScrim` `#090B0F` at 98% alpha) completely hiding underlying transcripts and screen previews.

**Curtain Layout (`widthIn(max = 460.dp)` centered, `imePadding()`):**
1. **Security Status Banner:** `[Lock icon]` `"Privacy Curtain · Mic Muted · Screen Capture Blocked"` (`ok` / `warn` pill).
2. **Request Prompt:**
   - `sudo` / `display.install.sudo`: `"Sudo Password Required"` + redacted `command` box.
   - `secret`: `"Secret Value Required"` + `env_var` monospace chip + `prompt`.
   - `vault.unlock_prompt`: `"Unlock <display_name>"` (`backend`).
   - `vault.save_login`: `"Save Login for <site>"` (`origin`) with two inputs: `Identifier` (plain text) + `Password` (masked).
   - `vault.code`: `"Verification / 2FA Code"` (`site` + `hint`), `KeyboardType.NumberPassword` or `Text`.
3. **Masked Input:** `OutlinedTextField` with `PasswordVisualTransformation`, `48.dp x 48.dp` show/hide toggle, `autoCorrectEnabled = false`, `KeyboardType.Password`.
4. **Actions (`48.dp` min height):** `Skip / Cancel` (submits `ValueResult("")`) and `Submit Securely` (`primary` button).

**Atomic Teardown Sequence:**
1. Upon `/api/ws` ack (or cancel), overwrite mutable `CharArray`/buffer with `\u0000`.
2. Remove `FLAG_SECURE` (unless user has global app-privacy lock enabled).
3. Dismiss Privacy Curtain.
4. Restore `AudioRecord` to its pre-curtain mute state (show non-blocking `"Microphone restored"` status in Live Dock if Live was unmuted prior).

---

## 8. Dense Surface Adaptations

### 8.1 Command Center & Subagent Rail
- **Data Sources:** `subagent.list`, `subagent.tail`, `subagent.steer`, `subagent.interrupt`, `process.list`, `process.kill`.
- **Card Layout (`12.dp` radius, `surfaceContainer`, `1.dp` `outlineVariant`):**
  - Row 1: State dot (`queued` muted, `running` pulsing `toolAccent`, `completed` `ok`, `failed/error/timeout` `error`) + `goal` (`titleSmall`, max 2 lines) + elapsed `MM:SS` (`HermesMono`, `tnum`).
  - Row 2: Telemetry chips (`<N> tools`, `<model>`, `last_tool`, `input/output tokens` in `tnum`).
  - Tap card -> expands/opens **Subagent Tail Inspector**:
    - Scrollable `subagent.tail` monospace log (`12.sp`, `Follow tail` toggle `48.dp`).
    - If `accepting_steer == true`: inline `Steer subagent…` input + `48.dp` Send button (`imePadding()`).
    - If running: `Interrupt` (`48.dp` `errorContainer` button).

### 8.2 Starmap (`StarmapGraph`)
- **Phone Default (`< 600.dp`): Focus-and-Neighbors Mode:**
  - Filter strip: `All` | `Skills` | `Memory` | Cluster dropdown chip (`48.dp` min touch height) + **1-Tap `Canvas` Toggle (`48.dp x 48.dp`)**.
  - Breadcrumb trail of visited node IDs (`horizontalScroll`, `48.dp` tap targets).
  - **Focus Card (`surfaceContainerHigh`, `1.dp` `primary` border):** Selected `StarmapNode` (`label`, `kind`, `category`, `useCount` `tnum`, `state`, `pinned` star toggle) or `StarmapMemoryCard`.
  - **Connected Neighbors List:** `48.dp+` tappable cards for every edge connected to the selected node. Tapping a neighbor promotes it to Focus and pushes to the breadcrumb stack.
- **Spatial Canvas Mode (Phone toggleable; Tablet `>= 600.dp` default):**
  - Left 65% (Tablet) / Full viewport (Phone): Pan/zoom Compose `Canvas` (`0.4x` to `3.0x` scale) with node circles + labels + `Reset Fit` (`48.dp`) FAB. Minimum node touch hit-slop `48.dp`.
  - Right 35% (Tablet): Docked Selected Node Inspector + Memory Cards list.

### 8.3 Artifacts & Diffs Sheet
- **Host:** Draggable `ModalBottomSheet` (Phone) with **Half (`50%`)** and **Full (`95%`)** detents; Right Context Pane tab or expandable dialog (Tablet).
- **Header (`52.dp`):**
  - File path in `HermesMono` (`maxLines = 1`, `TextOverflow.StartEllipsis` so the filename at the end is ALWAYS visible!).
  - **`Soft Wrap` toggle (`48.dp x 48.dp`)**, persisted in DataStore preferences.
  - `Copy` (`48.dp x 48.dp`) + `Close` (`48.dp x 48.dp`).
- **Unified Diff Renderer:**
  - Dual `tnum` line-number gutter (`old | new`, `32.dp` each) at `>= 360.dp` or when `softWrap = false`; collapses to a single `32.dp` target line gutter at `< 360.dp` with `softWrap = true` so code keeps `>= 240.dp` width.
  - Added lines: `diffAddedBg` row background, `+` prefix, `diffAddedFg` text, `diffAddedWordBg` inline spans.
  - Removed lines: `diffRemovedBg` row background, `-` prefix, `diffRemovedFg` text, `diffRemovedWordBg` inline spans.
  - When `softWrap = false`, wraps diff body in `horizontalScroll(rememberScrollState())` while keeping the header pinned.

### 8.4 Workspace Hub & Control Plane Surfaces (Wave 5B)
All secondary surfaces (`Cron`, `Skills`, `MCP`, `Plugins`, `Memory`, `Messaging Connectors`, `Webhooks`, `Analytics/Billing`, `Searchable Settings`) follow the exact same Instrument Deck primitives:
- `56.dp` top app bar with back arrow (`48.dp`) + surface title + search icon (`48.dp`) where filterable.
- Single-column list rows (`minHeight = 56.dp`, `16.dp` horizontal padding on `>=360dp` / `12.dp` on `320dp`), `1.dp` `outlineVariant` dividers, `tnum` metrics on right, `Switch` / action controls `>= 48.dp`.
- Persistent **State 2 Active Live Dock** remains visible at the bottom whenever Voice is running.

---

## 9. Device Pairing Flow (QR + Manual Entry)

- **Header:** `"Connect to Hermes Host"` + `"Run hermes mobile pair on your host to display a QR code or 6-character code."`
- **Mode Switcher:** 2-segment `SegmentedButton` (`48.dp` height): `Scan QR` | `Manual Entry`.
- **`Scan QR` (`CameraX` + `zxing-cpp`):**
  - `1:1` rounded viewfinder (`maxWidth = 280.dp`, `16.dp` radius), `2.dp` corner reticles in `primary`.
  - Bottom controls: `Torch` toggle (`48.dp x 48.dp`) + `"Switch to Manual Code"` (`48.dp` text button).
  - If `CAMERA` permission denied: inline card explaining why camera is needed, `Open App Settings` (`48.dp`) + `Enter Code Manually` (`48.dp`).
- **`Manual Entry`:**
  - `Host URL` field (placeholder `https://node.tailnet.ts.net`), `Pair Code` field (`HermesMono`, uppercase), `Device Name` (pre-filled `Build.MODEL`).
  - **Cleartext Guardrail:** If URL begins with `http://`:
    - If target host is RFC1918 (`10/8`, `172.16/12`, `192.168/16`) or Tailscale CGNAT (`100.64.0.0/10`), display unchecked checkbox (`48.dp` row): `"Allow unencrypted HTTP on this local/Tailscale address only"`. Submit stays disabled until checked.
    - If target is a public hostname/IP, show inline `error` text: `"Plain HTTP is blocked for public hosts. Use https:// or Tailscale Serve."`
- **Self-Signed Certificate Prompt (SPKI Pinning):**
  - Dialog showing Host, formatted SHA-256 SPKI fingerprint (`HermesMono` 4-char groups), and `Trust Certificate` (`48.dp`) / `Cancel` (`48.dp`).
- **Paired Confirmation:**
  - Shows `server_name`, discovered endpoint pills (`Tailscale`, `LAN`, `Public`), `profile_scope` (`All profiles` or pinned `<profile>`), and `Open Chat` (`48.dp` primary button).

---

## 10. Connection, Empty, Error & Draft-Rescue States

Exact copy and surface specifications (never leave blank screens or silent failures):

| State | Trigger | Surface & Placement | Exact Copy & Actions |
|---|---|---|---|
| **Connected** | WS open & `gateway.ready` received | Top Bar avatar dot | `8.dp` `ok` dot. No banner. |
| **Reconnecting** | WS dropped / backoff retry | `36.dp` `warnContainer` strip under Top Bar | `"Reconnecting to <server_name>… (attempt <N>)"` + `Retry` (`48.dp` hit target). Composer remains editable. |
| **Offline** | All endpoints failed / no network | `44.dp` `errorContainer` strip under Top Bar | `"Offline: showing cached history. Sends wait for connection."` + `Retry` (`48.dp`). |
| **Endpoint Roaming** | Prober switches LAN <-> Tailscale | Transient snackbar (`2500.ms`) | `"Switched to <Tailscale \| LAN> endpoint"` |
| **Empty Fresh Chat** | New session, 0 messages | Centered on `background` above Composer | `<branding.agent_name>` + `"<model> · <profile>"` pill + 3 compact `48.dp` starter chips (`/skills`, `Status check`, `Start Voice`). No gradient orbs. |
| **Empty Sessions** | Profile has 0 stored sessions | Drawer / Sidebar | `"No conversations yet on <profile>."` + `New Chat` (`48.dp`). |
| **Empty Subagents** | `subagents` and `processes` empty | Command Center | `"No active subagents or background processes in this session."` |
| **Empty Starmap** | `nodes` empty | Starmap | `"No skills or memories mapped yet for <profile>."` |
| **Gone-Session Draft Rescue** | `session.reclaimed` or `404` session error while composer has draft or pending send | Inline `warnContainer` card directly above Composer (`12.dp` radius) | **Preserve draft text in composer!** Title: `"Session ended on server (<reason>)"`. Actions (`48.dp`): **`Continue in New Session`** (creates new session keeping/sending draft) and **`Dismiss`**. |
| **Mic Permission Denied** | User taps Live Waveform pill without `RECORD_AUDIO` | Modal sheet / snackbar | `"Microphone permission is required for Gemini Live voice."` + `Grant Permission` (`48.dp`) / `Keep Typing` (`48.dp`). |
| **Voice Stream Lost** | `goAway` rotation or Gemini WS fails unrecoverably | Non-blocking Dock banner (`4000.ms`) -> State 1 | `"Voice disconnected. Text history is intact; tap waveform to reconnect."` |

---

## 11. Wave 4 & Wave 5 Verification Matrix

Every Robolectric / Compose UI test gate in `:app:testDebugUnitTest` MUST assert:

1. **Width Fit (`320.dp` and `390.dp`):** Top Bar, Composer, Lane A `ApprovalCard` (4 choices), Starmap Focus-and-Neighbors, and Diff Sheet render with `0` horizontal overflow (`assertWidthIsAtLeast` / no clipped bounds).
2. **Tablet Split (`600.dp` and `840.dp`):** Navigation Rail appears at `>= 600.dp`; Right Context Pane persists live state across collapse/expand toggles.
3. **Touch Targets:** Every clickable node in Top Bar, Live Dock, Voice Stage (`>= 56.dp`), Lane A `CardStack`, Lane B Privacy Curtain, and Starmap passes `minWidth >= 48.dp && minHeight >= 48.dp`.
4. **IME Clearance:** With simulated IME height (`300.dp`), Composer and Lane A `CardStack` buttons remain inside visible root bounds (`bottom <= rootBottom - imeBottom`).
5. **Contrast Gate:** Unit test runs the `SkinToColorScheme` converter over all 9 built-in skins (`default`, `ares`, `mono`, `slate`, `daylight`, `warm-lightmode`, `poseidon`, `sisyphus`, `charizard`) in both Dark and Light polarity and asserts `contrastRatio >= 4.5f` for all `(on*, *)` and `(primary/secondary/error/onSurfaceVariant, surface*)` pairs.
6. **Lane B Security Gate:** Triggering `secret` / `sudo` / `vault.*` sets `FLAG_SECURE`, calls `audioStreamEnd`, hides chat semantics behind Privacy Curtain, and clears `FLAG_SECURE` + zeroes buffer on submit/cancel.
7. **Live Dock Continuity & Bot Roster:** Navigating from Chat to Workspace Hub preserves State 2 `ActiveLiveDock`; Bot Roster resolves via `canonical_session.resolved_id` / `"Bot Chat"` title rather than stale IDs.
8. **Semantics:** Voice captions and connection banners expose `liveRegion`; all icon-only buttons carry non-empty `contentDescription`.
