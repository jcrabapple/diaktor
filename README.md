# Diaktor

**Diaktor** (*Διάκτορος*, the messenger) is a native Android client for [Hermes Agent](https://github.com/NousResearch/hermes-agent), built with Kotlin, Jetpack Compose, Material 3, and a full JSON-RPC WebSocket + REST protocol stack.

It brings your self-hosted Hermes Agent profiles, live voice conversations, streaming tool execution, approval prompts, and host control plane to Android — with a **FOSS-first build** (zero Google Play Services dependencies) alongside an optional Play flavor.

---

## Features

### Real-Time Streaming Chat
- **Instrument Deck timeline**: Bubble-less assistant prose with full-width Markdown, monospace code blocks (`JetBrains Mono`), copy actions, **Unread Watermark** ("New messages" divider with open-at-unread), and subtle skeleton loading.
- **Passage actions & side-tasks**:
  - Highlight any span in an assistant reply or tool output to **Comment** (batches numbered review chips into one prompt), **Explain**, or **Ask Aside (`/btw`)** in a dismissible inline card without cluttering the main transcript.
  - Run background tasks with **`/bg <prompt>`** (`prompt.background`) rendered as dismissible side-task cards updated live on `background.complete`.
- **Message reactions**: Compact quick-action pills on finished replies (`Got it`, `Continue`, `Verify`, `Explain`, mapped to standard emoji via `message.react`) plus agent-sent emoji badges on user prompts.
- **Tool & reasoning telemetry**: Configurable thinking and tool-call verbosity and layout modes, inline unified diffs, live streaming progress strips, and a **Goal / Loop / Heartbeat control strip & sheet** (`session.control.*` with Pause, Resume, Unwait, Stop, Clear, and sub-goal editing).
- **Power-user composer**: `/slash` command completion (usage-ranked), `@path` workspace completion, image attachments & clipboard paste, **long-paste auto-collapse to `paste.txt`** (>3,000 chars), **auto-continuing Markdown lists**, optional mic-hide toggle for narrow screens, persistent per-session drafts, queued sends, and offline outbox recovery.
- **Session management & drawer**: Multi-profile Bot Roster with a top **"Needs You"** priority section (pending approvals, clarifies, failed routines), swipe-right to pin/unpin, swipe-left to archive with Undo, cron-generated runs kept out of the main Chats list, canonical Bot Chat resolution, in-chat search, inline `MEDIA:` image/file viewer, message branching, session compression, context window & token usage breakdown, **Smart Start**, and **Smart Replies** (via the community Next Prompt plugin).

### Voice-First & Audio
- **Dual voice engine**: Direct full-duplex **Gemini Live** audio (`BidiGenerateContentConstrained`) with automatic fallback to **Hermes Chained Streaming** (WebSocket STT/TTS with HTTP fallback).
- **Voice Stage**: 3-state Morphing Live Dock (text composer → active mini bar → dark-first Full-Screen Voice Stage), hands-free VAD with configurable speed presets, push-to-talk, barge-in interruption, harmonic earcons, live tool activity pills, and spoken approvals.
- **Composer Dictation & Read Aloud**: One-tap inline voice dictation and background `MediaSession` Read Aloud playback with pause/resume controls.

### Workspace & Host Control Plane
- **Command Center**: Live subagent inspection (tail, steer, interrupt) and background process management.
- **Files, Git & Shadow Rollback**: Browse host workspace files, preview code, inspect `git status` and unified diffs, and browse/diff/restore **Hermes Shadow Checkpoints** (`rollback.list`, `rollback.diff`, `rollback.restore`) even in non-git directories.
- **Cron Jobs & Runs Inbox**: Author and schedule cron jobs alongside a dedicated **Runs Inbox** (grouped by day with unread badges, All/Failures/per-job filters, and one-tap **Ask about this** or **Continue its chat** triage actions).
- **Control Plane**: Kanban boards & tasks, Skill Markdown editor & Skill Hub search/install, MCP server toggles/testing, Plugin management, Memory provider status/reset, Starmap knowledge graph, Usage Analytics, Host Logs viewer, and Connection Diagnostics (with Android 16 local-network, `/api/ws` reverse-proxy, and `4401`/`4403` guidance).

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
- **Native entry points**: Android Share Sheet & Direct Share targets, Home-screen widget, Quick Settings tile, and dynamic launcher shortcuts.
- **Decoupled Notification Channels**: Separate Android channels and independent toggles for **Live Chat Replies** (default **On**) vs. **Scheduled Cron Runs** (`Off` / `Failures` / `All`, default **Off**), enforced on both push and background WebSocket events so scheduled routines never drown out live chat alerts.
- **End-to-end encrypted push**: P-256 WebPush decryption via **UnifiedPush** (`foss` flavor) or **FCM** (`play` flavor).
- **Skins & Dynamic Color**: **Tokyo Night** (default), **Catppuccin Mocha**, 9 classic Hermes skins, server-synced skins, Android 12+ Material You dynamic color, **Pure-Black OLED** (`#000000`) backdrop, and **Flat / No-Glow** toggle — all validated through an automatic WCAG 2.2 AA contrast gate.

---

## Connecting to Hermes Agent

Diaktor supports three ways to connect to your Hermes host (over **Tailscale**, **HTTPS**, or **private LAN**):

1. **Username & Password** — Works with both mobile-enabled pairing endpoints (`POST /api/auth/pair/password`) and stock Hermes dashboard authentication (RFC 8252 PKCE flow via `/auth/native/authorize` → `/auth/password-login` → `/auth/native/token`, with automatic token renewal via `/auth/native/refresh`).
2. **QR Code Scan** — Scan a `hermes://pair` QR code using `CameraX` + `zxing-cpp` (fully open-source, no ML Kit).
3. **Manual Pairing Code** — Enter your host URL, pairing code, and optional SPKI SHA-256 pin directly.

> **Tip:** If your Hermes host uses `dashboard.basic_auth`, set `dashboard.basic_auth.secret` (or `HERMES_DASHBOARD_BASIC_AUTH_SECRET`) so issued sessions and refresh tokens remain valid across gateway restarts.

---

## Architecture

Diaktor is organized into four Gradle modules:

| Module | Responsibility |
| --- | --- |
| `:app` | Jetpack Compose UI (`InstrumentDeckShell`, Home, Chat, Voice Stage, Workspace, Control Plane), `HermesShellViewModel`, Keystore token & mTLS/CF-Access stores, PBKDF2/AES-GCM SAF backup codec, App Lock, decoupled chat/cron notifications, OS integrations (widget, tile, share sheet, shortcuts), and `foss`/`play` push flavors. |
| `:core:protocol` | Ktor + OkHttp REST client, multiplexed JSON-RPC 2.0 WebSocket client (`/api/ws`), `gateway.ping` heartbeat with Doze grace handling, `session.events.since` replay cursor & deduplication, `/btw`, `/bg`, `session.control.*`, `rollback.*`, `message.react`, RFC 8252 auth & token refresh, mTLS + Cloudflare Access + LAN/TLS security policy, and secret redaction. |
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
