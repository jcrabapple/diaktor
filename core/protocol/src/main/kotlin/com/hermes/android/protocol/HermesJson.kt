package com.hermes.android.protocol

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Canonical `kotlinx.serialization.json.Json` instance for Hermes Gateway & REST wire contracts.
 *
 * Configuration invariants (`docs/specs/WAVE2_ANDROID_SPEC.md` §2.1):
 * - `ignoreUnknownKeys = true`: newer servers adding fields never break mobile decoding.
 * - `explicitNulls = false`: optional `null` parameters are omitted on encode so Python `Params`
 *   contracts (`extra = "forbid"`) and Wave 1 golden fixtures round-trip identically.
 * - `encodeDefaults = true`: non-null defaults (`platform = "android"`, `interrupted = false`, etc.)
 *   always serialize deterministically.
 * - `isLenient = false`: strict RFC 8259 JSON parsing.
 * - `coerceInputValues = true`: unknown enum wire strings coerce safely where defaults exist.
 *
 * ### Tested vs. Deferred Wire Operations (Wave 2A Boundary)
 * - **Implemented & tested in `:core:protocol` (Wave 2A):**
 *   Device pairing (`POST /api/auth/pair`, `hermes://pair`), 30s single-use WS ticket minting
 *   (`POST /api/auth/ws-ticket`), push registration & device revocation, Gemini Live ephemeral token
 *   minting (`POST /api/audio/gemini-live/token`), RFC1918/CGNAT cleartext guard + post-DNS OkHttp
 *   interceptor, SPKI certificate pinning, no-redirect policy, endpoint health probing,
 *   `/api/ws` subprotocol handshake (`hermes-gateway-v1, hermes-gateway-ticket.<ticket>`),
 *   `client.capabilities`, `gateway.ping` 20s/45s heartbeat with Doze grace probe, multiplexed
 *   JSON-RPC request correlation, server-to-client request handling (`approval`, `clarify`, `sudo`,
 *   `secret`, `vault.*`, `-32601` unknown fallback), `session.events.since` replay + `replayHold`
 *   deduplication + `open_requests` hydration, bounded inbound (512) / outbound (256) backpressure,
 *   reconnect backoff, `4401`/`401` terminal revocation stop, `profiles.activity` deduplication,
 *   and `voice.transcript.append` / `prompt.submit` / `profiles.list` / `approval.respond` models.
 * - **Deferred to downstream waves:**
 *   - Wave 2B (`:core:database`): SQLite Room persistence of replay cursors, timeline items,
 *     `LiveTimelineOverlay` delta coalescing, and durable `PendingOutboundActionEntity` storage.
 *   - Wave 3 (`:core:audio`): Direct client WebSocket to Google `BidiGenerateContentConstrained`,
 *     16kHz/24kHz PCM pipeline, `goAway` token rotation, and live `hermes_delegate` execution.
 *   - Wave 5A/5B (`:app` + server): Slash catalog/completion (`commands.catalog`, `complete.slash`),
 *     subagent tail/steer/interrupt RPCs, control-plane CRUD (`starmap`, `cron`, `skills`, `mcp`),
 *     and RFC 8291 WebPush payload decryption.
 */
@OptIn(ExperimentalSerializationApi::class)
val HermesJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = false
    coerceInputValues = true
}
