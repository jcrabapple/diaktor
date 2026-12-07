# Diaktor

**Diaktor** (*Διάκτορος*, the messenger) is a native Android client for [Hermes Agent](https://github.com/NousResearch/hermes-agent), built with Kotlin, Jetpack Compose, Material 3, and a full JSON-RPC WebSocket + REST protocol stack.

It brings your self-hosted Hermes Agent profiles, live voice conversations, streaming tool execution, approval prompts, and host control plane to Android — with a **FOSS-first build** (zero Google Play Services dependencies) alongside an optional Play flavor.

---

## Features

### Real-Time Streaming Chat & Multi-Bot Rooms
- **Instrument Deck timeline**: Bubble-less assistant prose with full-width Markdown, monospace code blocks (`JetBrains Mono`), copy actions, **TeX Math** (`$...$`, `$$...$$`, `\(...\)`, `\[...\]` with currency-safe parsing), isolated offline **`::preview` / Mermaid / SVG / HTML report** cards (expandable fullscreen, zero external network loads), **Unread Watermark** ("New messages" divider with open-at-unread), and subtle skeleton loading.
- **Hosted Multi-Bot Group Rooms (`groups.*`)**: Create rooms with 2–6 Hermes bots (`open`, `lead`, or `mention-only` routing), `@mention` autocomplete (`@everyone` + member handles), live member activity pills, pending task approval/retry/discard cards, bounded-discussion Continue banner, inline attachments, and room settings (rename, purpose, notes, lead bot, disband).
- **Interactive Q&A & Approvals**: Full `clarify.request` / `clarify.respond` support (single-question and multi-question batch cards with single-tap choices or custom answers) alongside Lane A tool approvals.
- **Turn Editing & Queue Control**: Edit (`prompt.replace_queued`) or steer (`prompt.steer_queued`) queued messages while a turn is running, plus **Edit & Resend** on sent user prompts and **Regenerate** on assistant replies (both guarded by explicit turn-truncation confirmation).
- **Passage actions & side-tasks**:
  - Highlight any span in an assistant reply or tool output to **Comment** (batches numbered review chips into one prompt), **Explain**, or **Ask Aside (`/btw`)** in a dismissible inline card without cluttering the main transcript.
  - Run background tasks with **`/bg <prompt>`** (`prompt.background`) rendered as dismissible side-task cards updated live on `background.complete`.
- **Message reactions**: Compact quick-action pills on finished replies (`Got it`, `Continue`, `Verify`, `Explain`, mapped to standard emoji via `message.react`) plus agent-sent emoji badges on user prompts.
- **Tool & reasoning telemetry**: Smooth spring-animated tool-call streaming → grouped pill collapse, configurable thinking and tool-call verbosity/layout modes, inline unified diffs, live streaming progress strips, live keyed gateway notice banners (`notification.show` / `notification.clear`), and a **Goal / Loop / Heartbeat control strip & sheet** (`session.control.*` with Pause, Resume, Unwait, Stop, Clear, and sub-goal editing).
- **Power-user composer & Model Picker**: `/slash` command completion (usage-ranked), `@path` workspace completion, image attachments & clipboard paste, **long-paste auto-collapse to `paste.txt`** (>3,000 chars), **auto-continuing Markdown lists**, optional mic-hide toggle for narrow screens, persistent per-session drafts, queued sends, and offline outbox recovery. The **Model Picker** includes **Fast Mode**, per-model remembered `(reasoningEffort, fastMode)` presets, ranked fuzzy search, and live **Provider Quota & Plan** bars (`session.account_usage`).
- **Bot Profiles, Projects & Session Management**:
  - **Full Bot CRUD**: Create, clone, edit (`SOUL.md`, description, default model/provider), upload/crop 256×256 square PNG avatars, start fresh Bot Chats, or delete bots right from the drawer.
  - **Projects & Workspace Filtering**: Horizontal Project filter chips (`All Projects` + host projects + `New`), New/Rename/Delete Project dialogs, and **Move to Project…** (`session.workspace.move`) per session.
  - **Session drawer**: Top **"Needs You"** priority section (pending approvals, clarifies, failed routines), swipe-right to pin/unpin, swipe-left to archive with Undo, cron-generated runs kept out of the main Chats list, canonical Bot Chat resolution, in-chat search, inline `MEDIA:` image/file viewer, message branching, session compression, context window & token usage breakdown, **Smart Start**, and **Smart Replies** (via the community Next Prompt plugin).

### Voice-First & Audio
- **Dual voice engine**: Direct full-duplex **Gemini Live** audio (`BidiGenerateContentConstrained`) with automatic fallback to **Hermes Chained Streaming** (WebSocket STT/TTS with HTTP fallback).
- **Voice Stage**: 3-state Morphing Live Dock (text composer → active mini bar → dark-first Full-Screen Voice Stage), hands-free VAD with configurable speed presets, push-to-talk, barge-in interruption, harmonic earcons, live tool activity pills, and spoken approvals.
- **Composer Dictation & Read Aloud**: One-tap inline voice dictation and background `MediaSession` Read Aloud playback with pause/resume controls.

### Workspace & Host Control Plane
- **Command Center**: Live subagent inspection (tail, steer, interrupt) and background process management.
- **Files, Git Write Ops & Shadow Rollback**: Browse, create, inline-edit, delete, and upload workspace files (`/api/files/upload-stream`), create directories (`mkdir`), switch active session working directory (`session.cwd.set`), run full **Git write operations** (stage, unstage, discard with confirm, commit, commit & push, push, switch branches, create PR) alongside unified diffs, and browse/diff/restore **Hermes Shadow Checkpoints** (`rollback.list`, `rollback.diff`, `rollback.restore`) even in non-git directories.
- **Searchable Host Config & Env Editor**: Inspect and edit host settings grouped by schema category (`GET /api/config/schema`, `PUT /api/config`), edit raw `config.yaml` behind an overwrite confirmation dialog, and rotate or delete per-profile `.env` API keys (masked at rest and redacted from logs).
- **Cron Jobs & Runs Inbox**: Author and schedule cron jobs alongside a dedicated **Runs Inbox** (grouped by day with unread badges, All/Failures/per-job filters, and one-tap **Ask about this** or **Continue its chat** triage actions).
- **Control Plane**: Kanban boards & tasks, Skill Markdown editor & Skill Hub search/install, MCP server toggles/testing, Plugin management, Memory provider status/reset, Starmap knowledge graph, Usage Analytics (with live provider quota & spend bars), Host Logs viewer, and Connection Diagnostics (with Android 16 local-network, `/api/ws` reverse-proxy, and `4401`/`4403` guidance).

### Approvals, Privacy & Security
- **Two-lane interruption handling**:
  - **Lane A** (`approval`, `clarify`): Persisted to Room for recovery across reconnects; actionable in-app or directly from Android notification shade actions.
  - **Lane B** (`sudo`, `secret`, `vault.*`): Strictly volatile in memory behind an opaque privacy curtain — never written to SQLite, logs, or preferences.
- **Credential & transport security**:
  - Bearer tokens, rotating refresh tokens, Cloudflare Access tokens, and imported mTLS client certificates are encrypted at rest with **Android Keystore AES-256-GCM** (bound to `serverId` via AAD) and zeroed from memory immediately after encrypt/decrypt.
  - Per-server **mTLS client certificates** (`.p12`/`.pfx`) and **Cloudflare Access** (`CF-Access-Client-Id` / `CF-Access-Client-Secret`) headers applied to both REST calls and `/api/ws` upgrades.
  - Automatic **RFC 8252 refresh-token rotation** (`POST /auth/native/refresh`) with single-flight concurrency so sessions stay signed in across app restarts and 12-hour access-token expiry windows.
  - Strict multi-address failover across LAN, Tailscale, and HTTPS origins on transport/timeout failures only — never silently hiding `401`/`403` auth denials or TLS certificate pin mismatches.
  - `android:allowBackup="false"`, `usesCleartextTraffic="false"`, strict `3xx` redirect refusal on authenticated calls, SPKI SHA-256 certificate pinning for self-signed TLS hosts, and explicit opt-in guardrails for private LAN/Tailscale HTTP.
- **Encrypted Settings & Profile Backup**: Passphrase-encrypted export/import of server profiles (URLs, SPKI pins, nicknames) and client preferences via Android Storage Access Framework (**PBKDF2-HMAC-SHA256 + AES-256-GCM**), with pre-restore diff preview and Undo — always excluding bearer tokens, refresh tokens, and mTLS private keys.
- **Device lock**: Optional biometric **App Lock** and per-profile **Profile Lock**.

### Android OS Integration, Notifications & Theming
- **Android Digital Assistant (`VoiceInteractionService`)**: Register Diaktor as your device's default assist app (`ACTION_ASSIST` / power-button hold / corner swipe) to summon an edge-glow overlay card directly into Gemini Live voice or quick chat.
- **Android 16+ Live Update Notifications**: Ongoing promoted `Notification.ProgressStyle` progress chip (`POST_PROMOTED_NOTIFICATIONS`) during long background turns on Android 16+ (cleanly falling back on Android 9–15 and handing off to completion/approval alerts).
- **Native entry points**: Android Share Sheet & Direct Share targets, Home-screen widget, Quick Settings tile, and dynamic launcher shortcuts.
- **Decoupled Notification Channels**: Separate Android channels and independent toggles for **Live Chat Replies** (default **On**) vs. **Scheduled Cron Runs** (`Off` / `Failures` / `All`, default **Off**), enforced on both push and background WebSocket events so scheduled routines never drown out live chat alerts.
- **End-to-end encrypted push**: P-256 WebPush decryption via **UnifiedPush** (`foss` flavor) or **FCM** (`play` flavor).
- **Expressive UI, High-Contrast & Skins**: Adaptive Material 3 Expressive / One UI styling (`Auto` / `Expressive` / `One UI`) with tactile haptics, unified swatch palette featuring **Tokyo Night**, **Catppuccin Mocha**, 9 classic Hermes skins, **4 WCAG AAA High-Contrast themes** (`HC Obsidian`, `HC Cobalt`, `HC Amber`, `HC Emerald`), server-synced skins, Android 12+ Material You dynamic color, **Pure-Black OLED** (`#000000`) backdrop, and **Flat / No-Glow** toggle — all validated through an automatic contrast gate.

---

## Connecting to Hermes Agent

Diaktor supports four ways to connect to your Hermes host (over **Tailscale**, **HTTPS**, **Hermes Cloud**, or **private LAN**):

1. **Browser Sign-In (SSO / Nous OAuth PKCE)** — Opens an Android Custom Tab with an RFC 8252 S256 PKCE + `127.0.0.1:<port>` loopback redirect listener (`/auth/native/authorize` → `/auth/native/token`), including a one-tap **Hermes Cloud (Nous)** preset.
2. **Username & Password** — Works with both mobile-enabled pairing endpoints (`POST /api/auth/pair/password`) and stock Hermes dashboard authentication (RFC 8252 PKCE flow with automatic token renewal via `/auth/native/refresh`).
3. **QR Code Scan** — Scan a `hermes://pair` QR code using `CameraX` + `zxing-cpp` (fully open-source, no ML Kit).
4. **Manual Pairing Code** — Enter your host URL, pairing code, and optional SPKI SHA-256 pin directly.

> **Tip:** If your Hermes host uses `dashboard.basic_auth`, set `dashboard.basic_auth.secret` (or `HERMES_DASHBOARD_BASIC_AUTH_SECRET`) so issued sessions and refresh tokens remain valid across gateway restarts.

---

## Architecture

Diaktor is organized into four Gradle modules:

| Module | Responsibility |
| --- | --- |
| `:app` | Jetpack Compose UI (`InstrumentDeckShell`, Home, Chat, Group Rooms, Voice Stage, Workspace, Control Plane, Host Config, Bot Editor), `HermesShellViewModel`, Keystore token & mTLS/CF-Access stores, OIDC PKCE loopback auth, PBKDF2/AES-GCM SAF backup codec, App Lock, decoupled chat/cron & Android 16 Live Update notifications, OS integrations (Digital Assistant, widget, tile, share sheet, shortcuts), and `foss`/`play` push flavors. |
| `:core:protocol` | Ktor + OkHttp REST client, multiplexed JSON-RPC 2.0 WebSocket client (`/api/ws`), `gateway.ping` heartbeat with Doze grace handling, `session.events.since` replay cursor & deduplication, `groups.*`, `profiles.*`, `projects.*`, `clarify.*`, `prompt.replace_queued`/`steer_queued`, git write & file mutation routes, host config/env routes, `session.account_usage`, `/btw`, `/bg`, `session.control.*`, `rollback.*`, `message.react`, RFC 8252 auth & token refresh, mTLS + Cloudflare Access + LAN/TLS security policy, and secret redaction. |
| `:core:database` | Room 2.7 + Bundled SQLite storage for servers, profiles, sessions, timeline history, pending approvals, and outbound queue, paired with `LiveTimelineOverlay` delta coalescing and `DatabaseSecretGuard`. |
| `:core:audio` | Gemini Live WebSocket audio client, chained streaming STT/TTS, `AudioRecord`/`AudioTrack` 16 kHz / 24 kHz PCM pipeline, VAD, barge-in, earcons, dictation, and `MediaSession` Read Aloud service. |

---

## Building & Testing

### Prerequisites
- **JDK 17+**
- **Android SDK** with `compileSdk = 35` (`minSdk = 28`, Android 9+)
- Set `sdk.dir` in `local.properties` (or `ANDROID_HOME` in your environment)

### Build APKs

```bash
# FOSS flavor (UnifiedPush, zero Play Services) — recommended
./gradlew :app:assembleFossDebug

# Play flavor (FCM)
./gradlew :app:assemblePlayDebug
```

Debug APKs are written to `app/build/outputs/apk/<flavor>/debug/`.

### Install to a Connected Device

```bash
adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
```

### Run Unit Tests

```bash
# Protocol, auth, security redchecks, and WebSocket replay tests
./gradlew :core:protocol:test

# Room schema, migration, overlay coalescing, and secret-guard tests
./gradlew :core:database:testDebugUnitTest

# Voice, audio pipeline, and Read Aloud tests
./gradlew :core:audio:testDebugUnitTest

# App ViewModel, Keystore, security, OS integration, and Compose UI tests
./gradlew :app:testFossDebugUnitTest
```

---

## Documentation

- [Design System & UI Contract](docs/DESIGN.md) — Instrument Deck visual language, Material 3 skin token mapping, contrast invariants, and navigation layout.
- [Creative Direction](docs/creative/DIRECTION-hermes-android.md) — Aesthetic principles and interaction patterns.
- [Backend Protocol Spec](docs/specs/WAVE1_BACKEND_SPEC.md) & [Android Architecture Spec](docs/specs/WAVE2_ANDROID_SPEC.md) — Wire contracts, replay semantics, and security boundaries.
