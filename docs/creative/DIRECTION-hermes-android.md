# Creative Direction: Hermes Agent Android App

**Reading the brief:** Turn a multi-surface remote AI runtime (text, Gemini Live voice, subagents, approvals, secrets, and a skill graph) into a pocket field instrument that works one-handed at 320dp, adapts cleanly to tablets, and accepts live server skins without losing legibility.

**Method:** `first-principles` + `lateral-provocations` (discarding the baseline three defaults: a purple-orb ChatGPT clone with a bottom Voice tab, a green-on-black terminal cosplay app, and translucent glass cards over gradient blobs).

---

## Directions

### 1. Instrument Deck (Grounded)
**Pitch:** A pocket telemetry and voice transceiver built with 1dp hairline dividers, tonal surface steps, tabular numerals, and a three-detent mechanical voice dock.

- **How it works:** Eliminate drop shadows and chat-bubble chrome on assistant output. Differentiate zones solely through Material 3 tonal surface stepping (`surfaceContainerLowest` through `surfaceContainerHighest`) separated by 1dp `outlineVariant` hairlines. Lock all timers, token counts, subagent durations, and diff line gutters to `JetBrains Mono` with `tabular-nums`. The Bottom Live Dock operates like a hardware transport fader with three crisp height detents (Text Composer -> 56dp Mini-Bar -> Full-Screen Voice Stage) mounted outside the navigation stack.
- **Precedent:** Teenage Engineering TP-7 field recorder (detent states, stark readout hierarchy, live tape/waveform ring), Linear's mobile list density, and Garmin Fenix instrument clusters.
- **Risk:** Can read cold or clinical during casual Bot Mode chats unless each skin's `branding.response_label`, `tool_prefix`, and profile avatar are preserved as warm structural accents.
- **First step:** Replace `Color.kt` with a programmatic luminance-clamped M3 tonal generator fed by `SkinPayload`, and strip card shadows from timeline rows in favor of `1.dp` hairline dividers.

### 2. Broadcast Studio / Time-Axis Gutter
**Pitch:** A single continuous vertical time-axis gutter along the left edge uniting spoken Gemini Live turns, tool calls, and subagent forks like tracks in a field recorder.

- **How it works:** Every timeline item anchors to a persistent 20dp left track rail colored by `tool_prefix` and `ui_accent`, with branching vertical lines whenever `hermes_delegate` or a subagent runs in parallel. When Live audio connects, the Active Live Dock acts as an "On-Air" transport strip (`56dp`) that expands upward into a studio teleprompter (scrolling dual captions above a compact acoustic dial and 56dp+ transport pads).
- **Precedent:** Pocket Casts' persistent mini-player expansion, Ferrite Recording Studio's multitrack ruler, and Logic Remote's pinned transport deck.
- **Risk:** A 20dp+ left gutter steals horizontal width on 320dp phones, cramping unified diffs and markdown tables unless the gutter collapses to a 2dp edge rule below 360dp.
- **First step:** Build a root-level `Scaffold` overlay slot outside `NavHost` that holds the `56dp` Live transport bar and drives `AnchoredDraggableState` expansion to the Voice Stage.

### 3. Broadsheet Dispatch
**Pitch:** Treat Hermes output as calm, margin-aligned editorial prose directly on the canvas, paired with a high-contrast glanceable car-mode Voice Stage.

- **How it works:** Remove all card boxes around assistant prose so code blocks, tables, and markdown breathe edge-to-edge on 320dp screens, reserving filled containers strictly for user prompts, tool chips, and interactive Lane A approvals. On the Voice Stage, replace visual telemetry clutter with oversized live captions (`20sp` high-contrast type) above a single breathing acoustic halo that dims immediately when the user interrupts.
- **Precedent:** iA Writer's optical margins and typographic restraint, NYT Cooking's hands-free mode, and Stripe Docs' two-column prose-to-inspector split on tablets (`>= 600dp`).
- **Risk:** Dense operational views (Command Center subagent tails, Starmap nodes, multi-approval queues) feel stylistically disconnected if the app switches abruptly from spacious editorial whitespace to cramped control tables.
- **First step:** Remove `AssistantBubble` background fills from `TimelineItem` composables and adopt a `2.dp` `primary` left rule only on actively streaming assistant turns.

---

## The Safe One I'm Refusing

**Refused:** Dark-navy rounded chat bubbles (`UserBubble` / `AssistantBubble`), a glowing multi-color gradient circle (`GradientStart` -> `GradientEnd` like the v0 `WelcomeScreen.kt`), and a 4-tab bottom navigation bar (`Chat | Voice | Agents | Settings`).

**Why it is flat:** It duplicates every generic AI wrapper on the Play Store, breaks the plan's "no separate Voice tab" constraint, leaves Voice isolated from the active session context, collapses when server-synced skins push unexpected hues (`ares`, `charizard`, `daylight`), and wastes 56-80dp of vertical height plus horizontal bubble margins on 320dp screens.

---

## Pick

**Direction:** **Instrument Deck** (incorporating **Broadsheet Dispatch's** bubble-less assistant prose on the main canvas).

**Why it wins:**
1. **Deterministic Skin Compliance:** Hairline 1dp borders and programmatic M3 tonal stepping map cleanly onto all 9 built-in Hermes skins (`default`, `ares`, `mono`, `slate`, `daylight`, `warm-lightmode`, `poseidon`, `sisyphus`, `charizard`) and any user YAML skin without gradient mud or failed contrast checks.
2. **320dp Survival:** Bubble-less assistant prose gives code blocks, unified diffs, and tool outputs full horizontal width down to 320dp, while compact `tabular-nums` chips keep telemetry scannable without wrapping chaos.
3. **Voice-First Continuity:** The 3-detent Live Dock (`Composer -> 56dp Mini-Bar -> Dark-First Voice Stage`) treats audio as a physical transport layer across every screen in the app rather than a separate mode, while Lane A approvals and the Lane B `FLAG_SECURE` Privacy Curtain read as high-trust hardware interlocks rather than jarring popups.
