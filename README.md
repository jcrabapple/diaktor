# Diaktor

**Diaktor** (*Διάκτορος*, the messenger) is a native Android client for [Hermes Agent](https://github.com/NousResearch/hermes-agent), built with Kotlin, Jetpack Compose, Material 3, and a full JSON-RPC WebSocket + REST protocol stack.

It brings your self-hosted Hermes Agent profiles, live voice conversations, streaming tool execution, approval prompts, and host control plane to Android — with a **FOSS-first build** (zero Google Play Services dependencies) alongside an optional Play flavor.

---

## Features

### Real-Time Streaming Chat
- **Instrument Deck timeline**: Bubble-less assistant prose with full-width Markdown, monospace code blocks (`JetBrains Mono`), copy actions, and text selection.
- **Tool & reasoning telemetry**: Configurable thinking and tool-call verbosity and layout modes, inline unified diffs, and live streaming progress strips.
- **Power-user composer**: `/slash` command completion (with usage-ranked suggestions), `@path` workspace completion, clipboard image paste, photo/file attachments, persistent per-session drafts, queued sends, and offline outbox recovery.
- **Session management**: Multi-profile Bot Roster, canonical Bot Chat resolution, in-chat search, inline `MEDIA:` image/file viewer, message branching, session compression, context window & token usage breakdown, **Smart Start**, and **Smart Replies** (via the community Next Prompt plugin).

### Voice-First & Audio
- **Dual voice engine**: Direct full-duplex **Gemini Live** audio (`BidiGenerateContentConstrained`) with automatic fallback to **Hermes Chained Streaming** (WebSocket STT/TTS with HTTP fallback).
- **Voice Stage**: 3-state Morphing Live Dock (text composer → active mini bar → dark-first Full-Screen Voice Stage), hands-free VAD with configurable speed presets, push-to-talk, barge-in interruption, harmonic earcons, live tool activity pills, and spoken approvals.
- **Composer Dictation & Read Aloud**: One-tap inline voice dictation and background `MediaSession` Read Aloud playback with pause/resume controls.

### Workspace & Host Control Plane
- **Command Center**: Live subagent inspection (tail, steer, interrupt) and background process management.
- **Files & Git**: Browse host workspace files, preview code, inspect `git status`, and review unified file diffs.
- **Control Plane**: Kanban boards & tasks, Cron job authoring/scheduling, Skill Markdown editor & Skill Hub search/install, MCP server toggles/testing, Plugin management, Memory provider status/reset, Starmap knowledge graph, Usage Analytics, Host Logs viewer, and Connection Diagnostics.

### Approvals, Privacy & Security
- **Two-lane interruption handling**:
  - **Lane A** (`approval`, `clarify`): Persisted to Room for recovery across reconnects; actionable in-app or directly from Android notification shade actions.
  - **Lane B** (`sudo`, `secret`, `vault.*`): Strictly volatile in memory behind an opaque privacy curtain — never written to SQLite, logs, or preferences.
- **Credential security**:
  - Bearer tokens and rotating refresh tokens are encrypted at rest with **Android Keystore AES-256-GCM** (bound to `serverId` via AAD) and zeroed from memory immediately after encrypt/decrypt.
  - Automatic **RFC 8252 refresh-token rotation** (`POST /auth/native/refresh`) with single-flight concurrency so sessions stay signed in across app restarts and 12-hour access-token expiry windows.
  - `android:allowBackup="false"`, `usesCleartextTraffic="false"`, strict `3xx` redirect refusal on authenticated calls, SPKI SHA-256 certificate pinning for self-signed TLS hosts, and explicit opt-in guardrails for private LAN/Tailscale HTTP.
- **Device lock**: Optional biometric **App Lock** and per-profile **Profile Lock**.

### Android OS Integration & Theming
- **Native entry points**: Android Share Sheet & Direct Share targets, Home-screen widget, Quick Settings tile, and dynamic launcher shortcuts.
- **End-to-end encrypted push**: P-256 WebPush decryption via **UnifiedPush** (`foss` flavor) or **FCM** (`play` flavor).
- **Skins & Dynamic Color**: **Tokyo Night** (default), **Catppuccin Mocha**, 9 classic Hermes skins, server-synced skins, and Android 12+ Material You dynamic color — all validated through an automatic WCAG 2.2 AA contrast gate.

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
| `:app` | Jetpack Compose UI (`InstrumentDeckShell`, Home, Chat, Voice Stage, Workspace, Control Plane), `HermesShellViewModel`, Android Keystore token store, App Lock, OS integrations (widget, tile, share sheet, shortcuts), and `foss`/`play` push flavors. |
| `:core:protocol` | Ktor + OkHttp REST client, multiplexed JSON-RPC 2.0 WebSocket client (`/api/ws`), `gateway.ping` heartbeat with Doze grace handling, `session.events.since` replay cursor & deduplication, RFC 8252 auth & token refresh, LAN/TLS security policy, and secret redaction. |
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
