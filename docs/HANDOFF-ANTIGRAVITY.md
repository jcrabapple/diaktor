# Hermes Agent Android App — Handoff to Antigravity

**Handoff Point:** End of **Wave 2** (verified PASS across Wave 1 backend, Creative/Design spec, and Wave 2 Android `:core:protocol` + `:core:database` + security hardening).
**Date:** 2026-11-26
**Authoritative Plan:** `/home/jason/Documents/Obsidian Vault/Projects/Hermes Agent Android App - Plan.md`
**Kanban Board:** `hermes-android` (all 10 Wave 1 + Wave 2 tasks `done`, 0 open tasks; Wave 3 not queued).

---

## 1. Repositories, Branches & Verified Commits

| Repo / Worktree | Path | Branch | Verified HEAD | Role & Cleanliness |
|---|---|---|---|---|
| **Android client** | `/home/jason/projects/hermes-android` | `main` | `8949f7737488ef5146d0e940030a592af226084d` (code) + this handoff doc commit | Active Android multi-module codebase. **No git remote configured.** Clean working tree. |
| **Backend worktree** | `/home/jason/projects/hermes-agent-wave1` | `feat/android-wave1` | `55f102372baf30022564d6ed96e5109fd0cb4dfa` | Isolated git worktree branched from `v0.23.4` (`8fc0374447`). Holds Wave 1 backend changes (`40 files, +5777/-55`). Clean working tree. |
| **Live Hermes install** | `/var/home/jason/.hermes/hermes-agent` | detached `8fc0374447` (`v0.23.4`) | `8fc0374447` | Untouched production/local Hermes agent install. Do **not** develop directly here. |

### Commit History in `hermes-android` (Oldest -> Newest)
1. `23dcd9b` — `chore: baseline v0 prototype before Wave 2 multi-module rewrite`
2. `2b4dc6c` — `docs: creative direction and pinned DESIGN.md` (`DESIGN-SPEC`, `t_fa3717cd`)
3. `29485fa` — `docs: Wave 1 backend specification (D1-Dn)` (`W1-SPEC`, `t_c84965ca`)
4. `670bc65` — `fixtures: export Wave 1 canonical wire fixtures` (`W1B-VOICE-WS`, `t_f7d3bfa3`)
5. `a432ed7` — `W2 spec: Android :core:protocol and :core:database specification` (`W2-SPEC`, `t_cdd55ec9`)
6. `dc83bc1` — `W2A protocol: split multi-module Gradle graph and implement :core:protocol` (`W2A`, `t_b3fa6a7d`)
7. `9f27d8f` — `W2B database: implement Room 2.7.2 HermesDatabase v2, StateFlow delta overlay, and security guards` (`W2B`, `t_c25c37a3`)
8. `8949f77` — `W2 fix: enforce validated 0..k SPKI pin chain linkage and adversarial red-checks` (`W2-FIX1`, `t_c6750a5d` -> `W2-REVIEW` `t_a5d002f6` **PASS**)

---

## 2. Authoritative Specs & Reference Files (Read First)

Precedence order for implementation:
1. `/home/jason/projects/hermes-android/docs/specs/WAVE2_ANDROID_SPEC.md` (518 lines — binding `:core:protocol`, `:core:database`, and `:app` security/version contracts)
2. `/home/jason/projects/hermes-android/docs/specs/WAVE1_BACKEND_SPEC.md` (540 lines — binding backend D1–D13 contracts)
3. `/home/jason/projects/hermes-android/docs/DESIGN.md` (468 lines) + `/home/jason/projects/hermes-android/docs/creative/DIRECTION-hermes-android.md` (52 lines — **Instrument Deck** visual direction, bubble-less assistant prose, 3-state Live Dock, `<600dp` vs `>=600dp` adaptive chrome, 9 skin-to-M3 mappings, Lane A/B interruptions)
4. `/home/jason/Documents/Obsidian Vault/Projects/Hermes Agent Android App - Plan.md` (master plan for Waves 1–5B)
5. `/home/jason/projects/hermes-android/fixtures/wave1/*.json` (8 canonical JSON fixtures generated from backend Pydantic models via `hermes-agent-wave1/scripts/gen_wave1_fixtures.py`)

---

## 3. What Is Complete & Independently Verified

### Wave 1 Backend (`hermes-agent-wave1` @ `55f102372b`) — `W1-REVIEW` PASS
- **1A Auth & Device Pairing (`06e5c3647b`):**
  - Revocable device-token store (`hermes_cli/dashboard_auth/mobile_tokens.py`, `0600` atomic writes, salted HMAC tokens `hm_<dev>_<secret>`, 8-char single-use `pair_code` with 60–900s TTL, rate limit 5/IP lockout 900s + 20 global).
  - `MobileTokenProvider` (`supports_token = True`) wired into `token_auth.py` and `ws_tickets.py` (30s single-use `/api/auth/ws-ticket`) with `profile_scope` isolation (`"host"` vs profile-bound).
  - Endpoints: `POST /api/auth/pair` (exact-path in `PUBLIC_API_PATHS`), `POST /api/auth/ws-ticket`, `PUT /api/auth/devices/{device_id}/push`, `DELETE /api/auth/devices/{device_id}`.
  - CLI: `hermes mobile pair` / `hermes mobile revoke` (`hermes_cli/subcommands/mobile.py`), QR payload `hermes://pair?...`, `server_id` from `install_identity.py`.
- **1B Voice Live Token, Unified History & Cross-Profile Activity (`55f102372b`):**
  - `tools/voice_gemini_live.py` + `POST /api/audio/gemini-live/token?profile=<name>`: resolves `GEMINI_API_KEY`/`GOOGLE_API_KEY` inside profile `secret_scope` (raw key never leaves server); mints `uses: 1` `v1beta/auth_tokens` with explicit `fieldMask` locking `model`, `generationConfig`, `systemInstruction`, `tools`, `inputAudioTranscription`, `outputAudioTranscription`, `contextWindowCompression` while leaving `sessionResumption` unlocked.
  - `voice.transcript.append` (`tui_gateway/contracts/canonical.py` `extra="forbid"`, `gateway/session_controls.py`, `gateway/session_authority.py`, `persistence/sqlite/conversation/_store/voice_transcript.py`): `session:submit` + ownership gated, restricted to `user`/`assistant` roles, appends to both SQLite and warm `AIAgent`, maintains alternation, idempotently deduplicates on `(session_id, client_turn_id)`, and omits prior voice turns from `voice_context` on `prompt.submit`.
  - `profiles.activity` (`tui_gateway/contracts/events.py`, `tui_gateway/change_watcher.py`): metadata-only counters routed strictly to `host_scoped` connections or the owning profile's bound transports.
  - `scripts/gen_wave1_fixtures.py`: exports and validates 8 canonical fixtures under `hermes-android/fixtures/wave1/`:
    `auth_pair.json`, `gateway.ready.json`, `gemini_live_token.json`, `profiles.activity.json`, `prompt.submit.json`, `server_requests.json`, `session.events.since.json`, `voice.transcript.append.json`.
- **Wave 1 Gate Evidence (`t_575b766e`):** `gen_gateway_contracts.py` 0 diff; `gen_wave1_fixtures.py --check` 8/8 valid; `scripts/check` 22 ok, 0 blocking (1 pre-existing advisory HX012 at `gateway/session_prompt_hooks.py:136`); `run_tests.sh` (`HERMES_TEST_FILE_TIMEOUT=1500 -j 5`) 966 passed, 0 failed, 3 skipped. Note: on a fresh checkout, `scripts/hermes-python` requires `HERMES_RUNTIME_DIR=/home/jason/.hermes/tools`.

### Wave 2 Android (`hermes-android` @ `8949f77`) — `W2-REVIEW` PASS
- **Gradle & Toolchain (`gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`):**
  - Acyclic 3-module split: `:core:protocol` (`org.jetbrains.kotlin.jvm`), `:core:database` (`com.android.library`), `:app` (`com.android.application` depending on both).
  - Pinned toolchain: Gradle `8.9`, AGP `8.7.0`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, `compileSdk = 35`, `minSdk = 28`, `targetSdk = 35`, `jvmTarget = 17`.
  - **Version lock warning:** Do **not** bump Ktor from `3.0.3` to `3.1.0` without upgrading Kotlin (`3.1.0` requires Kotlin `2.1.10`). Room is `2.7.2` + `androidx.sqlite:sqlite-bundled:2.5.2` (plus `sqlite-bundled-jvm:2.5.2` for host JVM unit tests).
- **`:core:protocol` (`core/protocol/src/main/kotlin/com/hermes/android/protocol/`):**
  - `HermesJson.kt`: `ignoreUnknownKeys = true`, `explicitNulls = false`, `encodeDefaults = true`, `isLenient = false`, `coerceInputValues = true`.
  - `model/*`: Full Wave 1 contract DTOs (`AuthAndAudioModels.kt`, `GatewayEvent.kt`, `GatewayRpcModels.kt`, `JsonRpcModels.kt`, `ServerRequestModels.kt`), sealed `GatewayEvent` with lossless `GatewayEvent.Unknown` fallback preserving `seq`, and `toString()` redaction on credentials/tickets/Gemini tokens/Lane B values.
  - `auth/DeviceCredentialStore.kt`: Pure JVM credential store contract.
  - `pairing/PairUriParser.kt`: Parses `hermes://pair?...`; explicitly rejects any `access_token` query parameter.
  - `security/LanSecurityPolicy.kt` & `SecretRedactor.kt`: Rejects `http://`/`ws://` unless `allowInsecureLan == true` AND target is RFC1918 (`10/8`, `172.16/12`, `192.168/16`) or Tailscale CGNAT (`100.64/10`), enforced both pre-dial and **post-DNS** via `LanCleartextInterceptor`.
  - `network/HermesOkHttpFactory.kt` & `EndpointProber.kt`:
    - Unconditional `followRedirects(false)` and `followSslRedirects(false)`.
    - Hardened `SpkiChainValidator` + `SpkiPinningTrustManager` + `PinnedEndpointHostnameVerifier` (`8949f77`): validates either `rawChain[0]` pin match or cryptographically verified `0..k` chain linkage (`issuerX500Principal`, `basicConstraints >= depth`, `keyCertSign`, `child.verify(issuer.publicKey)`), integrated with system `X509TrustManager` and OkHttp `CertificatePinner`. Unlinked `[attackerLeaf, pinnedCert]` chains fail TLS handshake (`SSLHandshakeException`).
  - `client/HermesRestClient.kt`: `pair` (parses `429 Retry-After`, never auto-retries), `mintWsTicket`, `mintGeminiLiveToken`, `registerPush`, `revokeDevice`, `probeHealth`; raises `AuthException.DeviceRevoked` on `401`.
  - `ws/JsonRpcRequestChannel.kt`, `ws/JsonRpcGatewayClient.kt`, `ws/ReplayCursorTracker.kt`: `/api/ws` auth strictly via `Sec-WebSocket-Protocol: hermes-gateway-v1, hermes-gateway-ticket.<ticket>`, `client.capabilities`, `20s/45s` `gateway.ping` heartbeat with late-tick grace, `REPLAY_CURSOR_MAX = 256` LRU, `replayHold` barrier during `session.events.since`, `open_requests` hydration, `SessionReplayGap` on `snapshot_required` or epoch shift, `512` inbound / `256` outbound bounded queues, exponential backoff with jitter, and immediate `AuthRevoked` stop on WS `4401`.
- **`:core:database` (`core/database/src/main/java/com/hermes/android/database/`):**
  - `HermesDatabase.kt`: Room `2.7.2` + `BundledSQLiteDriver`, `version = 2`, `exportSchema = true`, `fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)`. Committed schema at `core/database/schemas/com.hermes.android.database.HermesDatabase/2.json`.
  - 7 Entities (`entity/*`) with composite `(serverId, profileName, sessionId)` keys and `CASCADE` FKs:
    `ServerEntity`, `ServerEndpointEntity`, `ProfileEntity`, `SessionEntity`, `TimelineItemEntity`, `PendingServerRequestEntity`, `PendingOutboundActionEntity`.
  - 7 DAOs (`dao/*`) including monotonic epoch-aware `SessionDao.advanceReplayCursor(...)`.
  - `overlay/LiveTimelineOverlay.kt`: `StateFlow` in-memory coalescing for `message.delta`, `reasoning.delta`, `thinking.delta`, and `tool.progress`; zero Room writes per token until `message.interim`, `message.complete`, `tool.complete`, `voice.transcript.append` ack, or `onLifecyclePause`.
  - `security/DatabaseSecretGuard.kt`: Enforces `REDCHECK-D1` at entity/DAO boundary (refuses `sudo`, `secret`, `vault.*` requests and `bearer_token`, `pair_code`, `ws_ticket`, `auth_tokens/` payloads; redacts inline secrets before SQLite writes).
  - `HermesDatabaseStore.kt`: Transactional facade (`observeTimeline(key)` merges committed Room rows + live overlay, `profiles.activity` snapshot dedup).
- **`:app` Security & Compatibility Bridge:**
  - `app/src/main/res/xml/network_security_config.xml`: `<base-config cleartextTrafficPermitted="false" />`.
  - `app/src/main/AndroidManifest.xml`: `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, `android:networkSecurityConfig="@xml/network_security_config"`.
  - `app/src/main/java/com/hermes/android/security/AndroidKeystoreTokenStore.kt`: Keystore `AES/GCM/NoPadding` (`hermes_device_token_v1`) wrapping per-server `bearer_token` inside DataStore `Preferences` (no `security-crypto`).
  - `app/src/main/java/com/hermes/android/data/repository/SettingsRepository.kt`: Legacy plaintext `PASSWORD` storage removed.
  - `app/src/main/java/com/hermes/android/HermesApplication.kt` & `ConversationRepository.kt`: Wires `AndroidKeystoreTokenStore`, `HermesDatabase`, `HermesDatabaseStore`, `GatewaySessionCoordinator` (routes Lane A `approval`/`clarify` to Room and Lane B `sudo`/`secret`/`vault.*` to volatile `activeLaneBPrompt`), and v0 UI compat adapter.
  - **Legacy v0 UI still present in `:app` (to be replaced in Wave 4):** `MainActivity.kt`, `data/api/{HermesApi,Models}.kt`, `data/db/{ConversationEntity,MessageEntity}.kt`, `ui/chat/*`, `ui/history/*`, `ui/settings/*`, `ui/components/*`, `ui/theme/*`, and `Ktor` dependencies in `app/build.gradle.kts`.
- **Wave 2 Gate Evidence (`t_a5d002f6` PASS on `8949f77`):**
  - Command:
    `JAVA_HOME=/home/jason/.jdks/ms-21.0.9 ANDROID_HOME=/home/jason/Android/Sdk ./gradlew :core:protocol:test :core:database:testDebugUnitTest :app:testDebugUnitTest lintDebug assembleDebug --no-daemon --max-workers=1 -Dorg.gradle.parallel=false`
  - Result: **Exit 0**, **35/35 tests passing** (`:core:protocol` 20, `:core:database` 11, `:app` 4; 0 failures/errors/skipped), `lintDebug` 0 errors (`:core:database` 0 warnings, `:app` 115 pre-existing warnings), `assembleDebug` APK built (`sha256: 1c83f4a0822a78823afa8511dd94b8fd3ce402d40ccb40bde0268d6d2884341f`).

---

## 4. Non-Blocking Follow-Ups & Known Caveats

### From Wave 1 Backend Review (`t_575b766e`)
1. **Live WS survives `revoke_device` (`NB2`):** `is_device_active` is checked on ws-ticket mint, WS upgrade, and REST, but `revoke_device` (`mobile_tokens.py:548`) does not proactively kick already-open `/api/ws` sockets. Android mitigates via `4401` halt + local disconnect-on-revoke. Server follow-up: close transports with `auth_identity.user_id == "mobile:<id>"` on revoke.
2. **Pair rate-limiter proxy bucket (`NB3`):** Behind `tailscale serve`, `request.client.host` is shared by the proxy, so 5 bad pair guesses trigger a 15-min lockout for all pairing. Document or add opt-in trusted-proxy config in a later backend pass.
3. **Short utterance dedup (`NB4`):** `dedupe_voice_context` (`gateway/session_surface.py`) checks the whole lineage instead of only turns since the last prompt, which can drop a repeated short utterance (e.g., `"yes"`).
4. **Activity refresh cost (`NB5`):** `refresh_profiles_activity` runs sync SQLite scans on every prompt hook and 1s watcher tick.
5. **Minor hardening (`NB6`) & test assertion (`NB1`):** `mint_gemini_live_token` uses default `urllib` redirect-following + lacks per-device mint rate limiting; `voice.transcript.append` silent dedup ignores mismatched text/role on duplicate `client_turn_id`; `tests/tools/test_voice_gemini_live.py:342` has a disjunctive assertion.

### From Wave 2 Review (`t_a5d002f6`) & Environment Constraints
1. **Private-CA SPKI pinning (`NB-a`, `NB-b`):** If pinning a private non-system CA, the server must send that CA in its TLS chain, and `PinnedEndpointHostnameVerifier` skips SAN checking (enforces host equality + verified signature chain to pinned CA). Leaf SPKI pins are recommended for self-signed LAN setups.
2. **RFC1918/CGNAT runtime coverage (`NB-d`):** Covered by `REDCHECK-P3` unit tests; physical Wi-Fi <-> Tailscale roaming verification happens in Wave 5B.
3. **Physical devices off-limits (`NB-c`):** Never run `adb` device-control commands (shell, install, screencap, etc.) without asking Jason first. Host JVM unit tests use `sqlite-bundled-jvm:2.5.2`; `:core:database:connectedDebugAndroidTest` (Android Bionic JNI `.so`) is deferred to explicit device QA.
4. **Gradle host constraint:** Always pass `--no-daemon --max-workers=1 -Dorg.gradle.parallel=false` with `JAVA_HOME=/home/jason/.jdks/ms-21.0.9` and `ANDROID_HOME=/home/jason/Android/Sdk`, followed by `./gradlew --stop`. Full multi-module Gradle runs take >1 min and can exceed short foreground timeouts.
5. **No git remote:** `~/projects/hermes-android` has no `origin` yet; ask Jason before pushing or creating a remote repo.

---

## 5. Remaining Work for Antigravity (Waves 3 -> 5B)

### Wave 3: `:core:audio` — Gemini Live Pipeline & Foreground Service (`hermes-android`)
*Dependencies satisfied (Wave 1B + Wave 2A).*
- Add `:core:audio` Android library module (`depends on :core:protocol` + `:core:database` if needed for transcript/session coordination; keep acyclic).
- Implement `GeminiLiveSocket`:
  - Connect to `GeminiLiveTokenResponse.wsUrl` (`BidiGenerateContentConstrained`) with `Authorization: Token <ephemeral_token>` header (**never** log or persist the token; zero on close/rotation).
  - Verify real Google Gemini Live wire frames (note: Wave 1 fixtures validated token mint request/response from Pydantic models, not a live Google socket session — validate live `BidiGenerateContentConstrained` setup/audio/toolCall/turnComplete/interrupted/goAway frames against an actual test or official schema during Wave 3).
  - Handle `goAway` / pre-30m `expireTime` rotation via `POST /api/audio/gemini-live/token?profile=...` passing `resumption_handle`.
- Full-duplex PCM pipeline:
  - `AudioRecord` at 16kHz (`VOICE_COMMUNICATION`), hardware `AcousticEchoCanceler` + `NoiseSuppressor`, 1.5s pre-roll ring buffer.
  - `AudioTrack` at 24kHz low-latency decoding base64 `inlineData`, with `<20ms` `pause()`/`flush()`/`play()` barge-in clear on `interrupted` or `toolCallCancellation`.
  - API 31+ `AudioManager.setCommunicationDevice` (`TYPE_BLE_HEADSET`/`TYPE_BLUETOOTH_SCO`) with isolated API 28–30 SCO fallback.
- `HermesVoiceService` (`foregroundServiceType="microphone|mediaPlayback"`):
  - `androidx.core:core-telecom` `CallsManager` + `Notification.CallStyle.forOngoingCall`.
  - `PARTIAL_WAKE_LOCK` + `WIFI_MODE_FULL_LOW_LATENCY` only while live voice is active.
  - Privacy Curtain hook: immediately mute `AudioRecord` and send `audioStreamEnd: true` when Lane B (`secret`, `sudo`, `vault.*`) opens.
- Bridge Gemini Live's 3 coarse tools (`hermes_delegate`, `hermes_status`, `hermes_control`) to `JsonRpcGatewayClient` (`prompt.submit` with `surface = "voice-live"`, `voice_turn = true`), and commit non-delegated spoken turns on `turnComplete`/`interrupted` via `voice.transcript.append` with stable per-turn `client_turn_id` reuse only on exact retries.
- **Wave 3 Gate:** `./gradlew :core:audio:testDebugUnitTest --no-daemon --max-workers=1 -Dorg.gradle.parallel=false` (barge-in flush, `goAway` rotation, `client_turn_id` dedup, Robolectric `CallStyle`/service checks, Privacy Curtain `audioStreamEnd`).

### Wave 4: `:app` Adaptive Shell, Voice Dock, Two-Lane Prompts & Pairing (`hermes-android`)
*Follow `docs/DESIGN.md` and `docs/creative/DIRECTION-hermes-android.md` strictly.*
- Replace legacy v0 `Color.kt`/`Theme.kt`/screens/repos (`HermesApi.kt`, `data/db/*`, `ktor-*` in `:app/build.gradle.kts`).
- Skin-mapped Material 3 `ColorScheme` (`gateway.ready.skin` / `skin.changed`) with WCAG AA 4.5:1 contrast clamping + optional `"System Wallpaper"` dynamic color.
- Adaptive chrome: `<600dp` phone (verified at `320dp` and `390dp` widths) vs `>=600dp` tablet/unfolded (collapsible Navigation Rail + center stage + toggleable Context Pane).
- 3-state Morphing Bottom Live Dock (Text-Ready Composer -> 56dp Active Live Dock outside nav stack -> dark-first Full-Screen Voice Stage) + pinnable `ACTION_START_VOICE_STAGE` homescreen shortcut.
- Canonical `"Bot Chat"` roster resolved dynamically by title via `profiles.list` (never pinned IDs).
- Lane A (`approval`, `clarify`) `CardStack` host above Live Dock (`imePadding`-aware, 48dp+ touch targets) and Lane B (`secret`, `sudo`, `vault.*`) `FLAG_SECURE` Privacy Curtain (zeroing input buffer on WS ack).
- Pairing flow: `CameraX` + `zxing-cpp` QR scanner (`hermes://pair?...`, no Play Services ML Kit) + manual URL/code entry + explicit per-connection `allowInsecureLan` opt-in + offline/reconnecting/gone-session draft rescue banners.
- **Wave 4 Gate:** `./gradlew :core:protocol:test :core:database:testDebugUnitTest :core:audio:testDebugUnitTest :app:testDebugUnitTest lintDebug assembleDebug --no-daemon --max-workers=1 -Dorg.gradle.parallel=false` (Robolectric Compose UI tests at 320dp/390dp, 48dp+ touch targets, `imePadding` clearance, `semantics`, Lane A/B routing, Bot Chat lookup).

### Wave 5A: Session-Attached Workspace (`:app`)
- Workspace Hub shell (phone) and persistent right Context Pane (tablet):
  - `/` slash drawer (`commands.catalog`, `complete.slash`, `slash.exec`), `@` file/context refs, attachments, queued prompts, model/reasoning pill.
  - Command Center / Agent Rail (`subagent.list`, `subagent.tail`, `subagent.steer`, `subagent.interrupt`) with `tabular-nums` timers.
  - Artifacts & Diffs draggable half-to-full sheet with unified diff view & soft-wrap toggle; Files/Git/Terminal previews.

### Wave 5B: Control Plane Surfaces & Encrypted Background Push (`hermes-agent-wave1` + `:app`)
- Starmap (phone default **Focus-and-Neighbors** + 1-tap spatial canvas toggle), Cron, Skills, MCP, Plugins, Memory, Messaging Connectors, Webhooks, Analytics/Billing, global Settings Search.
- Android 14+ `shortService` (3-min cap for active runs awaiting approval).
- Product flavors: `foss` (UnifiedPush default) + optional `play` (FCM), registering P-256 ECDH public key via `PUT /api/auth/devices/{device_id}/push`.
- Server-side RFC 8291 WebPush encrypted notifier in `hermes-agent-wave1` so approval previews never traverse push relays in cleartext, plus physical-device verification (Tailscale Wi-Fi/cellular roaming + Bluetooth headset barge-in, with Jason's approval).
