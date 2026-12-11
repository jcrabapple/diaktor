# Creative Direction & Wear OS UX Spec: Diaktor (`:wear`)

> **Authority & Alignment:** Governs visual direction, AMOLED color tokens, typography/spacing, round-bezel ergonomics, and rotary interaction for `:wear` (Pixel Watch 5), subordinate only to `docs/specs/WAVE8_WEAR_SPEC.md` for architecture, wire contracts, and `REDCHECK`s.
> **Baseline Design Tokens:** `docs/DESIGN.md` + `BuiltinSkins.nous` (`app/src/main/java/com/hermes/android/ui/theme/BuiltinSkins.kt`) with `SkinToColorScheme.applyPureBlackOled` semantics.
> **Target Hardware:** Google Pixel Watch 5 (`41mm`: `192.dp` / `384x384 px` @ `2.0x`, `WearDevices.SMALL_ROUND`; `45mm`: `227.dp` / `454x454 px` @ `2.0x`, `WearDevices.LARGE_ROUND`), Wear OS 6+, `minSdk = 30`, Wear Compose `1.4.1`.

---

## Part 1: Creative Direction

**Reading the brief:** Condense Diaktor's Instrument Deck voice runtime into a standalone round-AMOLED wrist transceiver that launches a chained turn in one tap, switches cleanly between `default` and `voice`, and settles tool approvals without phone-app chrome.

**Method:** `first-principles` + `lateral-provocations` (generating and discarding the three baseline watch-AI cliches: a glowing rainbow voice orb centered over empty black, a 2-column dashboard card grid clipped by the bezel, and shrunken phone chat bubbles inside a tiny scroll view).

### Directions

1. **Crown Chronometer (Grounded)**
   A single bezel-hugging acoustic instrument dial nested inside a rotary-scrollable `ScalingLazyColumn` transcript log.
   - **How it works:** Treat the round Pixel Watch 5 face like a digital dive chronometer. At scroll index `0`, the screen presents a tight three-part instrument stack inside the circular safe chord: a 2-way `Default | Voice` pill at the top pole, an `88.dp`–`104.dp` 24-tick procedural state ring in the optical center, and a bubble-less live caption line plus a `48.dp+` Stop/Barge-In anchor below it. Rotating the Pixel Watch 5 crown scrolls naturally downward into the active profile's transcript turns, `"New Chat"`, and `"Host & Unpair"`, with `TimeText` and `PositionIndicator` hugging the bezel perimeter.
   - **Precedent:** Teenage Engineering TP-7 field recorder (physical detent clarity, stark numeric/phase readouts), Garmin Fenix wrist telemetry dials, and Diaktor's own `SpatialVoiceRing` (`MorphingLiveDock.kt`).
   - **Risk:** If the control header occupies too much vertical height on `41mm` (`192.dp`), the live caption gets pushed below the bottom fold before the user scrolls. *Mitigation:* Cap the `SMALL_ROUND` ring at `88.dp` and keep header padding tight (`24.dp` top `TimeText` clearance) so the ring, profile pill, and 2 lines of live caption all fit inside the initial `192.dp` viewport.
   - **First step:** Build `WearHermesTheme` on pure `#000000` OLED tokens derived from `BuiltinSkins.nous`, then implement `MainVoiceScreen` inside `androidx.wear.compose.material.Scaffold` with `ScalingLazyColumn` + `rotaryScrollable`.

2. **Bezel-Edge Teleprompter**
   Push every control to the outer circular track so the entire horizontal equator becomes a 2-line stage teleprompter.
   - **How it works:** Place a curved `Default / Voice` arc along the top rim and twin curved Stop/Mute edge buttons along the lower-left/right rims (`CurvedLayout`), leaving the center 110dp band purely for `18.sp` live captions and a thin horizontal RMS bar.
   - **Precedent:** Apple Watch Ultra Depth app perimeter arcs and stage floor-wedge teleprompters.
   - **Risk:** Curved edge buttons shrink hit areas near the bezel corners and make `ScalingLazyColumn` transcript scrolling feel disconnected from the controls; also collides with Wear OS `TimeText` and `PositionIndicator`.
   - **First step:** Prototype a `CurvedLayout` header ring above a fixed center caption box.

3. **Tactile Split-Dial**
   Bisect the circle horizontally into an upper phase gauge and a lower deterministic action hemisphere with distinct haptic notches per state transition.
   - **How it works:** Top half shows only the active voice phase ring and route icon; bottom half locks to a two-button split (`Mute` | `Stop`) while transcript history lives on a separate horizontal pager page (`HorizontalPager`).
   - **Precedent:** Braun BN0032 dial geometry and Teenage Engineering PO-33 two-zone split.
   - **Risk:** Separating captions/transcript onto a second swipe page hides what Hermes just said during hands-busy turns and adds horizontal-swipe conflict against Wear OS swipe-to-dismiss.
   - **First step:** Wire `HorizontalPager` inside `SwipeToDismissBox` with custom edge-swipe thresholds.

### The Safe One I'm Refusing

**Refused:** A generic glowing center orb floating in empty space above two generic pill buttons, or shrinking `:app`'s chat bubbles (`UserBubble` / `AssistantBubble`) onto a dark circle.

**Why it is flat:** Glowing gradient orbs waste AMOLED power and clash with Diaktor's hairline Instrument Deck aesthetic (`docs/DESIGN.md` §2). Shrunken chat bubbles lose horizontal measure inside a `135.7.dp`–`160.5.dp` inscribed square, clip at the round corners, and bury Stop/Barge-In controls off-screen.

### Pick

**Direction:** **Crown Chronometer** (keeping `TimeText` and `PositionIndicator` curved perimeter discipline from Bezel-Edge Teleprompter).

**Why it wins:**
1. **True Pixel Watch 5 Ergonomics:** Fits `Default | Voice`, the 24-tick state ring, live captions, and the Stop/Barge-In button inside the `192.dp` (`41mm`) initial viewport while giving the rotary crown immediate access to the full transcript and unpair controls.
2. **Design System Continuity:** Reuses Diaktor's exact `Nous (v1.0)` dark OLED tokens, `JetBrains Mono` (`tnum`) telemetry, bubble-less assistant prose (`2.dp` left accent rule), and 24-tick `SpatialVoiceRing` language without importing phone M3 (`material3`) bloat.
3. **One-Screen Clarity:** Keeps swipe-to-dismiss unobstructed (no competing horizontal pagers) and makes `ScalingLazyColumn` rotary scrolling deterministic in both `WearDevices.SMALL_ROUND` and `WearDevices.LARGE_ROUND`.

---

## Part 2: Pixel Watch 5 Ergonomics & Round-Bezel Geometry

### 2.1 Target Viewport & Inscribed Safe Zones

| Device Class | Preview Spec | Physical Diameter | Inscribed Square (`0.7071 * D`) | Top `TimeText` Clearance | Bottom Chin Clearance | Horizontal Content Pad |
|---|---|---|---|---|---|---|
| **Pixel Watch 5 (41mm)** | `WearDevices.SMALL_ROUND` | `192.dp` (`384 px`) | `135.7.dp` | `26.dp` | `22.dp` | `10.dp` (header/footer), `8.dp` (`ScalingLazyColumn` items) |
| **Pixel Watch 5 (45mm)** | `WearDevices.LARGE_ROUND` | `227.dp` (`454 px`) | `160.5.dp` | `28.dp` | `24.dp` | `14.dp` (header/footer), `10.dp` (`ScalingLazyColumn` items) |

- **Circular Chord Rule:** Rectangular or pill controls placed within `28.dp` of the top or bottom pole MUST NOT exceed `132.dp` width on `SMALL_ROUND` (`156.dp` on `LARGE_ROUND`) so rounded corners never clip under the bezel mask.
- **Equatorial Band:** Controls spanning wider (`up to 172.dp` on `SMALL_ROUND`, `199.dp` on `LARGE_ROUND`) are restricted to the center vertical band (`y` between `25%` and `75%` of screen height) or hosted inside `ScalingLazyColumn` where Wear Compose auto-scaling narrows rows as they approach the poles.

### 2.2 Touch-Target Minimums & Accessibility

1. **48.dp Floor:** Every tappable control (`wear_profile_toggle`, `wear_stop_button`, `wear_approval_yes_button`, `wear_approval_no_button`, `wear_new_chat_button`, `wear_unpair_button`, mute button, pairing chips) MUST resolve to `>= 48.dp` height and `>= 48.dp` width (or `defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)`).
2. **Primary Voice Target:** `wear_voice_state_ring` is `88.dp x 88.dp` on `SMALL_ROUND` and `104.dp x 104.dp` on `LARGE_ROUND`, providing an eyes-free center hit zone.
3. **Adjacent Button Separation:** Minimum `8.dp` gap between adjacent `48.dp+` buttons (`Allow` / `Deny`, `Mute` / `Stop`) so gloved or moving wrist taps never misfire across buttons.
4. **Semantics & TalkBack:**
   - Every icon-only button carries explicit `contentDescription` (no `null` on interactive buttons).
   - `wear_live_caption` sets `semantics { liveRegion = LiveRegionMode.Polite }`.
   - `wear_profile_toggle` announces state (`"Active profile: Default"` / `"Active profile: Voice"`, plus `disabled()` when `isProfileLocked == true`).
5. **Reduced Motion:** Respect `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (`LocalReducedMotion`): disable pulsing breath, orbital arcs, and RMS tick bounce; swap to crisp `2.dp` -> `4.dp` ring stroke thickness and `100.ms` opacity fades.

---

## Part 3: Dark-First AMOLED Palette (Diaktor `Nous v1.0` Parity)

`:wear` runs **dark-first exclusively** on `#000000` true black OLED so the Pixel Watch 5 domed bezel disappears seamlessly into the canvas and minimizes display power during active voice turns.

All tokens match `BuiltinSkins.nous` + `SkinToColorScheme.applyPureBlackOled` (`docs/DESIGN.md` §3.4–3.6), with muted text and outline tokens contrast-verified via `mobile-android-design/scripts/contrast_check.py` (WCAG 2.2 AA `>= 4.5:1` for text, `>= 3.0:1` for UI borders/rings):

| Token Role | Hex | Usage on `:wear` | Verified Contrast |
|---|---|---|---|
| `background` / `surface` | `#000000` | Full-bleed AMOLED canvas, Tile background, Overlay scrim | Base canvas |
| `surfaceContainerLow` | `#0D1117` | Inactive profile pill half, subtle inset input container | Base step (`lum 0.005`) |
| `surfaceContainer` | `#161B22` | User caption strip, transcript rows, secondary chips, Approval command box | Tonal step |
| `surfaceContainerHigh` | `#1D2E4F` | Selected `Default` / `Voice` pill segment, focused button fill | Active pill fill |
| `onBackground` / `onSurface` | `#E6EDF3` | Primary captions, headings, transcript text | `17.77:1` on `#000000`, `14.64:1` on `#161B22`, `11.42:1` on `#1D2E4F` |
| `onSurfaceVariant` | `#9198A1` | Metadata, `YOU` / `HERMES` labels, route badge, timestamps (`tnum`) | `7.21:1` on `#000000`, `5.94:1` on `#161B22`, `4.63:1` on `#1D2E4F` (boosted from `#7D8590` which scores `3.62:1` on `#1D2E4F`) |
| `primary` | `#4A84FE` | Nous Blue: `LISTENING` ring, primary CTAs, Tile launch pill, `2.dp` streaming bar | `6.02:1` on `#000000`, `4.96:1` on `#161B22` |
| `onPrimary` | `#0B0D12` | Text & icons inside `#4A84FE` filled buttons/chips | `5.57:1` on `#4A84FE` |
| `secondary` | `#79C0FF` | Nous Ice: `userSpeakingNow` active ring, Tile active profile header | `10.80:1` on `#000000`, `8.89:1` on `#161B22` |
| `onSecondary` | `#0B0D12` | Text inside `#79C0FF` accents | `9.99:1` on `#79C0FF` |
| `thinking` | `#BC8CFF` | `THINKING` orbital ring arc, active tool pill (`┊ terminal`) | `8.33:1` on `#000000`, `6.86:1` on `#161B22` |
| `ok` | `#3FB950` | `SPEAKING` ring & wave ticks, paired status dot, `Allow` approval fill | `8.27:1` on `#000000`, `6.81:1` on `#161B22` |
| `onOk` | `#0B0D12` | Text & check icon inside `#3FB950` `Allow` button | `7.65:1` on `#3FB950` |
| `okContainer` | `#0E2414` | Detected phone host hint pill | `13.87:1` (`#E6EDF3`), `6.45:1` (`#3FB950`) |
| `warn` | `#D29922` | Approval top accent rule, reconnecting indicator, 45s idle warning, rate limit | `8.32:1` on `#000000`, `6.85:1` on `#161B22` |
| `warnContainer` | `#261D09` | Reconnecting / rate-limit / Privacy Curtain banner fill | `14.08:1` (`#E6EDF3`), `6.59:1` (`#D29922`) |
| `error` | `#FF6B65` | `ERROR` / `AuthRevoked` ring, unpair border, validation error text | `7.54:1` on `#000000`, `6.21:1` on `#161B22` |
| `errorContainer` | `#2D1618` | `Stop / Barge-In` button fill, `Deny` approval fill, `Host & Unpair` chip | `14.34:1` (`#E6EDF3`) |
| `onErrorContainer` | `#FF857D` | `Stop` / `Deny` label & icon inside `#2D1618` | `7.18:1` on `#2D1618` |
| `outline` | `#5E6773` (on `#000000`) / `#6E7681` (on `#161B22`) | Interactive ring baseline, button hairlines, pill dividers (boosted from `#30363D` `1.72:1`) | `3.66:1` on `#000000`, `3.77:1` on `#161B22` (clears 3.0:1 UI floor) |

*Note on Pure Black Glow Discipline:* Do NOT draw wide soft radial blur gradients behind the voice ring on `#000000`. Use crisp `1.5.dp`–`3.5.dp` vector strokes and radial ticks so pixels outside the stroke stay truly off (`#000000`).

---

## Part 4: Typography, Spacing & Shape Tokens

### 4.1 Fonts

- **`HermesSans`:** `FontFamily.SansSerif` (Wear OS Roboto / system sans) for live captions, labels, and button copy.
- **`HermesMono`:** Bundle `jetbrains_mono_regular.ttf`, `jetbrains_mono_medium.ttf`, and `jetbrains_mono_bold.ttf` in `wear/src/main/res/font/` (identical to `app/src/main/res/font/`). Set `fontFeatureSettings = "tnum"` on every `HermesMono` style.

### 4.2 Wear Type Scale

| Role | Family | Size / Line Height | Weight | Tracking | Wear Usage |
|---|---|---|---|---|---|
| `wearTitle` | `HermesSans` | `16.sp` / `20.sp` | `SemiBold` | `0.sp` | Onboarding titles, Approval header |
| `wearCaption` | `HermesSans` | `15.sp` / `20.sp` | `Normal` | `0.1.sp` | Live streaming assistant reply (`wear_live_caption`) |
| `wearBody` | `HermesSans` | `13.sp` / `18.sp` | `Normal` | `0.15.sp` | Transcript turns, secondary descriptions |
| `wearButton` | `HermesSans` | `13.sp` / `16.sp` | `Medium` | `0.1.sp` | `48.dp+` pill/dialog button labels (`Default`, `Voice`, `Allow`, `Deny`) |
| `wearMonoBody` | `HermesMono` | `12.sp` / `16.sp` | `Normal` | `0.sp` | Approval commands/paths, pair code input, host URL (`tnum`) |
| `wearMonoLabel` | `HermesMono` | `11.sp` / `14.sp` | `Medium` | `0.3.sp` | Ring state label (`LISTENING`), `TimeText`, audio route badge, timers (`tnum`) |
| `wearMicro` | `HermesMono` | `10.sp` / `13.sp` | `Medium` | `0.4.sp` | `YOU` / `HERMES` turn prefix, active tool chip (`tnum`) |

### 4.3 Spacing & Shape Tokens

| Token | Value | Usage |
|---|---|---|
| `wearSpaceXs` | `4.dp` | Icon-to-label gap, micro label vertical offset |
| `wearSpaceSm` | `8.dp` | Gap between adjacent `48.dp` buttons, `ScalingLazyColumn` vertical item spacing |
| `wearSpaceMd` | `12.dp` | Card internal padding, section spacing |
| `wearCardRadius` | `16.dp` | Approval command box, user turn strip, confirmation card |
| `wearPillRadius` | `CircleShape` (`50%`) | 2-way profile pill, action chips, Stop/Mute circular controls |
| `wearHairline` | `1.dp` | Borders (`outline`) and `2.dp` left rule on active assistant turns |

---

## Part 5: Rotary Crown & Haptic Behavior

### 5.1 Rotary Input Contract (Wear Compose `1.4.1`)

1. **Every Scrollable Surface Uses `ScalingLazyColumn` + Native Rotary Modifier:**
   - Attach `val focusRequester = rememberActiveFocusRequester()` (from `androidx.wear.compose.foundation.rememberActiveFocusRequester` in `1.4.1`) or `FocusRequester` + `RequestFocusOnResume`, combined with:
     ```kotlin
     Modifier
         .rotaryScrollable(
             behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
             focusRequester = focusRequester,
         )
     ```
   - `MainVoiceScreen` (`wear_transcript_list`), `ApprovalOverlay` (when command text exceeds 3 lines), and `WearPairingScreen` (manual form) MUST each own their own `ScalingLazyListState` and request focus when mounted as the top route/overlay so rotating the Pixel Watch 5 crown never stalls on an unmounted background list.
2. **Position Indicator:** Always pass `positionIndicator = { PositionIndicator(scalingLazyListState = listState) }` to `androidx.wear.compose.material.Scaffold` on every scrollable screen.
3. **Auto-Scroll Guard on Live Transcript:** While the user has scrolled down into history (`listState.centerItemIndex > 1`), incoming `userCaption` / `assistantCaption` streaming deltas MUST NOT yank scroll position away from the user. Keep index `0..2` pinned at the top on new voice launch (`animateScrollToItem(0)` only on session start or profile switch).
4. **Screen-On & Crown Wake:** Keep `FLAG_KEEP_SCREEN_ON` (via `KeepScreenAwake(isActive)`) only while `VoicePhase` is `CONNECTING`, `LISTENING`, `THINKING`, or `SPEAKING` (not when `IDLE` or `ERROR`, preserving OLED lifespan and battery).

### 5.2 Haptic Choreography (`HapticFeedback` / `Vibrator`)

| Trigger | Haptic Pattern | Purpose |
|---|---|---|
| Profile pill toggled (`Default <-> Voice`) | Single crisp click (`Confirm` / `TextHandleMove`) | Confirms isolated session switch without looking |
| Voice turn start (`IDLE -> LISTENING`) | Short rising double-tick | Confirms watch mic is live |
| Utterance sent / tap-to-interrupt barge-in | Single sharp click | Confirms `<20 ms` TTS flush |
| TTS reply completes (`SPEAKING -> IDLE/LISTENING`) | Soft subtle tick | Essential feedback in `CAPTIONS_ONLY` mode |
| `WearPendingApproval` arrives | Double medium pulse | Draws wrist gaze to Approval Overlay |
| `45s` idle auto-stop or `AuthRevoked` (`4401`) | Long low buzz (`Reject`) | Signals mic closed / disconnected |

---

## Part 6: Watch Surface Specifications

### 6.1 Main Voice Screen (`MainVoiceScreen.kt`)

**Root Chrome:** `androidx.wear.compose.material.Scaffold` with:
- `timeText = { TimeText(modifier = Modifier.scrollAway(listState)) }`
- `vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) }`
- `positionIndicator = { PositionIndicator(scalingLazyListState = listState) }`

**Initial Viewport (`index 0..2`, visible without scrolling on both `192.dp` and `227.dp`):**

```
       ╭───────── 19:22 ─────────╮   <- TimeText (26dp top curve)
      ╱     ● BT_AUDIO            ╲  <- Status dot + AudioRouteBadge (11sp)
     │   [  Default  |  Voice  ]   │ <- wear_profile_toggle (48dp H x 152dp W)
     │                             │
     │        ╭─ 24 ticks ─╮       │
     │       │   LISTENING  │      │ <- wear_voice_state_ring (88dp / 104dp)
     │        ╰────────────╯       │
     │  ┃ Streaming reply text...  │ <- wear_live_caption (2dp left rule)
      ╲    [ Mute ]   [ ■ Stop ]  ╱  <- 48dp+ transport row (wear_stop_button)
       ╰───── scroll: history ───╯   <- Crown scroll reveals transcript + footer
```

1. **Status Strip + 2-Way Profile Pill (`wear_profile_toggle`):**
   - Micro status line centered above the pill: `6.dp` connection dot (`#3FB950` connected, `#D29922` reconnecting, `#FF6B65` offline) + `4.dp` gap + `WearAudioRouteBadge` icon (`12.dp`) & short label (`"BT"` / `"SPK"` / `"CAPTIONS"`, `wearMicro`, `#9198A1`).
   - 2-way segmented pill (`Modifier.defaultMinSize(minHeight = 48.dp).widthIn(max = 156.dp)`, `CircleShape`, `#0D1117` track, `1.dp` `#5E6773` outline):
     - Left half: `"Default"` (`WearVoiceProfile.DEFAULT`)
     - Right half: `"Voice"` (`WearVoiceProfile.VOICE`)
     - Active segment: `#1D2E4F` background, `1.5.dp` `#4A84FE` inner border, `#E6EDF3` `SemiBold` text.
     - Inactive segment: transparent on `#0D1117`, `#9198A1` `Medium` text.
     - If `isProfileLocked == true` (profile-scoped token): append `12.dp` lock glyph next to active label, dim inactive option to `0.4f` alpha, disable click (`semantics { disabled() }`).
2. **Chronometer State Ring (`wear_voice_state_ring`):**
   - `88.dp` diameter (`SMALL_ROUND`) / `104.dp` diameter (`LARGE_ROUND`), centered horizontally.
   - Procedural Compose `Canvas` (24 radial instrument tick marks around ring circumference + `2.5.dp`–`3.5.dp` primary ring stroke, zero outer blur glow):
     - `IDLE`: `#5E6773` `2.dp` ring, centered `Mic` icon (`#E6EDF3`), `"TAP"` (`wearMicro`). Tap starts `HermesVoiceService` (`ACTION_START_VOICE`, requesting `RECORD_AUDIO` first if ungranted).
     - `CONNECTING` / `ROTATING`: `#4A84FE` `95°` rotating arc, `"SYNC"`.
     - `LISTENING` (`userSpeakingNow == false`): `#4A84FE` `3.dp` ring gently breathing (`±2.dp`), ticks tracking ambient `inputRms`, centered `"LISTENING"` (`wearMicro`, `#79C0FF`).
     - `LISTENING` (`userSpeakingNow == true`): `#79C0FF` `3.5.dp` ring + extended ticks, centered `"SEND"` (`wearMicro`, `#E6EDF3`). Tap calls `sendCurrentUtteranceNow()`.
     - `THINKING`: dual opposing rotating arcs in `#BC8CFF`, centered `"THINK"` + single active tool chip below ring (`┊ <toolName>`, `11.sp` `HermesMono`, `#BC8CFF`). Tap interrupts.
     - `SPEAKING`: `#3FB950` `3.5.dp` ring + wave-modulated 24 ticks from `outputRms`, centered `"SPEAK"`. Tap triggers `<20 ms` barge-in (`interruptSpeaking()`).
     - `MUTED`: dashed `#5E6773` ring + `MicOff` (`#9198A1`). Tap unmutes.
     - `ERROR` / `AuthRevoked`: `#FF6B65` `2.5.dp` ring + `ErrorOutline` + `"RETRY"` (or `"RE-PAIR"` on `4401`).
3. **Live Caption Stream (`wear_live_caption`):**
   - Bubble-less Instrument Deck prose (`widthIn(max = 164.dp)` on `SMALL_ROUND`, `188.dp` on `LARGE_ROUND`, `liveRegion = LiveRegionMode.Polite`).
   - While user speaks (`userCaption.isNotBlank()`): single `#9198A1` line prefixed `"YOU "` (`wearMicro`).
   - While assistant streams (`assistantCaption.isNotBlank()`): `2.dp` vertical left accent rule (`#4A84FE` during `THINKING`, `#3FB950` during `SPEAKING`) + `wearCaption` (`15.sp`/`20.sp`, `#E6EDF3`, max 3 lines in header slot with smooth expansion inside transcript below).
   - If `privacyCurtainActive == true`: compact `#261D09` pill (`12.dp` radius, `1.dp` `#D29922` border) reading `"Secret required on phone/desktop"` + `48.dp` `"Resume Mic"` button (`exitPrivacyCurtain()`).
4. **Transport Action Row (`wear_stop_button`):**
   - Centered `Row(horizontalArrangement = Arrangement.spacedBy(8.dp))`:
   - When voice session is active (`isActive == true`):
     - **Mute (`48.dp x 48.dp` circle):** `#161B22` (`Mic`) / `#2D1618` (`MicOff`), `1.dp` `#5E6773` border.
     - **Stop / Barge-In (`wear_stop_button`, `48.dp x 48.dp` on small / `52.dp x 52.dp` on large):** `#2D1618` fill, `#FF6B65` `1.dp` border, `#FF857D` Stop square icon. Stops `HermesVoiceService` (`ACTION_STOP_VOICE`).
   - When `IDLE` or `ERROR`:
     - Show compact `"Talk"` / `"New"` pill (`48.dp` height) or omit mute so the ring stays dominant.
5. **Rotary-Scrollable Transcript & Footer (`ScalingLazyColumn` items `3..N`):**
   - **Transcript Turns (`WearTranscriptTurn`, bounded 40 turns for `activeProfile`):**
     - `USER` turn: `#161B22` surface, `12.dp` radius, `padding(horizontal = 10.dp, vertical = 8.dp)`, `"YOU"` micro-label (`#9198A1`) + `wearBody` (`#E6EDF3`).
     - `ASSISTANT` turn: `#000000` background, `2.dp` left `#4A84FE` accent bar (`padding(start = 8.dp)`), `"HERMES"` micro-label (`#79C0FF`) + `wearBody` (`#E6EDF3`).
     - Empty state (0 turns): centered `#9198A1` `wearBody` `"Tap the ring to start a <Default|Voice> turn."`
   - **Footer Action Chips (always reachable via crown scroll at bottom):**
     - `wear_new_chat_button`: full-width `Chip` (`minHeight = 48.dp`, `#161B22`, `1.dp` `#6E7681` border), label `"New Chat"`.
     - `wear_unpair_button`: full-width `Chip` (`minHeight = 48.dp`, `#2D1618`, `1.dp` `#FF6B65` border, `#FF857D` text), label `"Host & Unpair"`. Tapping opens a compact Wear confirmation overlay (`"Unpair <serverName>?"`, `Cancel` `48.dp` / `Unpair` `48.dp`).

---

### 6.2 Server Approval Overlay (`ApprovalOverlay.kt`)

Renders as a full-screen modal layer (`testTag = "wear_approval_overlay"`) over `MainVoiceScreen` whenever a Lane A `WearPendingApproval` is active (or when a staged phone overwrite confirmation is pending per `WAVE8_WEAR_SPEC.md` D6.5.4).

```
       ╭───────── 19:22 ─────────╮
      ╱    [Shield] APPROVE       ╲   <- #D29922 top rule + tool badge
     │      terminal               │
     │  ┌───────────────────────┐  │
     │  │ git status --short    │  │  <- #161B22 mono box (crown scrollable)
     │  └───────────────────────┘  │
     │  [ ✕ Deny ]   [ ✓ Allow ]   │  <- 48dp+ side-by-side (8dp gap)
      ╲   Say "Allow once" / "Deny"╱  <- shown only if unlocked & voice live
       ╰─────────────────────────╯
```

- **Surface & Header:** `#000000` background with a `3.dp` top curved/horizontal `#D29922` amber interlock bar. Header shows `Shield` (`16.dp`, `#D29922`) + `"APPROVE"` (`wearMonoLabel`, `#D29922`) + `toolName` monospace pill (`#261D09` fill, `#E6EDF3` text, e.g., `terminal`).
- **Command / Payload Box:** `#161B22` surface, `16.dp` corner radius, `1.dp` `#6E7681` border, `padding(10.dp)`. Renders `command.ifBlank { description }` in `wearMonoBody` (`12.sp` `JetBrains Mono`, `#E6EDF3`). Hosted inside `ScalingLazyColumn` (or vertical scroll with `PositionIndicator`) so multi-line commands scroll cleanly via crown without pushing buttons off-screen.
- **Sticky / Safe-Chord Yes/No Bar (`8.dp` gap, `widthIn(max = 168.dp)` on `SMALL_ROUND`, `196.dp` on `LARGE_ROUND`):**
  - **Deny (`wear_approval_no_button`):** `Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)`, `#2D1618` fill, `1.dp` `#FF6B65` border, `#FF857D` icon + `"Deny"` (`wearButton`, `maxLines = 1`). Settles `"deny"`.
  - **Allow (`wear_approval_yes_button`):** `Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)`, `#3FB950` fill, `#0B0D12` check icon + `"Allow"` (`wearButton`, `SemiBold`, `maxLines = 1`). Settles `"once"` / `"allow_once"`. Never exposes `"always"`.
- **Spoken Hint:** Displayed in `10.sp` `#9198A1` below buttons **only** when voice is active and `!isDeviceLocked` (`"Say \"Allow once\" or \"Deny\""`).
- **Overwrite Consent Variant:** Reuses the exact same modal layout for Data Layer host-replacement consent: header `"REPLACE HOST?"` (`#4A84FE`), body `"Switch from <oldHost> to <newHost>?"`, actions `"Keep"` (`#2D1618`) and `"Replace"` (`#4A84FE` / `#0B0D12`).

---

### 6.3 Pairing / Onboarding Screen (`WearPairingScreen.kt`)

Entry screen when `activeServerId == null`. Two states inside `Scaffold` (`TimeText`, `PositionIndicator`):

#### State A: Waiting for Phone Handoff (Default)
- **Visual Anchor:** Centered `64.dp` dashed/pulsing `#4A84FE` watch-phone link ring with `Watch` / `Link` glyph (`#79C0FF`).
- **Title & Copy:** `"Connect Watch"` (`wearTitle`, `#E6EDF3`) + `"On phone: Diaktor → Send to Watch"` (`wearBody`, `#9198A1`, centered, `maxWidth = 152.dp`).
- **Host Hint Pill (when `PATH_HOST_HINT` `DataItem` is present):** Compact `#0E2414` pill (`1.dp` `#3FB950` border) showing `"Host ready: <serverName>"` (`wearMonoLabel`, `#E6EDF3`).
- **Manual Fallback CTA:** `Chip` (`minHeight = 48.dp`, `#161B22` fill, `1.dp` `#4A84FE` border), label `"Pair Manually"` -> switches to State B.

#### State B: Manual Pair-Code Entry (`ScalingLazyColumn`, rotary-scrollable)
1. **Header:** `"Manual Pair"` (`wearTitle`) + `"Run hermes mobile pair"` (`wearMonoLabel`, `#9198A1`).
2. **Host URL Field (`minHeight = 48.dp`):** Pre-populated with **`https://hermesapi.snakepit.us`** (`PRESET_HOST_URL`). Renders inside `#161B22` `16.dp`-radius field (`wearMonoBody`, `#E6EDF3`, `1.dp` `#6E7681` border; taps open Wear system keyboard / dictation). Include a compact `"Use snakepit.us"` reset chip (`48.dp`) if edited away from preset.
3. **Pair Code Field (`minHeight = 48.dp`):** Uppercase `HermesMono` (`15.sp`, `letterSpacing = 1.2.sp`), placeholder `"ABCD-EFGH"`, `autoCorrect = false`, `KeyboardType.Ascii`.
4. **Conditional LAN HTTP Toggle:** Shown **only** when Host URL begins with `http://` and resolves to RFC1918 / Tailscale CGNAT (`100.64.0.0/10`): `ToggleChip` (`minHeight = 48.dp`, `"Allow local HTTP"`). Public `http://` URLs show inline `#FF6B65` error `"Use https:// for public hosts"` and keep submit disabled.
5. **Primary Action (`minHeight = 48.dp`):** Filled `#4A84FE` pill (`#0B0D12` `SemiBold` text `"Pair Watch"`). Shows inline `CircularProgressIndicator` (`18.dp`, `#0B0D12`) while redeeming.
6. **Error / Rate-Limit Banner:** `#261D09` (`warn`) or `#2D1618` (`error`) card (`12.dp` radius): e.g. `"Retry in 42s"` (never auto-retries).

---

### 6.4 Wear Tile & Watch Face Complication

#### Wear Tile (`DiaktorVoiceTileService`, `tiles:1.4.1` + `protolayout-material:1.2.1`)

- **Palette (`Colors`):** `primary = 0xFF4A84FE`, `onPrimary = 0xFF0B0D12`, `surface = 0xFF161B22`, `onSurface = 0xFFE6EDF3`, background `#FF000000`.
- **Layout (`PrimaryLayout`):**
  1. **Primary Label (Top):** `"DIAKTOR · DEFAULT"` or `"DIAKTOR · VOICE"` (`11.sp` uppercase, `0xFF79C0FF`), reflecting persisted `WearPreferencesStore.activeProfile`.
  2. **Center Hero Chip / Circular Button (`minHeight = 56.dp`):** Filled `#4A84FE` pill/circle (`#0B0D12` mic vector + `"Tap to Talk"`, `14.sp` `Medium`), clickable `LaunchAction` targeting `WearMainActivity` with `EXTRA_PROFILE = activeProfile.wireName` (starts chained turn immediately on tap).
  3. **Secondary Chip (Bottom, `48.dp` height):** `#161B22` surface chip (`#E6EDF3` text `"Use Voice"` when active is `Default`, or `"Use Default"` when active is `Voice`) launching `WearMainActivity` directly into the alternate profile.
  4. **Unpaired State:** Single centered `#4A84FE` button `"Pair Diaktor"` launching `WearMainActivity` to Onboarding.

#### Watch Face Complication (`DiaktorVoiceComplicationService`, `watchface-complications-data-source-ktx:1.2.1`)

- **Supported Types:** `SHORT_TEXT`, `SMALL_IMAGE`, `MONOCHROMATIC_IMAGE`.
- **Iconography:** Reuse Diaktor's 3-ribbon monochrome winged glyph (`ic_launcher_monochrome` / `ic_qs_diaktor` path data) as a monochromatic `Icon` (`createWithResource`) with zero baked-in tint so Wear OS Watch Face Format applies the user's active watch-face accent color cleanly.
- **`SHORT_TEXT` Payload:**
  - `text`: `"Voice"` when `activeProfile == WearVoiceProfile.VOICE`, `"Hermes"` when `WearVoiceProfile.DEFAULT`.
  - `title`: `"Diaktor"`.
  - `monochromaticImage`: Diaktor 3-ribbon monochrome glyph.
  - `tapAction`: `PendingIntent.getActivity(...)` launching `WearMainActivity` with `ACTION_START_WATCH_VOICE`.
- **`SMALL_IMAGE` / `MONOCHROMATIC_IMAGE` Payload:** Diaktor 3-ribbon monochrome glyph + `tapAction` (`ACTION_START_WATCH_VOICE`).
- **Ongoing Activity Chip (`wear-ongoing:1.1.0`):** While `HermesVoiceService` is active, bind an `OngoingActivity` displaying `"Diaktor · <Listening|Thinking|Speaking>"` + `ACTION_START_WATCH_VOICE` / `FLAG_ACTIVITY_SINGLE_TOP` return intent so users can jump straight back from the watch face in one tap.

---

## Part 7: Implementation Checklist for `:wear` (`t_6de08201`)

- [ ] Pure `#000000` AMOLED `WearHermesTheme` using exact tokens in Part 3 (zero `androidx.compose.material3` imports in `:wear`).
- [ ] Bundle `jetbrains_mono_{regular,medium,bold}.ttf` in `wear/src/main/res/font/` for `HermesMono` (`tnum`).
- [ ] All mandatory `testTag`s present: `wear_profile_toggle`, `wear_voice_state_ring`, `wear_live_caption`, `wear_transcript_list`, `wear_new_chat_button`, `wear_unpair_button`, `wear_stop_button`, `wear_approval_overlay`, `wear_approval_yes_button`, `wear_approval_no_button`.
- [ ] Every clickable control meets `>= 48.dp` min dimension and sits inside safe chord bounds for `WearDevices.SMALL_ROUND` (`192.dp`) and `WearDevices.LARGE_ROUND` (`227.dp`).
- [ ] Every scrollable surface wires `ScalingLazyColumn` + `rotaryScrollable` + `FocusRequester` + `PositionIndicator` + `TimeText`.
- [ ] `ReducedMotion` collapses ring pulses/orbits to crisp static stroke swaps (`2.dp` -> `4.dp`).
