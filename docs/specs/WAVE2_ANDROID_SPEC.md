# Wave 2 Android Technical Specification (`projects/hermes-android`)

> **Authority Order:** `WAVE2_ANDROID_SPEC.md > WAVE1_BACKEND_SPEC.md > DESIGN.md > Hermes Agent Android App - Plan.md`
>
> **Status:** Binding specification for Kanban tasks `t_b3fa6a7d` (W2A: Gradle Foundation & `:core:protocol`) and `t_c25c37a3` (W2B: `:core:database`)
> **Target Codebase:** `/home/jason/projects/hermes-android` (branch `main`, base `670bc65`)
> **Backend Reference:** `/home/jason/projects/hermes-agent-wave1` (`feat/android-wave1` @ `55f102372baf30022564d6ed96e5109fd0cb4dfa`, reviewed PASS in `t_575b766e`)
> **Generated:** 2026-11-26 (verified empirically against disk, Gradle caches, and Wave 1 contracts)

---

## 0. Baseline Verification & Wave 1 Review Triage

### 0.1 Verified Android Repo Baseline (`670bc65`)
- **Build toolchain on disk:** Gradle wrapper `8.9` (`gradle/wrapper/gradle-wrapper.properties`), AGP `8.7.0`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, `compileSdk = 35`, `minSdk = 28`, `targetSdk = 35`, `jvmTarget = 17` (`build.gradle.kts`, `app/build.gradle.kts`).
- **Legacy v0 prototype (`:app`):** Single-module Compose app using Ktor `2.3.12` + `CookieJar` password login (`POST /api/auth/login`), SSE (`POST /api/sessions/{id}/chat/stream`), Room `2.6.1` (`AppDatabase` v1: `ConversationEntity`, `MessageEntity`), plain-text `DataStore` (`base_url`, `password`, `selected_model`), and `android:usesCleartextTraffic="true"` + `android:allowBackup="true"` in `app/src/main/AndroidManifest.xml`.
- **Gradle baseline gate status:** A prior 180s foreground check timed out; **W2A MUST run and record the clean baseline Gradle gate** before refactoring (`JAVA_HOME=/home/jason/.jdks/ms-21.0.9 ANDROID_HOME=/home/jason/Android/Sdk ./gradlew testDebugUnitTest lintDebug assembleDebug --no-daemon --max-workers=1 -Dorg.gradle.parallel=false`).

### 0.2 Triage of Wave 1 Reviewer Follow-Ups (`t_575b766e`)
Six non-blocking items were recorded in Wave 1 review. Only items affecting Wave 2 client security or contract behavior are triaged into binding Wave 2 requirements:

| Wave 1 Finding | Affects W2 Client? | Binding Wave 2 Client Decision |
|---|---|---|
| **NB1:** `test_voice_gemini_live.py:342` disjunction assertion | No | Backend test only; no Android change. |
| **NB2:** Live `/api/ws` survives `revoke_device` until disconnect | **Yes (Security)** | 1. Treat WS close `4401` (`auth: ...`) OR REST `401` on `/api/auth/ws-ticket` / `/api/audio/gemini-live/token` as terminal `AuthError.DeviceRevoked`: **halt WS auto-reconnect immediately**, clear in-memory ticket/session state, and surface re-pair prompt.<br>2. When the user initiates unpair/revoke from Android (`DELETE /api/auth/devices/{device_id}`), immediately close the local `/api/ws` socket and wipe the Keystore-encrypted bearer token locally regardless of server close timing. |
| **NB3:** Pair rate-limiter buckets by proxy IP behind `tailscale serve` | **Yes (UX/Error)** | `PairingClient` MUST parse HTTP `429` + `Retry-After` header into `PairFailure.RateLimited(retryAfterSeconds)` and MUST NOT auto-retry `POST /api/auth/pair`. |
| **NB4:** `dedupe_voice_context` drops repeated short utterances matching older lineage turns | Awareness only | Document on `PromptSubmitParams.voiceContext` KDoc for Wave 3 `:core:audio`; no Wave 2 schema change. |
| **NB5:** `profiles.activity` fires on every prompt hook and 1s watcher | **Yes (Perf/DB)** | Deduplicate/coalesce identical `ProfilesActivityPayload` snapshots `(profile, sessionId, unreadCount, openRequestCount, pendingRequestKinds)` in memory before writing `ProfileEntity` to Room. |
| **NB6:** Gemini `urllib` redirects / unlimited token mint / `client_turn_id` mismatch silent dedup | **Yes (Security/Idempotency)** | 1. Preserve `followRedirects(false)` and `followSslRedirects(false)` on `OkHttpClient` so `Authorization: Bearer` never leaks across 3xx redirects.<br>2. Generate a fresh UUID/monotonic `client_turn_id` per distinct voice turn; only reuse an existing `client_turn_id` when retrying the **exact unchanged `(sessionId, role, text)`** payload. |

---

## 1. Wave 2 Module Graph & Ownership

### 1.1 Module Topology (Acyclic DAG)

```
                    +-------------------+
                    |       :app        |  (com.android.application)
                    |  UI + Android     |
                    |  Keystore/Manifest|
                    +---------+---------+
                              |
              +---------------+---------------+
              |                               |
              v                               v
    +-------------------+           +-------------------+
    |  :core:protocol   |           |  :core:database   |
    |  (kotlin("jvm"))  |           | (android.library) |
    |  Ktor 3, OkHttp,  |           |  Room 2.7.2 +     |
    |  JSON-RPC, Replay |           |  sqlite-bundled   |
    +-------------------+           +-------------------+
              ^
              | (Wave 3)
    +-------------------+
    |    :core:audio    |
    +-------------------+
```

### 1.2 Dependency Directions & Ownership Rules
1. **`:core:protocol` (`org.jetbrains.kotlin.jvm` + `org.jetbrains.kotlin.plugin.serialization`):**
   - **Pure JVM module** — MUST NOT depend on `android.*`, AndroidX, Room, or `:core:database`.
   - Owns:
     - All Wave 1 wire models (`auth_pair`, `gemini_live_token`, `gateway.ready`, `profiles.activity`, `profiles.list`, `voice.transcript.append`, `prompt.submit`, `session.events.since`, `server_requests`, `session.*`, `client.capabilities`, `gateway.ping`).
     - `HermesJson` (`Json` configuration) and `hermes://pair?...` URI parser.
     - Security policies in pure JVM: `LanSecurityPolicy` (RFC1918 + CGNAT `100.64.0.0/10` cleartext guard), `SpkiPinConfig` + `OkHttp` `CertificatePinner` / `AllowInsecureLanInterceptor` / no-redirect `OkHttpClient` builder.
     - `DeviceCredentialStore` interface (implemented in `:app` via Android Keystore + DataStore).
     - `HermesRestClient` (pairing, WS ticket mint, push registration, device revoke, Gemini Live token mint, endpoint probing).
     - `JsonRpcGatewayClient` & `JsonRpcRequestChannel` (Ktor `3.0.3` WebSocket over OkHttp, `Sec-WebSocket-Protocol` subprotocol auth, frame demux, multiplexed request correlation, `gateway.ping` heartbeat, `session.events.since` replay + `replayHold` barrier, bounded backpressure, reconnect backoff).
     - `OutboundRequestQueue` / idempotent submission coordinator contract.
2. **`:core:database` (`com.android.library` + `com.google.devtools.ksp` + `androidx.room`):**
   - **Sibling leaf module** — MUST NOT depend on `:core:protocol` or `:app` (keeps SQLite schema decoupled from Ktor/OkHttp wire churn and allows independent unit testing).
   - Owns:
     - `HermesDatabase` (`RoomDatabase`, `BundledSQLiteDriver`, `exportSchema = true`, `version = 2`, `fallbackToDestructiveMigrationFrom(1)`).
     - Entities: `ServerEntity`, `ServerEndpointEntity`, `ProfileEntity`, `SessionEntity`, `TimelineItemEntity`, `PendingServerRequestEntity`, `PendingOutboundActionEntity`.
     - DAOs + `HermesDatabaseStore` repository facade.
     - `LiveTimelineOverlay` (`StateFlow` delta coalescing so `message.delta` / `reasoning.delta` never write Room per-token).
     - Secret-exclusion enforcement at entity/DAO boundary (refuses Lane B requests, bearer tokens, pair codes, Gemini tokens).
3. **`:app` (`com.android.application`):**
   - Depends on `project(":core:protocol")` and `project(":core:database")`.
   - Owns:
     - `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`) and `AndroidManifest.xml` (`android:allowBackup="false"`, `android:networkSecurityConfig="@xml/network_security_config"`).
     - `AndroidKeystoreTokenStore` implementing `:core:protocol`'s `DeviceCredentialStore` (`java.security.KeyStore` `"AndroidKeyStore"` `AES/GCM/NoPadding` + `DataStore<Preferences>`).
     - Thin `GatewaySessionCoordinator` bridging `:core:protocol` events/responses into `:core:database` (`HermesDatabaseStore` + `LiveTimelineOverlay`).
     - Existing v0 UI screens/ViewModels (`ChatViewModel`, `SettingsViewModel`, `HistoryViewModel`), preserved compilable behind thin compatibility adapters until Wave 4 replaces the UI shell per `docs/DESIGN.md`.

---

## 2. Wire Models & Serialization Compatibility (`:core:protocol`)

All wire models live in package `com.hermes.android.protocol.model` and MUST round-trip the committed golden JSON files in `fixtures/wave1/*.json`.

### 2.1 `HermesJson` Configuration (Binding)

```kotlin
val HermesJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = false
    coerceInputValues = true
}
```

- **Why `explicitNulls = false` + `encodeDefaults = true`:** Python gateway contracts (`tui_gateway/contracts/base.py::Params`) declare `extra="forbid"`, and optional `X | None = None` fields are omitted when `null` in all Wave 1 fixtures (`gemini_live_token.json` omits `resumption_handle`, `voice.transcript.append.json` omits `profile` on `user_turn_request`, `server_requests.json` omits `reason`/`all` on `ApprovalClientResponse`). Meanwhile, non-null boolean defaults (`queued = false`, `interrupted = false`, `voice_turn = false`, `platform = "android"`) encode deterministically.
- **Safety:** `toString()` MUST be overridden to redact sensitive values on every model carrying credentials or user secrets (`MobilePairRequest.pairCode`, `MobilePairResponse.bearerToken`, `WsTicketResponse.ticket`, `GeminiLiveTokenResponse.token`, `ValueResult.value`).

### 2.2 JSON-RPC 2.0 Envelope & Error Models

| Kotlin Type | Wire Fields (`@SerialName`) | Notes |
|---|---|---|
| `JsonRpcRequest<P>` | `jsonrpc: String = "2.0"`, `id: JsonPrimitive`, `method: String`, `params: P` | Outbound client RPCs use integer or string `"m<N>"` IDs; **never** `"srq-"` (reserved for server->client requests). |
| `JsonRpcResponse` | `jsonrpc: String = "2.0"`, `id: JsonPrimitive? = null`, `result: JsonElement? = null`, `error: JsonRpcErrorPayload? = null` | Checked before decoding `result` into target DTO. |
| `JsonRpcErrorPayload` | `code: Int`, `message: String`, `data: JsonObject? = null` | `data` carries `reason`, `field`, `detail`, `revision`, `execution_generation`, `admitted`. |
| `JsonRpcGatewayException` | `code: Int`, `message: String`, `reason: String?`, `field: String?`, `detail: String?`, `revision: Int?`, `executionGeneration: Int?`, `admitted: Boolean?` | Standard codes: `-32700` parse error, `-32601` unknown method, `-32603` internal error, `4000` contract unknown key, `4001` `AuthorityRefusal` (`invalid_params`, `permission_denied`, `session_busy`, `profile_mismatch`, `runtime_draining`, `not_found`, `revision_conflict`, `stale_generation`), `4404` session not shown, `5001` `storage_unavailable`. |
| `RawEventEnvelope` | `type: String`, `session_id: String = ""`, `payload: JsonObject = JsonObject(emptyMap())`, `seq: Long? = null`, `replay_epoch: String? = null`, `authority_epoch: Int? = null`, `execution_generation: Int? = null`, `admission_id: String? = null` | Lossless intermediate representation for both live `"method": "event"` frames and `session.events.since` `events[]` entries. |

### 2.3 Canonical Fixture-Backed Wire Models

#### A. Pairing, WS Ticket, Push & Revocation (`auth_pair.json`)
- `MobilePairRequest(pairCode, deviceName, platform = "android", appVersion)` (`pair_code`, `device_name`, `platform`, `app_version`). `toString()` masks `pairCode`.
- `EndpointDescriptor(url, kind, spkiSha256 = null)` (`url`, `kind`: `"tailscale" | "lan" | "public"` mapped via forward-compatible `EndpointKind` enum/string wrapper, `spki_sha256`).
- `MobilePairResponse(serverId, serverName, deviceId, bearerToken, defaultProfile, profileScope, endpoints)` (`server_id`, `server_name`, `device_id`, `bearer_token`, `default_profile`, `profile_scope`, `endpoints`). `toString()` masks `bearerToken`.
- `WsTicketResponse(ticket, ttlSeconds)` (`ticket`, `ttl_seconds`). `toString()` masks `ticket`.
  - Helper `WsSubprotocol.formatHeader(ticket: String): String = "hermes-gateway-v1, hermes-gateway-ticket.$ticket"`.
- `MobilePushRegisterRequest(transport, endpoint, p256dh, auth)` (`PushTransport`: `"unifiedpush" | "fcm"`).
- `MobilePushRegisterResponse(ok, deviceId, transport)` (`ok`, `device_id`, `transport`).
- `MobileDeviceRevokeResponse(ok, deviceId, revoked)` (`ok`, `device_id`, `revoked`).
- `PairUriParser.parse(rawUri: String): ParsedPairUri`: parses `hermes://pair?v=1&url=...&code=...&server_id=...&name=...&scope=...&spki=...&e=...` where `e` is base64url JSON array of fallback endpoint URLs (`mobile_tokens.py:build_pair_uri`). Never expects or accepts a bearer token in a QR URI.

#### B. Gemini Live Ephemeral Token (`gemini_live_token.json`)
- `GeminiLiveTokenRequest(resumptionHandle: String? = null, voice: String? = null)` (`resumption_handle`, `voice`).
- `GeminiLiveTokenResponse(ok: Boolean, token: String, wsUrl: String, model: String, voice: String, expiresAt: String, newSessionExpiresAt: String)` (`ok`, `token`, `ws_url`, `model`, `voice`, `expires_at`, `new_session_expires_at`). `toString()` masks `token`.

#### C. Gateway Ready, Skin & Cross-Profile Activity (`gateway.ready.json`, `profiles.activity.json`)
- `SkinPayload`: `name`, `description`, `colors: Map<String, String>`, `lightColors: Map<String, String>` (`light_colors`), `darkColors: Map<String, String>` (`dark_colors`), `branding: Map<String, String>`, `bannerLogo` (`banner_logo`), `bannerHero` (`banner_hero`), `toolPrefix` (`tool_prefix`), `helpHeader` (`help_header`).
- `GatewayReadyPayload`: `skin: SkinPayload`, `changeEvents: Boolean` (`change_events`), `replayEpoch: String` (`replay_epoch`), `heartbeat: Boolean? = null`, `sessionAuthority: Boolean? = null` (`session_authority`).
- `ProfilesActivityPayload`: `profile: String`, `sessionId: String? = null` (`session_id`), `unreadCount: Int` (`unread_count`), `openRequestCount: Int` (`open_request_count`), `pendingRequestKinds: List<String> = emptyList()` (`pending_request_kinds`).
- `ProfilesListParams(profile: String? = null, includeSessions: Boolean = true)` (`include_sessions`) & `ProfilesListResult(profiles: List<ProfileRow>, botModeProtocol: Boolean, installId: String)` (`bot_mode_protocol`, `install_id`) including `ProfileCanonicalSession(id, resolvedId, title, ...)` (`resolved_id`) so Wave 4 Bot Roster lookup has typed models ready.

#### D. Voice Transcript Append (`voice.transcript.append.json`)
- `VoiceTranscriptRole` (`@SerialName("user") USER`, `@SerialName("assistant") ASSISTANT` — closed 2-value enum; `"system"` and `"tool"` are unrepresentable).
- `VoiceTranscriptAppendParams(sessionId, profile = null, clientTurnId, role, text, timestamp = null, interrupted = null)` (`session_id`, `profile`, `client_turn_id`, `role`, `text`, `timestamp`, `interrupted`). Client-side constructor enforces `clientTurnId` matches `^[A-Za-z0-9._:-]{1,128}$` and trimmed `text.length in 1..32768`.
- `VoiceTranscriptAppendResult(sessionId, clientTurnId, rowId: Long, deduplicated: Boolean, revision: Int)` (`session_id`, `client_turn_id`, `row_id`, `deduplicated`, `revision`).

#### E. Prompt Submit & Admission Receipt (`prompt.submit.json`)
- `PromptSubmitParams`: `session_id`, `profile?`, `text`, `submission_id?`, `input_id?`, `queued: Boolean = false`, `attachments?`, `finite: Boolean = false`, `unattended: Boolean = false`, `surface?` (`"voice-live"` / `"hud"`), `voice_context?`, `interrupted: Boolean = false`, `voice_turn: Boolean = false`, `display_kind?`, `title_preview?`, `turn_author?`, `api_text?`, `model_override?`, `clarify_batch: Boolean = false`.
- `PromptSubmitResult` (sealed interface with custom `KSerializer<PromptSubmitResult>` inspecting `"voice_stopped"` key in `JsonObject`):
  - `AdmissionStatus(admissionId, ref: CanonicalSessionRef(profileId, sessionId), sequence: Int, status: AdmissionState, outcome: String?, authorityEpoch: Int, executionGeneration: Int?)` (`admission_id`, `ref`, `profile_id`, `session_id`, `sequence`, `status` in `queued|started|unknown|terminal`, `outcome`, `authority_epoch`, `execution_generation`).
  - `VoiceStopped(voiceStopped: Boolean = true)` (`voice_stopped`).

#### F. Replay & Session Events (`session.events.since.json`)
- `SessionEventsSinceParams(sessionId, profile = null, lastSequence: Long = 0, lastSeen: Long = 0, replayEpoch: String? = null)` (`session_id`, `last_sequence`, `last_seen`, `replay_epoch`).
- `OpenRequestEntry(id: String, method: String, params: JsonObject)`.
- `SessionEventsSinceResult(events: List<RawEventEnvelope>, latestSeq: Long, lastSequence: Long? = null, epoch: String, replayEpoch: String? = null, truncated: Boolean, snapshotRequired: Boolean = false, count: Int, openRequests: List<OpenRequestEntry> = emptyList())`.

#### G. Server Requests, Approvals, Clarify, Cancellation & Errors (`server_requests.json`)
- **Inbound Server Requests (`sealed interface ServerRequestPayload`):**
  1. `Approval(sessionId, requestId, kind: ApprovalKind? = null, command = "", description = "", choices: List<String> = emptyList(), allowSession: Boolean? = null, allowPermanent: Boolean? = null, smartDenied: Boolean? = null, toolName: String? = null, gatewaySessionId: String? = null, path: String? = null, access: ApprovalAccessLevel? = null, host: String? = null, label: String? = null, risk: String? = null, extra: JsonObject = JsonObject(emptyMap()))` -> response `ApprovalClientResponse(choice: String, all: Boolean? = null, reason: String? = null)`.
  2. `Clarify(sessionId, questions: List<ClarifyQuestion(qid, question, choices: List<String>?, multiSelect: Boolean)>, answers: Map<String, String?>? = null)` -> response `ClarifyClientResponse(answers: Map<String, String?>? = null, outcome: String? = null)`. Also `ClarifyLockParams(requestId, questionId, answer: JsonElement, profile = null)` -> `ClarifyLockResult(status, remaining)` and `ClarifyRespondParams(sessionId, executionGeneration, promptId, answer)` -> `PromptResponseResult`.
  3. `Sudo(sessionId, command: String = "")` -> response `ValueResult(value: String)`.
  4. `Secret(sessionId, envVar: String, prompt: String, metadata: JsonObject? = null)` -> response `ValueResult(value: String)`.
  5. `VaultUnlockPrompt(sessionId, backend: String, displayName: String)` -> response `ValueResult(value: String)`.
  6. `VaultCode(sessionId, site: String? = null, hint: String? = null)` -> response `ValueResult(value: String)`.
  7. `VaultSaveLogin(sessionId, origin: String, site: String)` -> response `ValueResult(value: String)` (`{"identifier":"...","password":"..."}`).
  8. `Unknown(method: String, sessionId: String?, rawParams: JsonObject)` -> handled safely without throwing.
- **Canonical Approval Event & RPC:**
  - `CanonicalPendingPrompt` (`approval.request` event payload): `kind`, `prompt_id`, `execution_generation`, `choices`, `command?`, `description?`, `edit?`, `question?`, `multi_select?`, `timeout_s?`.
  - `ApprovalRespondParams(sessionId, executionGeneration, promptId, choice)` -> `PromptResponseResult(status: String, promptId: String)` (`"resolved" | "already_resolved"`).
- **Withdrawal, Cancellation & Session Errors:**
  - `RequestCancelPayload(id: String, method: String, reason: String)` (`request.cancel` event).
  - `ApprovalCancelledPayload(sessionId, storedSessionId, reason, cancelledCount, requestIds)` (`approval.cancelled`).
  - `SessionReclaimedPayload(sessionId, storedSessionId, reason)` (`session.reclaimed`).
  - `ErrorEventPayload(message: String)` (`error` event).

#### H. Typed Stream & Session Events + Unknown Future Fallback
`GatewayEvent` is a `sealed interface` wrapping `EventMeta(sessionId, seq, replayEpoch, authorityEpoch, executionGeneration, admissionId)`:
- Known typed variants decoded from `RawEventEnvelope.payload`:
  `GatewayReady`, `SkinChanged`, `ProfilesActivity`, `MessageStart`, `MessageDelta`, `MessageInterim`, `MessageComplete`, `ReasoningDelta`, `ReasoningAvailable`, `ThinkingDelta`, `ToolStart`, `ToolComplete`, `ToolGenerating`, `ToolProgress`, `ToolOutputRisk`, `TodoUpdated`, `StatusUpdate`, `SessionUsage`, `SessionTitle`, `SessionInfo`, `SessionReclaimed`, `SessionReplayGap`, `ApprovalRequest`, `ApprovalCancelled`, `RequestCancel`, `ErrorEvent`, `NoticeEvent`, `SubagentEvent`, `TerminalOutput`, `TerminalClose`.
- **Fallback for future events/fields:**
  - `data class Unknown(override val meta: EventMeta, val rawType: String, val rawPayload: JsonObject) : GatewayEvent`
  - **Decoding guarantee:** Decoding an unknown `type` or extra JSON keys on a known payload NEVER throws `SerializationException`; it preserves `rawType`, `rawPayload`, and `meta.seq` so monotonic replay watermarks still advance cleanly without silent gaps.
  - Only if a known event violates a required structural field (malformed JSON) does the decoder log a redacted warning and fall back to `GatewayEvent.Unknown` (keeping `seq` intact).

---

## 3. Protocol Transport Primitives (`:core:protocol`)

### 3.1 Network Security & Endpoint Probing
1. **Cleartext & Private-Address Guard (`LanSecurityPolicy`):**
   - Global default: HTTPS/WSS only (`network_security_config.xml` sets `cleartextTrafficPermitted="false"`).
   - `EndpointPolicy.validate(endpoint: EndpointDescriptor, allowInsecureLan: Boolean)`:
     - `https://` / `wss://` -> always permitted (with optional `spkiSha256` pin).
     - `http://` / `ws://` -> **REJECTED** with `SecurityPolicyException` unless `allowInsecureLan == true` **AND** the literal host/resolved target is strictly inside RFC1918 (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`) or Tailscale CGNAT (`100.64.0.0/10`) (plus loopback `127.0.0.0/8` / `::1` only when explicitly enabled for local instrumentation/MockWebServer tests).
     - **OkHttp Network Interceptor (`LanCleartextInterceptor`):** Enforces the same check **post-DNS resolution** (`connection.route().socketAddress.address`) inside OkHttp's network interceptor chain so DNS rebinding to a public IP over `http://`/`ws://` is impossible.
2. **SPKI Certificate Pinning (`SpkiPinning`):**
   - When `EndpointDescriptor.spkiSha256` is non-blank, attach OkHttp `CertificatePinner` pinning `host` with `"sha256/${endpoint.spkiSha256}"`.
   - When `spkiSha256` is null (e.g., Tailscale Serve Let's Encrypt cert), use standard Android system trust store.
3. **No-Redirect Policy:**
   - Every `OkHttpClient` built by `:core:protocol` MUST configure `followRedirects(false)` and `followSslRedirects(false)` so `Authorization: Bearer <token>` cannot be forwarded to a redirect target.
4. **Endpoint Probing (`EndpointProber`):**
   - Given `List<EndpointDescriptor>` for a paired server, probe `GET <origin>/health` (or `/api/auth/providers` when `/health` is unavailable) with a `2_500 ms` per-endpoint timeout in priority order (`lan` when on Wi-Fi or parallel race favoring lowest RTT, falling back to `tailscale` then `public`), returning the first healthy `EndpointDescriptor` without leaking bearer tokens during unauthenticated `/health` probes.

### 3.2 REST & WebSocket Auth Handshake
1. **REST Auth (`HermesRestClient`):**
   - `POST /api/auth/pair` (unauthenticated public path; returns `MobilePairResponse` once).
   - `POST /api/auth/ws-ticket` (header `Authorization: Bearer <token>` from `DeviceCredentialStore`, returns 30s single-use `WsTicketResponse`).
   - `POST /api/audio/gemini-live/token?profile=<name>` (header `Authorization: Bearer <token>`, returns `GeminiLiveTokenResponse`; caller NEVER stores `token` on disk).
   - `PUT /api/auth/devices/{device_id}/push` & `DELETE /api/auth/devices/{device_id}` (header `Authorization: Bearer <token>`).
2. **WebSocket Subprotocol Auth (`/api/ws`):**
   - Before every dial (initial connect and every reconnect), mint a **fresh** single-use ticket via `POST /api/auth/ws-ticket`.
   - Construct WS URL strictly as `wss://<host>[:port]/api/ws` (or `ws://` only if `LanSecurityPolicy` permits). **NEVER append `?token=` or `?ticket=` to the URL query string.**
   - Send handshake header:
     `Sec-WebSocket-Protocol: hermes-gateway-v1, hermes-gateway-ticket.<ticket>`
   - Accept server selection `Sec-WebSocket-Protocol: hermes-gateway-v1`.
3. **Post-Ready Capability & Roster Handshake:**
   - On receiving `gateway.ready`, `JsonRpcRequestChannel` immediately sends:
     1. `client.capabilities` with `{"server_requests": true}` (required so backend routes `approval`, `clarify`, `sudo`, `secret`, `vault.*` to this socket).
     2. `client.capabilities` with `{"client": {"name": "hermes-android", "version": "<appVersion>", "kind": "mobile"}}` (in its own call so older backends refusing `client` do not lose `server_requests`).
   - Then `GatewaySessionCoordinator` triggers `profiles.list(include_sessions = true)` once per connection/reconnect alongside replay.

### 3.3 Multiplexed JSON-RPC Demux, Correlation & Heartbeat
1. **In-Flight Correlation (`JsonRpcRequestChannel`):**
   - Thread-safe `ConcurrentHashMap<String, PendingRpcCall>` keyed by client request ID (`"m1"`, `"m2"`, ...).
   - Outbound writes serialize through a single bounded outbound `Channel<String>(capacity = 256)` drained sequentially on the active WebSocket coroutine so frames never interleave.
   - Per-call deadlines: default `120_000 ms`; `approval.respond` `300_000 ms` (matching backend `approvals.timeout` default); `session.events.since` `10_000 ms`; `connectTimeoutMs = 15_000 ms`.
   - On socket drop/detach, immediately fail all pending in-flight calls with `GatewayDisconnectedException` (cancelled/timed-out cleanly).
2. **Inbound Frame Demux (Exact Precedence Matching `tui_gateway`):**
   1. Parse JSON object; ignore non-object/unparseable frames after notifying `onParseError`.
   2. Update `lastInboundAtMs` (`any-inbound` liveness).
   3. If `id` is a `String` AND `method` is a `String` AND `method != "event"` -> **Server->Client Request**:
      - Decode to `ServerRequestPayload` (fallback `Unknown`).
      - Dispatch to registered `ServerRequestHandler`s; ensure **single-settlement idempotency** (`AtomicBoolean` per request ID) so `respond`/`fail` sends at most once.
      - If no handler accepts -> immediately send `{"jsonrpc":"2.0","id":<id>,"error":{"code":-32601,"message":"no handler for server request: <method>"}}`.
      - If handler throws -> immediately send `-32603`.
   4. Else if `id != null` -> **JSON-RPC Response**:
      - If `id` matches an outstanding `gateway.ping` ID -> settle ping liveness and return.
      - Else look up `PendingRpcCall` in `pending`, remove, and either fail with `JsonRpcGatewayException` (if `error != null`) or deliver `open_requests` (if present in `result`, tagged `replayed = true`) and complete `result`.
   5. Else if `error != null` -> **Uncorrelated Error** (e.g., `-32700`), forward to `onUncorrelatedError`.
   6. Else if `method == "event"` and `params.type` is a non-empty `String` -> **Notification Event**: decode to `GatewayEvent` and route through replay/seq gate.
3. **Heartbeat (`gateway.ping`):**
   - Enabled when `gateway.ready.payload.heartbeat == true` (default `true` on `/api/ws`).
   - Interval `20_000 ms` (configurable `15_000..20_000 ms`, matching `Plan.md` §5 Wave 2A), deadline `45_000 ms`.
   - Uses `any-inbound` liveness (`lastInboundAtMs` updated on any valid JSON frame) plus a one-shot late-tick grace probe (mirroring `json-rpc-channel.ts:644-664` so Doze/background app throttling does not falsely kill a live socket on the first delayed timer wake-up).
   - On deadline expiry, close socket and trigger reconnect.

### 3.4 Sequence / Replay Cursor, Epoch Reset, Backpressure & Reconnect
1. **Per-Session Cursor State:**
   - Maintain an LRU map of at most `REPLAY_CURSOR_MAX = 256` `(sessionId -> ReplayCursor(replayEpoch: String?, lastSeq: Long))` entries (also persisted in Room `SessionEntity` for process-death recovery), plus `processReplayEpoch: String?` from `gateway.ready`.
   - When an LRU entry beyond 256 is evicted, emit synthetic `GatewayEvent.SessionReplayGap(sessionId, cursor.replayEpoch, cursor.lastSeq)`.
2. **Reconnect Replay (`session.events.since`) & `replayHold` Barrier:**
   - Immediately upon socket open/ready, for every tracked active/observed `sessionId` with `lastSeq > 0`:
     - Install a per-session `replayHold` buffer (`ArrayDeque<RawEventEnvelope>`) **before** letting live events for that session dispatch.
     - Send `session.events.since(sessionId, lastSequence = lastSeq, lastSeen = lastSeq, replayEpoch = sessionReplayEpoch)`.
     - **On response:**
       - `open_requests` are delivered immediately to `ServerRequestHandler` with `replayed = true` before the caller continues.
       - If `snapshot_required == true` OR `truncated == true` OR (`replay_epoch` changed from `cursor.replayEpoch`) OR (`epoch` changed when `sessionReplayEpoch == null`):
         - Clear that session's watermark (`lastSeq = 0`, `replayEpoch = newEpoch`) and emit `GatewayEvent.SessionReplayGap(sessionId, newEpoch, latestSeq)` so `:core:database` / `:app` triggers `session.resume` / full transcript refresh.
       - Else: dispatch `result.events` in order (`seq > lastSeq`, advancing `lastSeq`), then drain the `replayHold` buffer deduplicating any `seq <= lastSeq`.
     - **On `4001 not_found`:** Remove the dead cursor cleanly so reconnect does not loop on deleted sessions.
3. **Bounded Backpressure:**
   - Inbound event flow: `MutableSharedFlow` / `Channel<GatewayEvent>(capacity = 512, onBufferOverflow = BufferOverflow.SUSPEND)` inside the WS reader coroutine; if the reader suspends past the heartbeat/send deadline, the socket closes cleanly and reconnects via `session.events.since` (zero OOM risk).
   - Outbound send queue: bounded `Channel(capacity = 256)` matching server `_WS_DISPATCH_QUEUE_MAX = 256`; callers attempting to enqueue beyond capacity fail fast with `BackpressureException` rather than buffering unboundedly.
4. **Reconnect State Machine:**
   - States: `Disconnected`, `ProbingEndpoints`, `Connecting`, `Connected(endpoint, serverId)`, `Reconnecting(attempt, nextRetryMs)`, `AuthRevoked(reason)`.
   - Exponential backoff with +/-20% jitter: `1s, 2s, 4s, 8s, 16s, 30s` cap.
   - Terminal stop (no auto-retry): WS close `4401`, REST `401` on `ws-ticket`, explicit `disconnect()`, or invalid `LanSecurityPolicy`.
5. **Outbound Request Persistence & Idempotency:**
   - Mutating commands (`prompt.submit`, `voice.transcript.append`, `session.create`, `session.mutate`) always carry deterministic client-generated keys (`submission_id`, `client_turn_id`, `idempotency_key`, `request_id`).
   - `GatewaySessionCoordinator` writes a `PendingOutboundActionEntity` before sending and marks it `acked` on RPC `result` (including `deduplicated = true` or `admission_conflict` for `request_id`!), retrying unacked actions in FIFO order after reconnect + replay completes.

---

## 4. Database Schema, Live Coalescing & Security (`:core:database`)

### 4.1 Room Configuration
- **Artifact:** Room `2.7.2` + `androidx.sqlite:sqlite-bundled:2.5.2` (`BundledSQLiteDriver()`).
- **Database class:** `HermesDatabase` (`@Database(..., version = 2, exportSchema = true)`).
- **DB filename:** `"hermes_db"` with `.setDriver(BundledSQLiteDriver())` and `.fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)` (matching `Plan.md` §3.1: v0 prototype `hermes_db` v1 tables `conversations`/`messages` are cleanly replaced on v1->v2 upgrade; v2+ schemas MUST provide explicit `Migration`s).
- **Schema export:** `room { schemaDirectory("$projectDir/schemas") }` via `androidx.room` Gradle plugin `2.7.2`; JSON schemas under `core/database/schemas/` MUST be committed in git.
- **Note on JVM Unit Tests (`testDebugUnitTest`):** Because `androidx.sqlite:sqlite-bundled` splits into Android AAR (`sqlite-bundled-android`) and host JVM JAR (`sqlite-bundled-jvm` with `natives/linux_x64/libsqliteJni.so`), `:core:database` exposes `HermesDatabase.buildInMemory(context, driver: SQLiteDriver? = null)` and configures `testImplementation(libs.androidx.sqlite.bundled.jvm)` so host JVM unit tests exercise real SQLite behavior cleanly while `androidTest` exercises `BundledSQLiteDriver` on Android ABIs.

### 4.2 Entities, Relations & Indexes

> **Composite Key Rule:** Because backend session IDs are scoped per `(server, profile)` and can repeat across profiles (`gateway/session_server_requests.py:60`), every session-owned table MUST include `(serverId, profileName, sessionId)`.

1. **`ServerEntity` (`servers`)**
   - PK: `serverId: String`
   - Columns: `serverName: String`, `deviceId: String`, `defaultProfile: String`, `profileScope: String`, `cachedSkinJson: String?`, `isActive: Boolean`, `lastConnectedAt: Long`
   - Index: `Index(value = ["isActive"])`

2. **`ServerEndpointEntity` (`server_endpoints`)**
   - Composite PK: `(serverId, url)`
   - FK: `serverId -> ServerEntity.serverId` (`onDelete = CASCADE`)
   - Columns: `kind: String` (`tailscale|lan|public`), `spkiSha256: String?`, `allowInsecureLan: Boolean`, `priority: Int`, `lastReachableAt: Long?`, `lastLatencyMs: Long?`
   - Index: `Index(value = ["serverId", "priority"])`

3. **`ProfileEntity` (`profiles`)**
   - Composite PK: `(serverId, name)`
   - FK: `serverId -> ServerEntity.serverId` (`onDelete = CASCADE`)
   - Columns: `displayName: String`, `model: String?`, `provider: String?`, `description: String`, `isDefault: Boolean`, `hasAvatar: Boolean`, `canonicalBotSessionId: String?`, `workerSessionId: String?`, `unreadCount: Int`, `openRequestCount: Int`, `pendingRequestKindsJson: String`, `updatedAt: Long`
   - Index: `Index(value = ["serverId", "isDefault"])`

4. **`SessionEntity` (`sessions`)**
   - Composite PK: `(serverId, profileName, sessionId)`
   - FK: `(serverId, profileName) -> ProfileEntity(serverId, name)` (`onDelete = CASCADE`)
   - Columns: `storedSessionId: String`, `lineageRootId: String?`, `title: String`, `preview: String`, `model: String?`, `source: String?`, `isCanonicalBotChat: Boolean`, `isRunning: Boolean`, `isArchived: Boolean`, `isHidden: Boolean`, `isPinned: Boolean`, `unread: Boolean`, `messageCount: Int`, `revision: Int`, `executionGeneration: Int`, `authorityEpoch: Int`, `replayEpoch: String?`, `lastSeq: Long`, `startedAt: Long`, `lastActiveAt: Long`
   - Indexes:
     - `Index(value = ["serverId", "profileName", "lastActiveAt"])`
     - `Index(value = ["serverId", "profileName", "isCanonicalBotChat"])`
     - `Index(value = ["serverId", "profileName", "title"])`

5. **`TimelineItemEntity` (`timeline_items`)**
   - Composite PK: `(serverId, profileName, sessionId, itemId)`
   - FK: `(serverId, profileName, sessionId) -> SessionEntity(serverId, profileName, sessionId)` (`onDelete = CASCADE`)
   - Columns: `serverRowId: Long?`, `clientTurnId: String?`, `submissionId: String?`, `turnId: String?`, `role: String` (`user|assistant|tool|system_notice`), `itemKind: String` (`text|voice_transcript|tool_call|reasoning|status`), `content: String`, `renderedContent: String?`, `toolName: String?`, `toolCallId: String?`, `toolArgsJson: String?`, `toolResultSummary: String?`, `inlineDiff: String?`, `displayKind: String?`, `displayMetadataJson: String?`, `interrupted: Boolean`, `status: String` (`committed|pending|failed`), `seq: Long?`, `createdAt: Long`, `updatedAt: Long`
   - Indexes:
     - `Index(value = ["serverId", "profileName", "sessionId", "createdAt"])`
     - `Index(value = ["serverId", "profileName", "sessionId", "serverRowId"], unique = true)`
     - `Index(value = ["serverId", "profileName", "sessionId", "clientTurnId"], unique = true)` (SQLite allows multiple `NULL`s in unique index so non-voice rows remain distinct while voice turns dedup on `clientTurnId`)

6. **`PendingServerRequestEntity` (`pending_server_requests`)**
   - Composite PK: `(serverId, requestId)`
   - FK: `(serverId, profileName, sessionId) -> SessionEntity(serverId, profileName, sessionId)` (`onDelete = CASCADE`)
   - Columns: `profileName: String`, `sessionId: String`, `kind: String` (strictly `approval | clarify | connection`), `method: String`, `payloadJson: String`, `status: String` (`pending|locked|submitted|cancelled|expired`), `executionGeneration: Int?`, `createdAt: Long`, `updatedAt: Long`
   - Indexes:
     - `Index(value = ["serverId", "profileName", "sessionId", "status"])`
     - `Index(value = ["serverId", "status"])`
   - **Secret-Exclusion Invariant:** Constructor `init` and DAO insert helper MUST reject any `kind`/`method` in `{"sudo", "secret", "vault.unlock_prompt", "vault.code", "vault.save_login"}` or any `payloadJson` containing `"bearer_token"`/`"auth_tokens/"`/`"hm_dev_"` with `IllegalArgumentException`.

7. **`PendingOutboundActionEntity` (`pending_outbound_actions`)**
   - PK: `idempotencyKey: String` (`submission_id` or `client_turn_id`)
   - FK: `(serverId, profileName, sessionId) -> SessionEntity(serverId, profileName, sessionId)` (`onDelete = CASCADE`)
   - Columns: `serverId: String`, `profileName: String`, `sessionId: String`, `actionType: String` (`prompt.submit|voice.transcript.append`), `payloadJson: String`, `attemptCount: Int`, `status: String` (`queued|in_flight|acked|failed`), `createdAt: Long`, `lastAttemptAt: Long?`
   - Index: `Index(value = ["serverId", "status", "createdAt"])`

### 4.3 Live `message.delta` Overlay & Commit Semantics
- `LiveTimelineOverlay` holds an in-memory `MutableStateFlow<Map<SessionKey, LiveStreamOverlay>>` tracking:
  - Active streaming text (`turnId`, `segment`, `utf16Offset`, `accumulatedText`, `reasoningText`)
  - Active in-flight tools (`toolId -> InFlightToolState`)
- **Commit boundaries (NO per-token SQLite writes):**
  - `message.delta`, `reasoning.delta`, `thinking.delta`, `tool.progress` -> mutate `LiveTimelineOverlay` `StateFlow` ONLY (deduplicating `(turnId, segment, offset)`).
  - `message.interim`, `message.complete`, `tool.complete`, `voice.transcript.append` ack, or `onLifecyclePause` (checkpoint partial draft if non-empty) -> single Room `@Transaction` upserting `TimelineItemEntity` and clearing the corresponding `LiveTimelineOverlay` entry.
- `HermesDatabaseStore.observeTimeline(key)` combines `TimelineDao.observeSessionItems(...)` + `LiveTimelineOverlay.observeSession(key)` so Compose receives a unified ordered stream of committed + live items.

### 4.4 Transactions, Monotonic Replay Cursor & Retention
- **Monotonic cursor update:**
  ```sql
  UPDATE sessions
  SET lastSeq = CASE WHEN replayEpoch = :epoch THEN MAX(lastSeq, :seq) ELSE :seq END,
      replayEpoch = :epoch,
      lastActiveAt = MAX(lastActiveAt, :nowMs)
  WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
  ```
  Run inside `@Transaction` whenever a seq'd event commits or `session.events.since` advances without `snapshot_required`. On `SessionReplayGap`, reset `lastSeq = 0` and replace from `session.resume` snapshot inside one `@Transaction`.
- **Offline behavior:** Cached `ServerEntity`, `ProfileEntity`, `SessionEntity`, and `TimelineItemEntity` render immediately offline; unsent `PendingOutboundActionEntity` entries stay `queued` until WS reconnects.
- **Retention & Unpair:**
  - Unpair/device revoke executes `serverDao.deleteServer(serverId)` (FK `CASCADE` removes all endpoints, profiles, sessions, timeline items, pending requests, and outbox rows).
  - Maintenance prune (`pruneInactiveSessions(maxAgeMs, keepPerProfile = 100)`) trims old `timeline_items` for non-pinned, non-Bot-Chat sessions without pending outbox rows.

### 4.5 Credential & Keystore Encryption Strategy
1. **Android Keystore + Encrypted DataStore (`:app` `AndroidKeystoreTokenStore`):**
   - Uses `java.security.KeyStore.getInstance("AndroidKeyStore")` (`AES/GCM/NoPadding`, 256-bit `SecretKey`, alias `hermes_device_token_v1`) to wrap/unwrap per-server `bearer_token` entries stored in DataStore `Preferences` (`device_credentials.preferences_pb`), avoiding deprecated `androidx.security:security-crypto`.
   - Zeroes intermediate plaintext `ByteArray`s after encryption/decryption.
2. **Volatile-Only Secrets (NEVER in Room or DataStore):**
   - `pair_code`
   - `ws_ticket`
   - `GeminiLiveTokenResponse.token` (`auth_tokens/...`)
   - Lane B `sudo`, `secret`, `vault.*` prompt inputs (`ValueResult.value` held in `CharArray` in UI/channel memory and zeroized immediately after WS send).
3. **Database Protection:**
   - Android 9+ (`minSdk = 28`) File-Based Encryption (FBE) protects app-private storage at rest.
   - `AndroidManifest.xml` MUST set `android:allowBackup="false"` so neither `hermes_db` nor `device_credentials.preferences_pb` can be extracted via cloud/ADB backup.
   - SQLCipher is **deferred** (no secrets/credentials in Room in Wave 2).

---

## 5. Legacy Repo Mapping & Dependency Versions

### 5.1 Legacy v0 (`app/`) -> Wave 2 Module Mapping

| Legacy v0 File | Wave 2 Disposition | Target Module & Replacement |
|---|---|---|
| `app/data/api/HermesApi.kt` | Replaced (legacy `CookieJar` password auth deprecated) | `:core:protocol` (`HermesRestClient`, `JsonRpcGatewayClient`) |
| `app/data/api/Models.kt` | Replaced by contract DTOs | `:core:protocol` (`com.hermes.android.protocol.model.*`) |
| `app/data/db/AppDatabase.kt`, `ConversationDao.kt`, `ConversationEntity.kt`, `MessageEntity.kt` | Replaced by v2 Room schema (`version = 2`, `fallbackToDestructiveMigrationFrom(1)`) | `:core:database` (`HermesDatabase`, DAOs, v2 entities) |
| `app/data/repository/ConversationRepository.kt` | Replaced by Room + overlay store | `:core:database` (`HermesDatabaseStore`) + thin `:app` compat bridge for v0 UI |
| `app/data/repository/SettingsRepository.kt` | Split: server/device credentials -> Keystore DataStore; appearance prefs remain in DataStore | `:app` (`AndroidKeystoreTokenStore`, `SettingsRepository` without plain-text `password`) |
| `app/HermesApplication.kt` | Updated DI wiring for `:core:protocol` + `:core:database` | `:app` (`HermesApplication`) |
| `app/ui/**` (`ChatViewModel`, `SettingsViewModel`, `HistoryViewModel`, Compose screens) | Kept compilable during Wave 2 via thin compat adapters; full Instrument Deck rewrite is Wave 4 | `:app` |

### 5.2 Version Catalog (`gradle/libs.versions.toml`) — Verified Compatible Baseline

Pinned to existing root toolchain (Gradle `8.9`, AGP `8.7.0`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, `minSdk = 28`, `targetSdk = 35`, `compileSdk = 35`, `jvmTarget = 17`):

| Dependency / Plugin | Group:Artifact | Pinned Version | Compatibility Verification |
|---|---|---|---|
| AGP | `com.android.application`, `com.android.library` | `8.7.0` | Existing baseline |
| Kotlin | `org.jetbrains.kotlin.android`, `.jvm`, `.plugin.serialization`, `.plugin.compose` | `2.0.21` | Existing baseline |
| KSP | `com.google.devtools.ksp` | `2.0.21-1.0.28` | Existing baseline |
| Ktor Client | `io.ktor:ktor-client-core`, `ktor-client-okhttp`, `ktor-client-websockets`, `ktor-client-content-negotiation`, `ktor-serialization-kotlinx-json` | `3.0.3` | Maven POM verified: compiled against `kotlin-stdlib:2.0.21` & `coroutines:1.9.0` (do **not** bump to `3.1.0`, which requires Kotlin `2.1.10`) |
| OkHttp | `com.squareup.okhttp3:okhttp`, `mockwebserver` | `4.12.0` | Cached locally; JVM-pure; stable `CertificatePinner` + `MockWebServer` |
| Kotlinx Serialization | `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.7.3` | Existing baseline & cached |
| Kotlinx Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-core`, `coroutines-android`, `coroutines-test` | `1.9.0` | Cached locally & matches Ktor `3.0.3` |
| Room + Plugin | `androidx.room:room-runtime`, `room-ktx`, `room-compiler`, `room-testing`, plugin `androidx.room` | `2.7.2` | Supports Kotlin 2.0 + KSP2 (`2.0.21-1.0.28`); `room-testing:2.7.2` cached locally |
| SQLite Bundled | `androidx.sqlite:sqlite-bundled` (+ `sqlite-bundled-jvm` for `:core:database` `testImplementation`) | `2.5.2` | Aligns with Room `2.7.2` (`sqlite:2.5.x`) + includes R8 keep rules (`b/421626199`) |
| DataStore | `androidx.datastore:datastore-preferences` | `1.1.1` | Existing baseline & cached |
| Turbine | `app.cash.turbine:turbine` | `1.2.1` | Cached locally |
| Robolectric | `org.robolectric:robolectric` | `4.17` | Cached locally; supports SDK 35 |
| JUnit / Test | `junit:junit` `4.13.2`, `androidx.test.ext:junit` `1.2.1`, `androidx.test.espresso:espresso-core` `3.6.1`, `androidx.test:core` `1.6.1` | — | Existing baseline + Room test runner |
| Compose BOM | `androidx.compose:compose-bom` | `2024.12.01` | Existing baseline |

---

## 6. Public API Surface, Golden Fixture Tests & Security Red-Checks

### 6.1 Module API Surface
- **`:core:protocol`:**
  - `HermesJson`
  - `DeviceCredentialStore` (interface: `saveCredential`, `getCredential`, `deleteCredential`, `listServerIds`)
  - `LanSecurityPolicy`, `EndpointProber`, `HermesOkHttpFactory`
  - `HermesRestClient` (`pair`, `mintWsTicket`, `mintGeminiLiveToken`, `registerPush`, `revokeDevice`, `probeHealth`)
  - `JsonRpcGatewayClient` (`state: StateFlow<ConnectionState>`, `events: Flow<GatewayEvent>`, `connect`, `disconnect`, `request<P, R>`, `registerServerRequestHandler`, `activeWatermarks`)
  - `PairUriParser`
- **`:core:database`:**
  - `HermesDatabase` (`serverDao()`, `profileDao()`, `sessionDao()`, `timelineDao()`, `pendingRequestDao()`, `outboundActionDao()`)
  - `HermesDatabaseStore` (transactional write helpers, monotonic cursor advancement, retention prune, unpair wipe, `observeTimeline(key)`)
  - `LiveTimelineOverlay` (`onMessageDelta`, `onReasoningDelta`, `onToolStart`, `onToolProgress`, `clearTurn`, `observeSession`)

### 6.2 Golden Fixture Consumption Rule
- Tests in `:core:protocol` MUST read directly from `rootProject.file("fixtures/wave1/*.json")` (wired via `sourceSets["test"].resources.srcDir(rootProject.file("fixtures"))` in `core/protocol/build.gradle.kts`).
- **Prohibited:** Hand-retyping or duplicating fixture JSON strings inside Kotlin test files. Every one of the 8 files (`auth_pair.json`, `gateway.ready.json`, `gemini_live_token.json`, `profiles.activity.json`, `prompt.submit.json`, `server_requests.json`, `session.events.since.json`, `voice.transcript.append.json`) MUST have automated decode + round-trip serialization + transport assertions.

### 6.3 Required Unit / Contract Tests & Security `REDCHECK`s

#### Lane W2A (`:core:protocol:test` + `:app:testDebugUnitTest`)
1. **Golden Fixture Contract Suite:** Decode and round-trip encode every frame in all 8 `fixtures/wave1/*.json` files (`HermesJson`). Verify `explicitNulls = false` omits null optional `Params` keys while preserving explicit `false` booleans.
2. **Unknown Future Payload Test:** Feed an unknown `"type": "future.widget.v9"` event with `seq = 42` and an unknown `"method": "future.prompt"` server request (`id = "srq-fut1"`); assert `GatewayEvent.Unknown` preserves `seq == 42` and raw `JsonObject`, and the server request automatically replies `-32601`.
3. **WS Subprotocol & Replay MockWebServer Suite (using `MockWebServer` + `Turbine`):**
   - Verify `ws-ticket` mint (`Authorization: Bearer ...`), `/api/ws` handshake, `client.capabilities` sequence, multiplexed in-flight correlation, `gateway.ping` heartbeat timeout -> reconnect.
   - Verify `replayHold` parks live `seq = 16` frame while `session.events.since(last_sequence = 14)` is in flight, delivers `open_requests` (`replayed = true`), dispatches `seq = 15`, and flushes `seq = 16` once without duplicate.
   - Verify `snapshot_required = true` clears cursor and emits `GatewayEvent.SessionReplayGap`.
4. **Mandatory Security `REDCHECK`s (prove test fails if invariant is broken):**
   - `REDCHECK-P1 (No Query Auth / Subprotocol Only)`: Assert recorded `MockWebServer` WS `RecordedRequest.path` has empty query string (no `token=`, no `ticket=`) and `Sec-WebSocket-Protocol` equals `"hermes-gateway-v1, hermes-gateway-ticket.<ticket>"`.
   - `REDCHECK-P2 (Token/Secret Redaction)`: Assert `toString()`, exception messages, and log interceptors never contain raw `bearer_token`, `pair_code`, `ticket`, `auth_tokens/...`, or `ValueResult.value`.
   - `REDCHECK-P3 (Cleartext & Redirect Guard)`: Assert `LanSecurityPolicy` rejects `http://` & `ws://` for public hosts (`example.com`, `8.8.8.8`) even when `allowInsecureLan = true`, rejects `192.168.1.50` / `100.64.0.1` when `allowInsecureLan = false`, and `OkHttpClient` rejects 302 redirects without forwarding `Authorization`.
   - `REDCHECK-P4 (4401 Revocation Stop + 429 Retry-After)`: Assert WS close `4401` transitions to `AuthRevoked` with zero reconnect attempts, and `POST /api/auth/pair` `429` with `Retry-After: 900` returns `RateLimited(900)`.

#### Lane W2B (`:core:database:testDebugUnitTest`)
1. **Schema & Entities Suite (Robolectric + Room in-memory):** CRUD, cascade delete on server unpair, composite `(serverId, profileName, sessionId)` isolation across two profiles with identical `sessionId`, `isCanonicalBotChat` lookup, `clientTurnId` unique dedup.
2. **Monotonic Replay Cursor & Gap Reset Test:** Advance `(replayEpoch, lastSeq)` monotonically (`14 -> 15`, out-of-order `12` ignored), reset cleanly on epoch change, persist across DB reopen.
3. **`LiveTimelineOverlay` Coalescing Test:** Emit 50 `message.delta` chunks and assert `0` Room `timeline_items` writes occurred until `message.complete` (or lifecycle pause) triggers `1` atomic commit.
4. **Migration Test:** `MigrationTestHelper` (via `room-testing` + exported `schemas/2.json`) verifies schema validation and v1 -> v2 destructive fallback opens cleanly.
5. **Mandatory Security `REDCHECK`s:**
   - `REDCHECK-D1 (No Secrets in Room)`: Assert `PendingServerRequestEntity` and `HermesDatabaseStore` throw `IllegalArgumentException` on `"sudo"`, `"secret"`, `"vault.unlock_prompt"`, `"vault.code"`, `"vault.save_login"`, or payloads containing `"bearer_token"` / `"auth_tokens/"`.
   - `REDCHECK-D2 (Manifest Backup Off)`: Robolectric/manifest test in `:app` (or W2A manifest check) asserts `ApplicationInfo.FLAG_ALLOW_BACKUP == 0` and `usesCleartextTraffic == false`.

---

## 7. Migration Strategy, Coding Lane Assignments & Integration Gate

### 7.1 Execution Ordering (Sequential in `/home/jason/projects/hermes-android`)
Both coding lanes share `/home/jason/projects/hermes-android` and the Gradle root configuration; therefore **W2A runs first and commits before W2B starts**:

1. **Step 1 — Lane W2A (`t_b3fa6a7d`, `coder`):**
   - Run and record baseline Gradle gate first.
   - Create `gradle/libs.versions.toml`; update `settings.gradle.kts` (`include(":core:protocol", ":core:database", ":app")`) and root `build.gradle.kts`.
   - Create minimal compilable `:core:database` Android library shell (`core/database/build.gradle.kts` + placeholder `AndroidManifest.xml`) **only** so `:app` and the multi-module Gradle graph resolve cleanly, leaving all Room entities/DAOs/tests to W2B.
   - Implement `:core:protocol` completely (wire models, `HermesJson`, `LanSecurityPolicy`, `SpkiPinning`, `EndpointProber`, `HermesRestClient`, `JsonRpcRequestChannel`, `JsonRpcGatewayClient`, `DeviceCredentialStore`).
   - Update `:app/build.gradle.kts` to use `libs.versions.toml` and `project(":core:protocol")`, add `app/src/main/res/xml/network_security_config.xml`, update `app/src/main/AndroidManifest.xml` (`usesCleartextTraffic` removed / `networkSecurityConfig` added, `allowBackup="false"`), add `AndroidKeystoreTokenStore` and remove plain-text `PASSWORD` persistence from `SettingsRepository`.
   - Run `:core:protocol:test` + `:app:testDebugUnitTest` + `lintDebug` + `assembleDebug`.
   - Commit with `W2A protocol: ...`.

2. **Step 2 — Lane W2B (`t_c25c37a3`, `coder` — after W2A commits):**
   - Populate `core/database/build.gradle.kts` (Room `2.7.2`, KSP, `androidx.room` plugin `schemaDirectory`, `sqlite-bundled:2.5.2`, `sqlite-bundled-jvm` test dep, Robolectric `4.17`).
   - Implement `HermesDatabase` (`version = 2`, `exportSchema = true`, `fallbackToDestructiveMigrationFrom(1)`), all 7 entities, DAOs, `HermesDatabaseStore`, `LiveTimelineOverlay`, and exported schema JSON (`core/database/schemas/`).
   - Implement `:core:database` Robolectric/Room tests + migration + security red-checks.
   - Wire `:app` (`HermesApplication`, thin `ConversationRepository` / `GatewaySessionCoordinator` compat bridge) to `:core:database` so `:app` compiles, passes `testDebugUnitTest`, `lintDebug`, and `assembleDebug` cleanly.
   - Run full Wave 2 integration gate and commit with `W2B database: ...`.

### 7.2 Exact Owned Files Matrix

| Lane | Owned Directories / Files |
|---|---|
| **W2A (`t_b3fa6a7d`)** | `gradle/libs.versions.toml` (**NEW**), `settings.gradle.kts`, `build.gradle.kts`, `core/protocol/**` (**NEW**), `core/database/build.gradle.kts` & `core/database/src/main/AndroidManifest.xml` (minimal shell only), `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml` (**NEW**), `app/src/main/java/com/hermes/android/security/**` (**NEW**), `app/src/main/java/com/hermes/android/data/repository/SettingsRepository.kt`, `app/src/test/**` |
| **W2B (`t_c25c37a3`)** | `core/database/build.gradle.kts`, `core/database/schemas/**` (**NEW**), `core/database/src/main/java/com/hermes/android/database/**` (**NEW**), `core/database/src/test/**` (**NEW**), `app/build.gradle.kts` (add `:core:database` dep if not already wired), `app/src/main/java/com/hermes/android/HermesApplication.kt`, `app/src/main/java/com/hermes/android/data/db/**` (remove or adapt legacy v0 entities/DAO), `app/src/main/java/com/hermes/android/data/repository/ConversationRepository.kt` |

### 7.3 Final Wave 2 Integration Gate
Run after W2B completes (single-worker Gradle flags mandatory per host 31G RAM JVM/Gradle constraint, followed by `./gradlew --stop`):

```bash
cd /home/jason/projects/hermes-android
JAVA_HOME=/home/jason/.jdks/ms-21.0.9 \
ANDROID_HOME=/home/jason/Android/Sdk \
./gradlew :core:protocol:test :core:database:testDebugUnitTest :app:testDebugUnitTest lintDebug assembleDebug \
  --no-daemon --max-workers=1 -Dorg.gradle.parallel=false
./gradlew --stop
```

**Gate Pass Criteria:**
- Zero compilation errors, zero test failures across `:core:protocol:test`, `:core:database:testDebugUnitTest`, and `:app:testDebugUnitTest`.
- `core/database/schemas/.../2.json` exported and committed.
- `lintDebug` and `assembleDebug` pass with 0 errors.
- All 6 mandatory `REDCHECK`s (`REDCHECK-P1..P4`, `REDCHECK-D1..D2`) verified failing when invariants are violated and passing when intact.

---

## 8. Explicit Open Items & Deferred Decisions

1. **Wave 3/4/5 Scope (Intentionally Deferred):**
   - `:core:audio` (`GeminiLiveSocket`, `AudioRecord`/`AudioTrack`, `HermesVoiceService`, `CallsManager`) -> Wave 3.
   - Adaptive Compose shell, `SkinToColorScheme`, 3-state Live Dock, Lane A/B UI, QR CameraX + `zxing-cpp` scanner -> Wave 4.
   - UnifiedPush / FCM push payload RFC 8291 decryption & server notifier -> Wave 5B.
2. **Wave 1 Backend Follow-Ups (Server-Side, Out of Scope for Wave 2 Android):**
   - Closing live `/api/ws` immediately upon `revoke_device` (NB2) and reverse-proxy `client_ip` pairing bucket policy (NB3) remain server-side follow-ups in `hermes-agent`; Wave 2 Android mitigates NB2 client-side via `4401` halt + local disconnect-on-revoke.
3. **v0 Local Transcript Migration:**
   - Because v0 prototype `hermes_db` (`version = 1`) stored only local un-synced conversations with auto-increment `Long` IDs and no `server_id`/`session_id`, `fallbackToDestructiveMigrationFrom(1)` cleanly replaces v0 tables on upgrade rather than attempting lossy synthetic server mapping. If preserving v0 local-only chats on test devices is later desired, a pre-upgrade export utility can be added before release.
4. **Instrumented `androidTest` Execution:**
   - Physical devices are off-limits for automated agent runs; `BundledSQLiteDriver` Android JNI `.so` verification on-device (`:core:database:connectedDebugAndroidTest`) is deferred to operator/device QA unless an emulator is explicitly requested. Host JVM unit tests verify Room SQLite via `sqlite-bundled-jvm` + Robolectric.
