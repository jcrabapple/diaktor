# Wave 1 Backend Technical Specification (`hermes-agent`)

> **Authority Order:** `WAVE1_BACKEND_SPEC.md > Plan.md`
>
> **Status:** Binding specification for Kanban tasks `t_36ad92e6` (W1A-AUTH) and `t_f7d3bfa3` (W1B-VOICE-WS)
> **Target Codebase:** `/home/jason/projects/hermes-agent-wave1` (branch `feat/android-wave1`, base `8fc0374447`)
> **Generated:** 2026-11-25 (verified empirically against source on disk)

---

## 1. Verified Host & Codebase Baseline

Every symbol, file path, middleware order, and verification rule below was verified directly in `/home/jason/projects/hermes-agent-wave1`:

| Area | Verified File / Symbol | Verified Behavior & Invariants |
|---|---|---|
| Auth base & protocol | `hermes_cli/dashboard_auth/base.py` (`DashboardAuthProvider`, `TokenPrincipal`, `Session`, `ProviderError`, `assert_protocol_compliance`) | `TokenPrincipal(principal, provider, scopes: tuple=())`. `supports_token` defaults `False`; `supports_session` defaults `True`. `assert_protocol_compliance` checks `name`, `display_name`, and abstract session methods (`start_login`, `complete_login`, `verify_session`, `refresh_session`, `revoke_session`). Token-only providers must still implement those methods (raising `NotImplementedError` / `RefreshExpiredError` / `None`, as `plugins/dashboard_auth/drain/__init__.py` does). |
| Auth registry | `hermes_cli/dashboard_auth/registry.py` (`register_provider`, `register_global_provider`, `list_providers`, `list_token_providers`, `list_session_providers`, `clear_providers`) | `list_token_providers()` filters `supports_token=True`; `list_session_providers()` filters `supports_session=True`; `list_interactive_providers()` filters `supports_session` and `interactive_login`. `register_global_provider()` upserts into the process-global slot. Existing tests (`tests/hermes_cli/test_dashboard_basic_auth_plugin_enable.py`, `tests/hermes_cli/test_dashboard_auth_session_token_gate.py`) require `list_providers()` to remain empty when no auth provider/device/pair-code is configured so gated startup still fails closed with `SystemExit`. |
| Bearer-token seam | `hermes_cli/dashboard_auth/token_auth.py` (`register_token_route`, `is_token_route`, `clear_token_routes`, `authenticate_token`, `token_auth_middleware`) | `_token_routes: set[str]` is exact-path matched (`path in _token_routes`). `token_auth_middleware` runs inside `_token_auth_seam` (outermost auth seam). Attaches `request.state.token_principal` and `request.state.token_authenticated = True`. Currently returns `401` unconditionally on `authenticate_token(...) -> (None, None)` for any registered route; see **D4** for dual-auth fallback rules so browser/Desktop session-bearer routes never regress. |
| Auth routes | `hermes_cli/dashboard_auth/routes.py` (`router`, `api_auth_ws_ticket`, `_require_session`, `_NO_STORE`) | Mounted at root in `web_server.py`. `POST /api/auth/ws-ticket` currently calls `_require_session(request)` (which checks `request.state.session` only) and `mint_ticket(user_id=..., provider=..., issuer=..., extra=...)`. |
| OAuth / cookie gate | `hermes_cli/dashboard_auth/middleware.py` (`gated_auth_middleware`, `_GATE_PUBLIC_PREFIXES`, `_path_is_public`, `_serve_bearer`) | Active when `app.state.auth_required is True`. Immediately passes through when `request.state.token_authenticated` is `True` or `request.state.native_http_principal` is set. `_path_is_public` checks exact `PUBLIC_API_PATHS` (`hermes_cli/dashboard_auth/public_paths.py`) and `_GATE_PUBLIC_PREFIXES`. |
| Public API allowlist | `hermes_cli/dashboard_auth/public_paths.py` (`PUBLIC_API_PATHS`) | Shared exact-path allowlist imported by both `web_server.auth_middleware` and `dashboard_auth.middleware.gated_auth_middleware`. |
| WS tickets | `hermes_cli/dashboard_auth/ws_tickets.py` (`TTL_SECONDS = 30`, `mint_ticket`, `consume_ticket`, `TicketInvalid`) | Single-use `secrets.token_urlsafe(32)` tickets with 30s TTL; stores `{user_id, provider, minted_at, issuer?, **extra}`. |
| Audit log | `hermes_cli/dashboard_auth/audit.py` (`AuditEvent`, `audit_log`, `_REDACTED_FIELDS`) | Writes JSON lines to `$HERMES_HOME/logs/dashboard-auth.log` (5 MiB x 3 rotation). Redacts `access_token`, `refresh_token`, `code`, `code_verifier`, `state`, `ticket`, `cookie`, `Authorization`, `authorization` and truncates fields to 256 chars. |
| Install identity | `hermes_cli/install_identity.py` (`read_or_create_install_id`, `get_install_id`) | Stores 32-hex UUID in `<get_default_hermes_root()>/install_id` using `atomic_write_text(..., mode=0o600)` and cross-process lock `.install_id.lock`. Stable across all profiles on one host install. |
| Web server & middleware order | `hermes_cli/web_server.py` (`app`, `_require_token`, `_configure_auth_gate`, `auth_middleware`, `_token_auth_seam`, `start_server`) | Starlette onion (last-registered runs first): `_LocalOriginCORSMiddleware` -> `_dashboard_health_middleware` -> `_token_auth_seam` (`peer_pass` / `authenticate_native_http` / `token_auth_middleware`) -> `_plugin_api_runtime_gate` -> `auth_middleware` -> `_dashboard_auth_gate` (`gated_auth_middleware`) -> `host_header_middleware` -> `ChatFileUploadLimitMiddleware` -> `AuthBodyLimitMiddleware`. `_require_token` currently checks `native_http_principal`, `hosted_http_authenticated`, `request.state.session`, or `_has_valid_session_token`. |
| Host/Origin & WS boundary | `hermes_cli/web_server_boundary.py`, `hermes_cli/web_server_chat.py` (`_ws_auth_reason`, `_consume_ws_ticket`), `hermes_cli/web_routers/chat_ws.py` (`gateway_ws`) | `should_require_auth(host)` treats non-loopback binds (including RFC1918 and `100.64.0.0/10`) as `auth_required = True`. `ws_host_origin_reason` accepts originless native WS upgrades when `Host` matches bound/public hosts. `_gateway_ws_ticket_from_subprotocol` parses `hermes-gateway-v1, hermes-gateway-ticket.<ticket>`. **Verified bug/gap in `chat_ws.py:676`:** currently overwrites `identity['profile_scope'] = 'host'` unconditionally; **D7** fixes this for profile-bound tokens. |
| CLI wiring | `hermes_cli/main.py`, `hermes_cli/subcommands/`, `hermes_cli/console_engine.py` | Subcommand parsers live in `hermes_cli/subcommands/<cmd>.py` (`build_<cmd>_parser(subparsers, ...)`), wired in `hermes_cli/main.py`. |
| Profile enumeration & scoping | `hermes_constants.py` (`get_default_hermes_root`, `get_hermes_home`, `named_profile_has_identity`, `named_profile_is_deleted`), `hermes_cli/profiles.py` (`profiles_to_serve`, `profile_matches_home`), `agent/secret_scope.py` (`get_secret`, `build_profile_secret_scope`), `gateway/run.py` (`_profile_runtime_scope`) | `get_default_hermes_root()` resolves the host root even when launched under `-p <name>` while honoring test `HERMES_HOME` overrides. `profiles_to_serve(multiplex=True)` enumerates `default` + live named profiles, skipping `.deleted` tombstones and markerless directories. |
| Voice & audio routes | `tools/voice_live.py`, `hermes_cli/web_routers/audio.py`, `hermes_cli/web_models.py`, `hermes_cli/config_defaults_voice.py` | `audio.py` runs blocking provider calls off-loop via `_run_config_scoped(profile, fn)` -> `asyncio.to_thread` + `_config_profile_scope(profile)` (home contextvar without holding the global skills lock). `gateway/session_surface.py` builds `VOICE_LIVE_TURN_NOTE` + `voice_context`. |
| WS contracts & generator | `tui_gateway/contracts/base.py`, `canonical.py`, `events.py`, `registry.py`, `scripts/gen_gateway_contracts.py` | `Params`, `Result`, and `Payload` all set `extra="forbid"`, `defer_build=True`. `scripts/hermes-python scripts/gen_gateway_contracts.py` generates `apps/shared/src/gateway-contract.generated.ts` and `apps/shared/src/gateway-contract.openrpc.json`. Verified by `tests/tui_gateway/contracts/test_generated.py` and `tests/gateway/test_canonical_wire_contract.py` (`HERMES_TEST_ISOLATION=1`). |
| Session authority & warm cache | `gateway/session_controls.py` (`AuthorityConnection`, `host_scoped`), `gateway/session_authority.py` (`LiveSession.claim_gate`, `LiveSession.mutation_lock`, `executing`, `agent()`), `gateway/session_execution.py` (`_lookup_cached_agent`), `gateway/run_agent_cache.py` (`_refresh_agent_cache_message_count`), `persistence/sqlite/conversation/_store/messages.py` (`append_message`) | `_claim_next` acquires `live.claim_gate` then `live.mutation_lock`. `_lookup_cached_agent` invalidates and evicts the cached `AIAgent` if `row.message_count != cached[2]`. `AuthorityConnection.host_scoped` checks `self._identity.get('profile_scope') == 'host'`. |
| Check & test gates | `scripts/run_tests.sh`, `scripts/check`, `scripts/code_health/config.py`, `scripts/ci/check_docs_drift.py`, `tests/ci/test_docs_drift.py` | Always run tests via `scripts/run_tests.sh <paths...>`, never bare `pytest`. `scripts/hermes-python scripts/check` enforces `CC <= 20`, `FUNC_LINES <= 300`, `NESTING <= 6`, `FILE_LINES <= 2000`, Ruff (`S110`, `BLE001`, `E722`, `ASYNC230`, `ASYNC240`, `S113`, etc.), and AST rules (`HX001`–`HX016`, `PS-P05`/`P06`). `test_docs_drift.py` fails on any new undocumented `DEFAULT_CONFIG` leaf or `COMMAND_REGISTRY` slash command. |

---

## 2. Numbered Binding Decisions (`D1`–`D13`)

### Wave 1A: Device Pairing, Revocable TokenProvider & `hermes mobile` CLI

#### D1. Host-Root Revocable Device-Token Store (`hermes_cli/dashboard_auth/mobile_tokens.py`)
1. **Persistence path:** Store paired devices and short-TTL pending pair codes in the host-root directory returned by `get_default_hermes_root()` (from `hermes_constants`), NOT `get_hermes_home()`, so a device paired on one host serves all profiles unless explicitly pinned (`profile_scope`), while remaining isolated under test `HERMES_HOME` overrides:
   - Paired device ledger: `<default_hermes_root>/mobile_devices.json`
   - Pending pair codes & rate-limit state: `<default_hermes_root>/mobile_pairing.json`
   - Cross-process lock file: `<default_hermes_root>/.mobile_auth.lock`
2. **File permissions & atomicity:** Every write MUST use `utils.atomic_write_text(..., mode=0o600)` (or `0o600` on lock/temp files via `os.open(..., 0o600)` + `fcntl.flock` on POSIX / `msvcrt.locking` on Windows, matching `hermes_cli/install_identity.py`). Directories are created via `hermes_constants.mkdir_under_hermes_home(root)`.
3. **Secret storage & constant-time verification:**
   - Raw bearer tokens are minted with `secrets.token_urlsafe(32)` (~256 bits) and returned **exactly once** in the `POST /api/auth/pair` response. **Raw bearer tokens MUST NEVER be written to disk or audit logs.**
   - On disk, store `token_salt` (16-byte random hex) and `token_hash = hashlib.scrypt(token.encode("utf-8"), salt=bytes.fromhex(salt), n=2**14, r=8, p=1, dklen=32).hex()` (or HMAC-SHA256 with per-device 32-byte random salt: `hmac.new(salt_bytes, token.encode("utf-8"), hashlib.sha256).hexdigest()`). Note: because tokens have 256 bits of CSPRNG entropy (`secrets.token_urlsafe(32)`), salted SHA-256 / HMAC-SHA256 (`hmac.compare_digest` across all non-revoked active records, or `token_id.secret` prefix lookup + `hmac.compare_digest` on hash) is both fast (<10 us per API request) and brute-force-proof.
   - **Required token format:** Mint bearer tokens as `hm_<device_id>_<secret>` where `<device_id>` is `dev_<12 hex>` and `<secret>` is `secrets.token_urlsafe(32)`. Verification splits on `_` (`hm_`, `device_id`, `secret`), looks up `device_id`, computes `hmac.new(bytes.fromhex(salt), secret.encode("utf-8"), hashlib.sha256).hexdigest()`, and compares with `hmac.compare_digest(...)` (and always performs a dummy `hmac.compare_digest` on unknown `device_id` to prevent timing side channels).
4. **Device record schema (`mobile_devices.json`):**
   ```json
   {
     "version": 1,
     "devices": {
       "dev_a1b2c3d4e5f6": {
         "device_id": "dev_a1b2c3d4e5f6",
         "device_name": "Pixel 9 Pro",
         "platform": "android",
         "app_version": "0.1.0",
         "profile_scope": "host",
         "pinned_profile": null,
         "token_salt": "<32 hex>",
         "token_hash": "<64 hex>",
         "created_at": 1795660000.0,
         "last_seen_at": 1795660000.0,
         "revoked_at": null,
         "push": null
       }
     }
   }
   ```
   - `profile_scope` is either `"host"` (default) or `"profile:<name>"` (when pinned via `hermes mobile pair --profile <name>`). When `"profile:<name>"`, `pinned_profile` is `<name>` (validated against `hermes_constants.PROFILE_ID_RE` and existing profiles at pair creation).
   - Revocation sets `revoked_at = time.time()` (or deletes the entry; keeping `revoked_at` or removing immediately must both cause `verify_token()` to return `None` immediately on the next request without server restart because store reads check `(mtime_ns, size, ino)` before using an in-memory cache).
   - `last_seen_at` updates are throttled (at most once per 60 seconds per device, off the async event loop) to avoid write-amplifying every API call.

#### D2. Single-Use Short-TTL Pair Code & Rate Limiting (`hermes_cli/dashboard_auth/mobile_tokens.py`)
1. **Pair code generation:** `hermes mobile pair` mints a short-TTL, single-use pairing secret stored in `mobile_pairing.json` as `{ code_id, code_salt, code_hash, profile_scope, pinned_profile, created_at, expires_at, used_at }`.
   - **Format:** Human-friendly uppercase base32/crockford or `XXXX-XXXX` (8 unambiguous alphanumeric chars from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`, ~40 bits, normalized by stripping hyphens/spaces and uppercasing on verify).
   - **TTL:** Default `300` seconds (5 minutes; CLI flag `--ttl` bounded `[60, 900]`).
   - **Single-use atomic redemption:** Redemption acquires `.mobile_auth.lock`, prunes expired codes, scans active unused codes with `hmac.compare_digest` on salted SHA-256 hashes, marks `used_at = now` **even before** returning (or removes the pending code atomically inside the lock), and writes the new device entry into `mobile_devices.json`. Replaying a redeemed or expired code MUST fail with `401` (`"invalid_or_expired_pair_code"`).
2. **Rate limiting on `POST /api/auth/pair`:**
   - Enforced server-side inside `.mobile_auth.lock` (shared across workers) keyed by client IP (`request_utils.client_ip(request)`, never raw spoofable `X-Forwarded-For` unless uvicorn `proxy_headers` rewrote `request.client`):
     - Max `5` failed attempts per IP in a rolling `300`-second window (`PAIR_MAX_ATTEMPTS = 5`, `PAIR_WINDOW_S = 300`).
     - Exceeding the limit triggers a `900`-second lockout (`PAIR_LOCKOUT_S = 900`, HTTP `429 Too Many Requests` with `Retry-After` header and `{"detail": "Too many failed pairing attempts; try again later."}`).
     - Successful pairing clears the failure counter for that IP; failed attempts increment it before returning `401`.
     - Additionally, global lockout cap: if `>= 20` failed attempts across all IPs occur within `300` seconds, invalidate/expire all currently pending pair codes to block distributed brute-force against short manual codes.
3. **Audit logging:** Every pair mint, pair attempt failure, rate-limit lockout, pair success, and device revocation logs to `dashboard_auth.audit.audit_log(...)` (add `MOBILE_PAIR_SUCCESS`, `MOBILE_PAIR_FAILURE`, `MOBILE_DEVICE_REVOKED`, `MOBILE_PUSH_UPDATED` to `AuditEvent` in `hermes_cli/dashboard_auth/audit.py`, and add `"pair_code"` and `"bearer_token"` to `_REDACTED_FIELDS`).

#### D3. `MobileTokenProvider` (`hermes_cli/dashboard_auth/mobile_tokens.py`) & Lifecycle Registration
1. **`MobileTokenProvider(DashboardAuthProvider)` attributes & methods:**
   - `name = "mobile"`
   - `display_name = "Paired Mobile Device"`
   - `supports_token = True`
   - `supports_session = False`
   - `interactive_login = False`
   - Implements abstract session methods identically to `plugins/dashboard_auth/drain/__init__.py` (`start_login` / `complete_login` / `refresh_session` raise `NotImplementedError`; `verify_session` returns `None`; `revoke_session` returns `None`).
   - `verify_token(self, *, token: str) -> Optional[TokenPrincipal]`:
     - Validates `hm_<device_id>_<secret>` against `mobile_devices.json` (constant-time hash comparison, `revoked_at is None`).
     - Returns:
       ```python
       TokenPrincipal(
           principal=f"mobile:{device_id}",
           provider="mobile",
           scopes=("mobile", f"scope:{profile_scope}", f"device:{device_id}"),
       )
       ```
       where `profile_scope` is `"host"` or `"profile:<name>"`.
     - If `mobile_devices.json` exists but is corrupt/unreadable due to `OSError`/`JSONDecodeError`, raise `ProviderError("mobile device store unreadable")` so `token_auth_middleware` surfaces `503` (fail closed) rather than silently failing open. If `mobile_devices.json` simply does not exist yet, return `None`.
2. **Registration rules (preserving existing `test_dashboard_basic_auth_plugin_enable.py` & `test_dashboard_auth_session_token_gate.py`):**
   - Provide `ensure_mobile_provider_registered()` (uses `register_global_provider(MobileTokenProvider())` idempotently).
   - **Do NOT** register `MobileTokenProvider` at bare module import time or via `plugins/` discovery. Instead:
     1. In `hermes_cli/web_server.py::_configure_auth_gate(...)`:
        - **Before** `if not list_providers():`, call `register_mobile_provider_if_active()` which registers `MobileTokenProvider()` **only if** `has_active_devices_or_pending_codes()` is `True`. (Thus, an unconfigured host with zero providers and zero mobile devices/codes STILL raises `SystemExit` as tested by `test_no_providers_still_fails_closed`.)
        - **After** passing the `if not list_providers():` guard (and in loopback mode when `auth_required` is `False`), call `ensure_mobile_provider_registered()` so running `hermes mobile pair` in a separate terminal after server boot works live without a restart.
     2. In `POST /api/auth/pair`: upon successful pairing, call `ensure_mobile_provider_registered()` so `TestClient(web_server.app)` harnesses without `start_server()` work immediately.
     3. In `token_auth.py` / `web_server.py` bearer verification: if `get_provider("mobile") is None` and `has_active_devices()` is `True` on disk, call `ensure_mobile_provider_registered()` lazily so `TestClient` harnesses with pre-seeded devices work automatically while empty test `HERMES_HOME`s keep `list_providers() == []`.

#### D4. `register_token_route(...)` Exact Route List & Dual-Auth Middleware Seam (`token_auth.py` + `web_server.py`)
1. **Exact static routes registered via `register_token_route(...)`:**
   - `"/api/auth/ws-ticket"` (registered by `hermes_cli/dashboard_auth/routes.py` / `mobile_tokens.py` initialization)
   - `"/api/audio/gemini-live/token"` (registered by Wave 1B in `hermes_cli/web_routers/audio.py` / `mobile_tokens.py`)
2. **Parameterized & operator routes:**
   - Extend `hermes_cli/dashboard_auth/token_auth.py` with `register_token_route_pattern(pattern: re.Pattern[str])` (cleared by `clear_token_routes()`), and register:
     - `re.compile(r"^/api/auth/devices/[A-Za-z0-9_-]+(?:/push)?$")` for `DELETE /api/auth/devices/{device_id}` and `PUT /api/auth/devices/{device_id}/push`.
   - **CRITICAL DUAL-AUTH INVARIANT (discovered empirically in `routes.py`, `middleware.py`, and `tests/hermes_cli/test_webapp_gated_sign_out.py`):**
     - Existing tests (`test_webapp_gated_sign_out.py`, `test_webapp_socket_tickets.py`, `test_dashboard_auth_middleware.py`) call `POST /api/auth/ws-ticket` using **browser cookies**, **`X-Hermes-Session-Token`**, **`X-Hermes-Gateway-Ticket`**, OR **`Authorization: Bearer <oauth_access_token>`** (`SessionProvider`).
     - Therefore, `register_token_route(path, *, allow_session_fallback: bool = False)` (and `register_token_route_pattern(..., allow_session_fallback=False)`) MUST accept `allow_session_fallback: bool = False` (default `False` so `"/api/gateway/drain"` and all existing `test_dashboard_token_auth.py` tests stay 100% unchanged and strict!):
       - When `allow_session_fallback` is `False` (default): unrecognised/missing bearer token immediately returns `401` (exact current behavior).
       - When `allow_session_fallback` is `True` (`"/api/auth/ws-ticket"`, `"/api/audio/gemini-live/token"`, and `"/api/auth/devices/..."`):
         - If `authenticate_token(request)` returns a `TokenPrincipal`, set `request.state.token_principal = principal` and `request.state.token_authenticated = True` and proceed.
         - If `unreachable` is non-None, return `503` (`unreachable_response`).
         - Otherwise (`(None, None)`), **do not short-circuit 401**: fall through to `auth_middleware` / `gated_auth_middleware` so session cookies, `_SESSION_TOKEN`, `native_http_principal`, and `SessionProvider` bearer tokens still authenticate (and unauthenticated/invalid requests still fail closed with `401`).
   - **Mobile operator scope on `/api/*` REST routes (for Wave 2+ parity + Wave 1):**
     - In `token_auth_middleware`, if `path.startswith("/api/")` and `path not in PUBLIC_API_PATHS` and `not is_token_route(path)` and `extract_bearer_token(request)` is non-empty:
       - Try `authenticate_token(request, provider_names=("mobile",))` ONLY (never `"drain"` or arbitrary narrow tokens!).
       - If a `"mobile"` `TokenPrincipal` is verified, attach `request.state.token_principal = principal` and `request.state.token_authenticated = True`.
       - Otherwise fall through to `auth_middleware` / `gated_auth_middleware`.
   - **`_require_token(request)` in `hermes_cli/web_server.py`:**
     - Update `_require_token(request)` to ALSO accept `getattr(request.state, "token_authenticated", False) is True` (so routes calling `_require_token(request)` directly work with `TokenPrincipal`), **AND** enforce profile scope (below).
   - **Profile-scope enforcement for profile-bound `TokenPrincipal` on REST routes:**
     - Add a shared helper `check_mobile_token_profile_scope(request)` invoked inside `_token_auth_seam` (or `token_auth_middleware`) whenever `request.state.token_principal` has `provider == "mobile"` and `profile_scope != "host"` (i.e. `pinned_profile = "<name>"`):
       - Reuse the exact same profile validation rules as `hermes_cli/dashboard_auth/native_http.py::_check_profile_scope`:
         - If `?profile=` (query param) or JSON body `"profile"` names a profile other than `pinned_profile` (or `"all"` on `/api/profiles/sessions` / `recents_profile` on `/api/profiles/sessions/sidebar`), reject with `403 {"detail": "profile_scope_mismatch"}`.
         - Bind `grant_home_scope({"profile_id": str(_resolve_profile_dir(pinned_profile).resolve())})` around `call_next(request)` so implicit/omitted `?profile=` selectors resolve inside the pinned profile's home, never the launch profile's!
         - Also allow `DELETE /api/auth/devices/{device_id}` and `PUT /api/auth/devices/{device_id}/push` ONLY when `{device_id}` matches the token's own `device:<id>` scope (whereas a `host`-scoped mobile token or local operator session may manage devices, or a mobile token may manage its own device — see **D6**).

#### D5. `POST /api/auth/pair` Contract (`hermes_cli/dashboard_auth/routes.py`)
1. **Public allowlisting:**
   - Add `"/api/auth/pair"` to `PUBLIC_API_PATHS` in `hermes_cli/dashboard_auth/public_paths.py` (exact match). Because `middleware.py` and `web_server.py` both import `PUBLIC_API_PATHS`, both `auth_middleware` and `gated_auth_middleware` allow `POST /api/auth/pair` without an existing session/token, while `host_header_middleware` still blocks DNS rebinding.
2. **Request JSON body (`_MobilePairBody`, `extra="forbid"`):**
   ```json
   {
     "pair_code": "ABCD-EFGH",
     "device_name": "Pixel 9 Pro",
     "platform": "android",
     "app_version": "0.1.0"
   }
   ```
   - `pair_code`: non-empty string (`1..64` chars).
   - `device_name`: non-empty string (`1..128` chars, stripped).
   - `platform`: `Literal["android", "ios"]` (accept `"android"` in Wave 1).
   - `app_version`: non-empty string (`1..64` chars).
3. **Response JSON (`200 OK`, `Cache-Control: no-store`):**
   ```json
   {
     "server_id": "<32-hex from read_or_create_install_id()>",
     "server_name": "<hostname or configured server name>",
     "device_id": "dev_<12 hex>",
     "bearer_token": "hm_dev_<12 hex>_<43-char urlsafe secret>",
     "default_profile": "default",
     "profile_scope": "host",
     "endpoints": [
       { "url": "https://hermes.tailnet.ts.net", "kind": "tailscale" },
       { "url": "https://192.168.1.50:9119", "kind": "lan", "spki_sha256": "<base64 sha256>" }
     ]
   }
   ```
   - `server_id`: `read_or_create_install_id()` from `hermes_cli/install_identity.py`. If `None` (unpersistable root), fail `500` rather than returning an ephemeral ID.
   - `server_name`: `(load_config().get("dashboard") or {}).get("server_name") or platform.node() or "Hermes"`.
   - `default_profile`: `pinned_profile` if pinned, else `get_active_profile_name()` (or `"default"`).
   - `profile_scope`: `"host"` or `"profile:<name>"`.
   - `endpoints`: resolved via shared endpoint discovery helper in `mobile_tokens.py` (see **D8**); if called when `app.state.bound_host` / `bound_port` are known, includes the live listener endpoint(s) matching the CLI discovery format.
4. **Error codes:** `400` on malformed JSON/validation, `401` on invalid/expired/replayed `pair_code`, `429` (+ `Retry-After`) when IP rate limit is tripped.

#### D6. `DELETE /api/auth/devices/{device_id}` & `PUT /api/auth/devices/{device_id}/push`
1. **Authentication & Authorization:**
   - Authenticated via either:
     - `TokenPrincipal(provider="mobile")` (`token_authenticated=True`), OR
     - Verified operator session (`request.state.session` in gated mode, `native_http_principal`, or `_has_valid_session_token` in loopback mode).
   - **Ownership rule:**
     - On `PUT /api/auth/devices/{device_id}/push`: if caller is a mobile `TokenPrincipal`, `f"device:{device_id}"` MUST be in `principal.scopes` (a mobile device may update only its own push registration; otherwise `403`).
     - On `DELETE /api/auth/devices/{device_id}`: a mobile `TokenPrincipal` with `scope:host` OR matching `f"device:{device_id}"` may revoke (so a device can unpair itself via `DELETE`, and an operator session / host-scoped client can revoke a paired device); a profile-bound token (`scope:profile:<name>`) may ONLY delete its own `device_id` (`403` for other devices).
     - Unknown `device_id` -> `404`. Valid ID regex: `^dev_[0-9a-f]{12}$`.
2. **`DELETE /api/auth/devices/{device_id}` response:** `200 OK` `{"ok": true, "device_id": device_id, "revoked": true}` (`Cache-Control: no-store`). Revocation takes effect immediately for both future REST calls and `POST /api/auth/ws-ticket`.
3. **`PUT /api/auth/devices/{device_id}/push` request & validation (`extra="forbid"`):**
   ```json
   {
     "transport": "unifiedpush",
     "endpoint": "https://ntfy.example.com/up_...",
     "p256dh": "<base64url uncompressed 65-byte P-256 point>",
     "auth": "<base64url 16-byte WebPush auth secret>"
   }
   ```
   - `transport`: `Literal["unifiedpush", "fcm"]`.
   - When `transport == "unifiedpush"`: `endpoint` MUST be a valid `https://` URL (or `http://` ONLY if loopback/RFC1918/CGNAT? **No** — require `https://` URL with non-empty hostname and no credentials/fragment; reject `javascript:`, `file:`, `http://` public hosts; max 2048 chars).
   - When `transport == "fcm"`: `endpoint` holds the FCM registration token (`16..4096` non-whitespace printable ASCII chars; no URL requirement).
   - `p256dh`: required base64url (unpadded or padded) decoding to **exactly 65 bytes** starting with `0x04` (uncompressed ANSI X9.62 P-256 public key point, verified via `cryptography.hazmat.primitives.asymmetric.ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), raw)` so off-curve/invalid points are rejected with `400`).
   - `auth`: required base64url decoding to **exactly 16 bytes** (RFC 8291 authentication secret).
   - Response: `200 OK` `{"ok": true, "device_id": device_id, "transport": transport}`.

#### D7. `POST /api/auth/ws-ticket` + `/api/ws` Subprotocol Auth with `TokenPrincipal` & Scope Isolation
1. **`POST /api/auth/ws-ticket` (`hermes_cli/dashboard_auth/routes.py`):**
   - Accept EITHER `request.state.session` OR `request.state.token_principal` (when `request.state.token_authenticated` is `True` and `"mobile"` in `principal.scopes`).
   - When authenticated via `MobileTokenProvider` (`TokenPrincipal`):
     - Re-verify device is not revoked; resolve `profile_scope` (`"host"` vs `"profile:<name>"`).
     - Set `user_id = principal.principal` (`"mobile:<device_id>"`), `provider = "mobile"`, `issuer = ""`.
     - If `profile_scope == "host"`: `extra = {"profile_scope": "host"}`.
     - If `profile_scope == "profile:<name>"` (`pinned_profile = name`): resolve `profile_home = str(_resolve_profile_dir(name).resolve())`, set `extra = {"profile_scope": "profile", "profile_home": profile_home}`.
     - Mint via `ws_tickets.mint_ticket(user_id=user_id, provider=provider, issuer=issuer, extra=extra)` (30s TTL, single-use) and emit `AuditEvent.WS_TICKET_MINTED`.
   - Existing `Session` / `webapp_sign_in` behavior remains intact when `request.state.session` is present.
2. **WebSocket subprotocol redemption (`hermes_cli/web_server_chat.py::_consume_ws_ticket`):**
   - `Sec-WebSocket-Protocol: hermes-gateway-v1, hermes-gateway-ticket.<ticket>` is ALREADY parsed by `_gateway_ws_ticket_from_subprotocol(ws)` in `web_server_boundary.py` and echoed back as `Sec-WebSocket-Protocol: hermes-gateway-v1` only (never echoing the ticket).
   - Update `_consume_ws_ticket` to ALSO copy `info.get("profile_scope")` (when present) onto `ws._hermes_auth_identity["profile_scope"]` and `info.get("profile_home")` onto `ws._hermes_ticket_profile_home`!
   - Also check `ws._hermes_auth_identity` when `provider == "mobile"`: if `user_id` is `"mobile:<device_id>"`, check `mobile_tokens.is_device_active(device_id)` (though the ticket itself is 30s single-use, checking active status rejects a ticket whose device was revoked in the <30s window!).
3. **Fixing `chat_ws.py` `profile_scope` (`hermes_cli/web_routers/chat_ws.py:673-694`):**
   - **Current bug:** line 676 unconditionally did `identity = {**identity, 'profile_scope': 'host'}`.
   - **Binding fix:**
     - Preserve `identity['profile_scope']` if already stamped by the ticket (`"host"` or `"profile"`). Only default to `'host'` (`identity.setdefault('profile_scope', 'host')`) when the ticket/legacy token did not specify `'profile_scope'` AND `ticket_home` is unset!
     - If `ticket_home` is set, resolve `served = _authority_for_ticket_home(authority, ticket_home)` (4403 if unserved), stamp `ws.scope['hermes.session_authority'] = served`, and keep `identity['profile_scope'] = 'profile'` when the ticket was profile-bound (so `AuthorityConnection.host_scoped` is `False`!).
     - Ensure `identity` includes `instance_id: served.instance_id` and `profile_id: served.profile_id` when `authority`/`served` is present so `AuthorityConnection.__init__` (`session_controls.py:171-172`) grants full capabilities (`session:create`, `session:read`, `session:submit`, `session:control`, `session:approve`, `session:respond`).

#### D8. `hermes mobile` CLI (`hermes_cli/subcommands/mobile.py` + `hermes_cli/main.py`)
1. **Subcommands wired in `hermes_cli/main.py` (`build_mobile_parser`) + `hermes_cli/subcommands/mobile.py`:**
   - `hermes mobile pair [--profile <name>] [--host <host>] [--port <port>] [--ttl <seconds>] [--no-qr] [--json]`
     - Validates `--profile` if given (`validate_profile_name` + `profile_exists`). Default: `profile_scope = "host"`. With `--profile <name>`: `profile_scope = "profile:<name>"`.
     - Mints single-use pair code via `mobile_tokens.create_pair_code(...)`.
     - Discovers reachable endpoints (in priority order):
       1. **Public / Tailscale Serve (`kind: "public"` or `"tailscale"`):** checks `dashboard.public_url` / `webapp.public_url` (or `tailscale serve status --json` / `tailscale status --json` with bounded `timeout=2` subprocess checks per HX006: `Self.DNSName` -> `https://<dns_name>` if Tailscale Serve proxies the dashboard port, else `https://<dns_name>:<port>` or `http://<tailscale_ip>:<port>`). Never fail pairing if `tailscale` binary is absent or times out.
       2. **Tailscale IP (`kind: "tailscale"`):** Tailscale `100.64.0.0/10` IPv4 from `tailscale ip -4` / `tailscale status --json` (`TailscaleIPs`), using TLS `https://` if TLS cert configured else `http://`.
       3. **LAN (`kind: "lan"`):** non-loopback RFC1918 / local interface IPv4 (via UDP socket connect probe to `192.0.2.1` or `ip`/`ifconfig`/netifaces-free stdlib, never binding/sending packets) with bound/configured port (`dashboard.port` / rendezvous `host_rendezvous.read_record` / default `9119`).
     - **SPKI SHA-256 fingerprint:** When TLS is active (`dashboard.tls_cert` / `ssl_certfile` or probing `https://` localhost/rendezvous cert, or `tailscale cert`), compute `base64(sha256(SubjectPublicKeyInfo_DER))` using `cryptography.x509.load_pem_x509_certificate` -> `public_key().public_bytes(Encoding.DER, PublicFormat.SubjectPublicKeyInfo)` and attach `"spki_sha256": "<base64>"` to the corresponding endpoint entry.
     - **QR URI & manual output:**
       - Encodes `hermes://pair?v=1&url=<url_encoded_primary_endpoint>&code=<pair_code>&server_id=<server_id>&name=<url_encoded_server_name>&scope=<host|profile:name>` (plus optional `&spki=<base64>` when self-signed TLS is used, and `&endpoints=<base64url json>` or `&e=...` if multiple endpoints exist — keep QR byte length compact `< 512` chars!).
       - Note: QR payload carries **ONLY** the short-lived `pair_code` (never a bearer token!).
       - Renders terminal ASCII QR if `qrcode` is available (best-effort optional import, fallback to URI + large clear manual `URL` + `Pair Code: XXXX-XXXX` + `Expires in: 5m` display; never fail if `qrcode` is not installed).
       - Supports `--json` for machine-readable output (for tests and scripts).
   - `hermes mobile list [--json]`
     - Lists all paired devices (`device_id`, `device_name`, `platform`, `app_version`, `profile_scope`, `created_at`, `last_seen_at`, `revoked_at`, `push_registered: bool`). Never prints salts or hashes.
   - `hermes mobile revoke <device_id> [--all] [--json]`
     - Revokes `<device_id>` (or all active devices with `--all`), exits non-zero if `<device_id>` not found unless `--all`.
2. **Docs drift check:** `hermes mobile` is an argparse subcommand (not a slash command or `DEFAULT_CONFIG` key), so `check_docs_drift.py` is unaffected, and we should still avoid adding any undocumented `DEFAULT_CONFIG` keys in 1A.

---

### Wave 1B: Gemini Live Token, `voice.transcript.append`, `profiles.activity` & Wire Fixtures

#### D9. Gemini Live Ephemeral Token (`tools/voice_gemini_live.py` + `POST /api/audio/gemini-live/token`)
1. **Route & Auth (`hermes_cli/web_routers/audio.py` + `hermes_cli/web_models.py`):**
   - Route: `POST /api/audio/gemini-live/token` accepting optional query param `profile: Optional[str] = None` and optional JSON body `GeminiLiveTokenRequest` (`extra="forbid"`, fields: `resumption_handle: Optional[str] = None`, `voice: Optional[str] = None`).
   - Register `"/api/audio/gemini-live/token"` with `register_token_route("/api/audio/gemini-live/token", allow_session_fallback=True)` so Android bearer tokens AND browser/Desktop auth both work.
   - Execute via `await _run_config_scoped(profile, lambda: mint_gemini_live_token(...))` (mirrors `/api/audio/voice-live/session`, uses `_config_profile_scope(profile)` + `asyncio.to_thread` without holding the global skills lock).
2. **Profile-scoped API key resolution (`tools/voice_gemini_live.py`):**
   - Resolve `GEMINI_API_KEY` then `GOOGLE_API_KEY` strictly via `agent.secret_scope.get_secret(...)` inside `_config_profile_scope(profile)` (never raw `os.environ` directly in multiplex mode, honoring `UnscopedSecretError` / `HX004` / `PS-P06`).
   - Note: `load_config()` under `_config_profile_scope(profile)` reads optional `voice.gemini_live` overrides from the profile's `config.yaml` (e.g., `model`, `voice`, `instructions`), WITHOUT adding undocumented leaves to `DEFAULT_CONFIG` unless also documented in `website/docs/user-guide/configuration.md` (to keep `test_docs_drift.py` green — **either** document `voice.gemini_live.*` in `website/docs/user-guide/configuration.md` if added to `config_defaults_voice.py`, **or** keep defaults as module constants in `tools/voice_gemini_live.py` reading `(load_config().get("voice") or {}).get("gemini_live") or {}`). Recommend keeping defaults in `tools/voice_gemini_live.py` (like `tools/voice_live.py` constants) OR documenting them in `configuration.md` if put in `VOICE_DEFAULTS`.
   - If no key resolves: raise `ValueError("GEMINI_API_KEY or GOOGLE_API_KEY is not configured for this profile")` -> mapped to HTTP `503` (same pattern as `create_webrtc_session`).
   - **Invariant:** The raw `GEMINI_API_KEY` / `GOOGLE_API_KEY` NEVER leaves the host or appears in responses/logs.
3. **Google `v1beta/auth_tokens` request payload:**
   - Endpoint: `POST https://generativelanguage.googleapis.com/v1beta/auth_tokens`
   - Headers: `{"x-goog-api-key": api_key, "Content-Type": "application/json"}`
   - Timeout: `timeout=30` (`S113` / `HX006` compliant).
   - Default model: `"models/gemini-2.5-flash-native-audio-latest"` (configurable via `voice.gemini_live.model`, normalized with `"models/"` prefix).
   - Default voice: `"Aoede"` (or `"Kore"` / configured `voice.gemini_live.voice`, overridden by optional validated request `voice`).
   - Timestamps: `now = datetime.now(timezone.utc)`, `expireTime = (now + timedelta(minutes=30)).strftime("%Y-%m-%dT%H:%M:%SZ")`, `newSessionExpireTime = (now + timedelta(minutes=2)).strftime("%Y-%m-%dT%H:%M:%SZ")`.
   - Request JSON body:
     ```json
     {
       "uses": 1,
       "expireTime": "<ISO-8601 UTC +30m>",
       "newSessionExpireTime": "<ISO-8601 UTC +2m>",
       "bidiGenerateContentSetup": {
         "model": "models/gemini-2.5-flash-native-audio-latest",
         "generationConfig": {
           "responseModalities": ["AUDIO"],
           "speechConfig": {
             "voiceConfig": {
               "prebuiltVoiceConfig": { "voiceName": "Aoede" }
             }
           }
         },
         "systemInstruction": {
           "parts": [{ "text": "<GEMINI_LIVE_VOICE_PERSONA + optional profile extra instructions>" }]
         },
         "tools": [
           {
             "functionDeclarations": [
               {
                 "name": "hermes_delegate",
                 "description": "Delegate a user request that requires tools, memory, files, web lookup, or careful reasoning to the Hermes backend agent.",
                 "parameters": {
                   "type": "OBJECT",
                   "properties": {
                     "request": { "type": "STRING", "description": "Self-contained task or question for Hermes." },
                     "urgent": { "type": "BOOLEAN", "description": "True if user wants immediate interruption of any prior work." }
                   },
                   "required": ["request"]
                 }
               },
               {
                 "name": "hermes_status",
                 "description": "Check the status of currently running Hermes work, background subagents, or pending approval prompts.",
                 "parameters": {
                   "type": "OBJECT",
                   "properties": {
                     "include_subagents": { "type": "BOOLEAN", "description": "Include active subagent details." }
                   }
                 }
               },
               {
                 "name": "hermes_control",
                 "description": "Send a safe control signal to the active Hermes session (interrupt or check pending prompt). Never self-approves destructive/sudo/secret prompts.",
                 "parameters": {
                   "type": "OBJECT",
                   "properties": {
                     "action": { "type": "STRING", "enum": ["interrupt", "list_pending"] }
                   },
                   "required": ["action"]
                 }
               }
             ]
           }
         ],
         "inputAudioTranscription": {},
         "outputAudioTranscription": {},
         "contextWindowCompression": { "slidingWindow": {} },
         "sessionResumption": {}
       },
       "fieldMask": "model,generationConfig,systemInstruction,tools,inputAudioTranscription,outputAudioTranscription,contextWindowCompression"
     }
     ```
   - **Critical `fieldMask` & `sessionResumption` rule:**
     - `fieldMask` locks **exactly** `model,generationConfig,systemInstruction,tools,inputAudioTranscription,outputAudioTranscription,contextWindowCompression`.
     - `sessionResumption` is **deliberately omitted** from `fieldMask` so it stays unlocked for client resumption/rotation.
     - If `resumption_handle` (non-empty string) is passed in the POST body, set `bidiGenerateContentSetup["sessionResumption"] = {"handle": resumption_handle}` (and return `"resumption_handle": resumption_handle` echo or let Android pass it in its own setup message on `BidiGenerateContentConstrained`).
   - **Persona invariant:** `GEMINI_LIVE_VOICE_PERSONA` explicitly instructs the voice layer that it cannot execute tools directly, must delegate real work via `hermes_delegate`, and can **never** self-approve `approval`, `clarify`, `sudo`, `secret`, or `vault.*` prompts.
4. **Response JSON (`200 OK`, `Cache-Control: no-store`):**
   ```json
   {
     "ok": true,
     "token": "auth_tokens/...",
     "ws_url": "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained",
     "model": "models/gemini-2.5-flash-native-audio-latest",
     "voice": "Aoede",
     "expires_at": "<expireTime>",
     "new_session_expires_at": "<newSessionExpireTime>"
   }
   ```

#### D10. `voice.transcript.append` Canonical Contract & Security Boundary (`tui_gateway/contracts/canonical.py` + `gateway/session_controls.py`)
1. **Contract (`tui_gateway/contracts/canonical.py`):**
   - Declare via `canonical_method("voice.transcript.append", params=VoiceTranscriptAppendParams, result=VoiceTranscriptAppendResult, doc=...)`.
   - `VoiceTranscriptAppendParams(CanonicalSessionParams)` (inherits `profile: str | None = None`, `session_id: str`, and `extra="forbid"` from `Params`):
     - `client_turn_id: str` (non-empty, `1..128` chars, `^[A-Za-z0-9._:-]+$`)
     - `role: Literal["user", "assistant"]` (**strictly excludes `"system"` and `"tool"`**)
     - `text: str` (non-empty after strip, max `32768` chars)
     - `timestamp: float | None = None` (optional finite epoch seconds; clamped/defaulted server-side to `time.time()` if omitted)
     - `interrupted: bool | None = None`
   - Because `Params` has `extra="forbid"`, any caller-supplied routing, credential, `api_content`, `tool_calls`, `system`, or unknown fields are rejected automatically by contract validation (and also explicitly guarded in `session_controls.py` with `AuthorityRefusal('invalid_params')`).
   - `VoiceTranscriptAppendResult(Result)` (`extra="forbid"`):
     - `session_id: str`
     - `client_turn_id: str`
     - `row_id: int`
     - `deduplicated: bool`
     - `revision: int`
2. **Authorization & ownership (`gateway/session_controls.py`):**
   - Register `'voice.transcript.append'` in `AuthorityConnection.handlers()`.
   - Must require:
     1. Exact attachment: `if ref.session_id not in self.subscriptions: raise AuthorityRefusal('permission_denied')` (same gate as `submission` / `prompt.submit`).
     2. Capability & actor ownership: `self.authority.authorize(self.actor, ref, 'session:submit')` (verifies profile match, `'session:submit'` capability, live/restorable session existence, and `same_owner` / `'session:operator'`).
     3. Validate `client_turn_id`, `role in ("user", "assistant")`, non-empty `text`, finite `timestamp` (reject NaN/Inf/negative), no extra keys.

#### D11. Warm `AIAgent` + SQLite Tail Synchronization, Alternation & `voice_context` Dedup
1. **Serialization at turn boundary (`gateway/session_controls.py` + `gateway/session_authority.py`):**
   - Acquire `live = authority.sessions[ref.session_id]`, then acquire `async with live.claim_gate:` -> `async with live.mutation_lock:` (strictly matching `_claim_next`'s lock order at `session_authority.py:1135`).
   - Check if a turn is currently executing on the session: if `ref.session_id in authority.executing` or `authority._handle(ref).execution_state in ('running', 'unknown')`, raise `AuthorityRefusal('session_busy')` so the client retries after `message.complete` (never mutates a live turn mid-flight).
   - Resolve `target = authority.physical_target(ref)` (the current compression-tip `session_id`!).
2. **Idempotent `(session_id, client_turn_id)` deduplication & SQLite tail append (`persistence/sqlite/conversation/_store/messages.py`):**
   - Inside ONE SQLite write transaction (`_execute_write` on `store`, checking `_check_transcript_write_guards(..., reject_active_turn_lease=True, reject_active_compression_lock=True)`):
     - Encode deterministic idempotency marker in `platform_message_id = f"voice:{client_turn_id}"` AND `display_metadata = {"voice_turn": True, "client_turn_id": client_turn_id, **({"interrupted": True} if interrupted else {})}` (leaving `display_kind = None` so `read_conversation` and UI transcript projection include it as a normal conversational turn!).
     - Query `SELECT id FROM messages WHERE session_id = ? AND platform_message_id = ? AND active = 1 LIMIT 1` (also check lineage if needed, or tip `target`):
       - If found, **no-op insert** and return `(existing_row_id, deduplicated=True, current_revision)`.
     - **Alternation check (`user`/`assistant`):**
       - Query `latest_conversation_role(holder, target)` (last active non-meta/non-system role):
         - If `role == "assistant"` and last role != `"user"` (e.g., `None` or `"assistant"` or `"tool"`): raise `AuthorityRefusal('invalid_state', detail='assistant voice turn requires preceding user turn')` (rejects out-of-order assistant turns or double-commits after a delegated Hermes turn!).
         - If `role == "user"` and last role == `"user"`: check if that trailing `"user"` row has `display_metadata.voice_turn == True`; if not or if strict alternation is required, either refuse `'invalid_state'` OR coalesce? **Binding rule:** For `role == "user"` when the active tail is already a `voice_turn` `"user"` row (e.g. user spoke, barge-in interrupted before any assistant response, then user spoke again), update/coalesce is NOT allowed if it would mutate a row already seen by an LLM; instead, check whether that trailing `"user"` row is an unanswered `voice_turn` row (`api_content IS NULL`) — if it IS an unanswered `voice_turn` row, insert a synthetic minimal `assistant` interruption marker OR merge? **Cleaner & cache-safe:** reject consecutive same-role appends ONLY for `"assistant"` without preceding `"user"`, and if `"user"` follows an unanswered `"user"` `voice_turn` row, append a brief `assistant` row `"(interrupted)"` (marked `voice_turn: True`) before the new `"user"` row in the SAME transaction — OR if the caller explicitly sends `"user"` after `"user"` without an assistant turn, reject with `AuthorityRefusal('invalid_state')` unless `coalesce`? Wait: look at `Plan.md` §2.2 & task body:
           *"serialized at the turn boundary to keep `user`/`assistant` alternation valid"* — rejecting `role == last_role` (or `role == "assistant"` when `last_role != "user"`, and `role == "user"` when `last_role == "user"`) OR coalescing unanswered voice-user tail? Wait: why would `user` ever follow `user` in Gemini Live? In Gemini Live, if the user interrupts before Gemini replies, the user spoke Turn 1 (`turnComplete` didn't happen or `interrupted` happened) and then speaks Turn 2! If Android sends `user` for Turn 1 and then `user` for Turn 2 with no `assistant` in between, refusing with `invalid_state` would drop Turn 2 unless Android buffers or the server handles it!
           **Therefore (binding rule):**
           1. `role == "assistant"` MUST have `last_role == "user"`; otherwise refuse with `AuthorityRefusal('invalid_state')`.
           2. `role == "user"` when `last_role != "user"`: append `"user"` row normally.
           3. `role == "user"` when `last_role == "user"` (consecutive user utterance after a silent/cancelled turn): insert a synthetic `role="assistant", content="[Voice response interrupted]"` (`display_metadata={"voice_turn": True, "synthetic_alternation": True}`) immediately before the `"user"` row in the same atomic SQLite transaction (and mirror both dicts onto the warm `AIAgent` tail), guaranteeing strict `user`/`assistant` alternation in SQLite AND in-memory without mutating any prior row!
     - Bump `sessions.message_count` and `sessions.last_activity_at` / `runtime_revision` in the same transaction (or via `store.runtime` / `sessions` update).
3. **Warm in-memory `AIAgent` tail synchronization:**
   - Look up `agent = authority.agent(ref)` (which resolves `_resident_agent_for` / `_cached_agent_for` via `running_key(runner, live.route, ref.session_id)`).
   - If `agent is not None` and `getattr(agent, "session_id", None) == target`:
     - Construct the exact dict(s) matching `read_conversation` / `AIAgent._session_messages` shape (`{"role": role, "content": text, "timestamp": ts, "message_uid": uid, "platform_message_id": f"voice:{client_turn_id}", "_row_id": row_id, "_db_persisted": True, "display_metadata": ...}`).
     - Acquire `getattr(agent, "_session_persist_lock", nullcontext())` and append the dict(s) **at the tail** of `agent._session_messages` (ONLY if `platform_message_id` is not already in `agent._session_messages`), and append to `agent._db_flush_scan_prefix` / `_db_store_uid_scope` or keep `_db_persisted = True` so `session_persistence.py` never re-flushes them.
     - **CRITICAL:** Call `await authority.runner._refresh_agent_cache_message_count(live.route, target)` so `_agent_cache[session_key]`'s `cached_mc` matches the updated SQLite `sessions.message_count` — otherwise `_lookup_cached_agent` on the next `prompt.submit` would falsely evict the warm `AIAgent` and bust prompt caching!
   - Also publish a `session.transcript.appended` or `sessions.changed` / `message.complete`-free update? Note: do NOT emit `message.complete` (which signals an agent turn completed). Existing `sessions.changed` watcher / live timeline observer sees the persisted row, and the calling client already knows from the `voice.transcript.append` RPC result (`row_id`, `revision`, `deduplicated`).
4. **Prompt-cache preservation (`voice_context` omission on `prompt.submit`):**
   - In `gateway/session_authority.py::_submit` (and `gateway/session_surface.py`), when `request.payload` has `surface == 'voice-live'` and non-empty `voice_context`:
     - Query the session's active persisted voice turns (`SELECT role, content FROM messages WHERE session_id = ? AND active = 1 AND platform_message_id LIKE 'voice:%' ORDER BY id`).
     - Strip from `voice_context` any line/turn whose normalized `(role, content)` or normalized text matches one of those already-persisted `voice:%` turns (e.g., lines formatted as `User: ...` / `Assistant: ...` or bare line text matching a persisted voice turn).
     - If nothing uncommitted remains after stripping, drop `voice_context` (store only `surface: "voice-live"` in `surface_v1`) so `_voice_live_note` emits only `VOICE_LIVE_TURN_NOTE` without duplicating already-persisted transcript turns!

#### D12. `profiles.activity` Event (`tui_gateway/contracts/events.py` + Emitter & Watcher)
1. **Contract (`tui_gateway/contracts/events.py`):**
   - `class ProfilesActivityPayload(Payload):` (`extra="forbid"` inherited from `Payload`):
     - `profile: str`
     - `session_id: str | None = None`
     - `unread_count: int = Field(ge=0)`
     - `open_request_count: int = Field(ge=0)`
     - `pending_request_kinds: list[str] = Field(default_factory=list)`
   - Registered via `event("profiles.activity", ProfilesActivityPayload, doc="Metadata-only profile unread/open-request rollup; emitted to host-scoped connections (and matching profile for bound tokens).")`.
   - **Strict privacy invariant:** Payload MUST NEVER contain message text, prompt text, approval commands, file paths, or tool arguments. `pending_request_kinds` contains ONLY closed kind strings (`"approval"`, `"clarify"`, `"sudo"`, `"secret"`, `"vault"`, `"connection"`).
2. **Metadata calculation (`compute_profile_activity`):**
   - Enumerates candidate profiles via `profiles_to_serve(multiplex=True)` (which uses `named_profile_has_identity` and `named_profile_is_deleted`, automatically skipping tombstoned `.deleted` directories and markerless directories).
   - For each `(profile_name, home)`:
     - Enter `_profile_runtime_scope(home, hydrate_secrets=False)` (from `gateway/run.py`) when computing/reading profile state.
     - **Unread count:** Open `<home>/state.db` read-only (`open_persistence_reader(home)` if DB exists, else `0`), count non-archived, non-hidden sessions where `session_unread(row)` is `True` (`last_read_at IS NOT NULL and last_active > last_read_at`), and track `latest_session_id` (most recent active/unread or open-request session id, or `None`).
     - **Open request count & kinds:** Inspect the profile's live `SessionAuthority` (`authority_for_home(runner, home)`):
       - From `live.controls.pending` across `authority.sessions`: add `"approval"` / `"clarify"` per open prompt.
       - From `gateway.session_server_requests.open_requests(live.event_stream, sid)`: map `method` (`"sudo"`, `"secret"`, `"clarify"`, `"vault.*"` -> `"vault"`), filtering strictly to `gateway.session_prompt_hooks.PERSON_METHODS` (never window-only requests like `preview.read`/`tour`).
       - From `gateway.session_connections.pending_connection(authority, sid)`: add `"connection"` if open.
       - `open_request_count` = total open person-answerable requests; `pending_request_kinds` = `sorted(set(kinds))`.
3. **Scope-gated emission (`tui_gateway/ws.py` + `tui_gateway/server.py`):**
   - In `tui_gateway/ws.py`, when `authority_connection = _authority_connection(...)` is created, stamp onto `transport`:
     - `transport.host_scoped = authority_connection.host_scoped`
     - `transport.bound_profile = served_profile_name(authority_connection.authority.profile_id)`
   - Add `broadcast_profile_activity(payload: dict)` in `tui_gateway/server.py` (alongside `_broadcast_global_event`):
     - Validates `payload` against `ProfilesActivityPayload` (when `registry.check_payload` / `HERMES_TEST_ISOLATION` is active).
     - For each `transport` in `_live_transports`:
       - If `getattr(transport, "host_scoped", False)` is `True` -> send `profiles.activity` for **every** profile.
       - Else (profile-bound connection, `host_scoped is False`) -> send **ONLY** if `payload["profile"] == getattr(transport, "bound_profile", None)`.
   - Trigger emission on:
     1. Live prompt open/settle (`session_prompt_hooks` / `PendingControls` / `session_server_requests`) and `session.mutate(unread)` / turn settlement, AND
     2. Change-watcher state.db digest change (`tui_gateway/change_watcher.py`), deduplicated against a per-profile last-emitted snapshot `(session_id, unread_count, open_request_count, tuple(pending_request_kinds))`.

#### D13. Contract Generation & Cross-Repo Wire Fixtures
1. **Generator:** Run `scripts/hermes-python scripts/gen_gateway_contracts.py` after adding `voice.transcript.append` and `profiles.activity` so `apps/shared/src/gateway-contract.generated.ts` and `apps/shared/src/gateway-contract.openrpc.json` are updated and committed in `hermes-agent-wave1`.
2. **Exported Android JSON Fixtures (`/home/jason/projects/hermes-android/fixtures/wave1/`):**
   Export schema-validated canonical JSON wire fixtures (committed in `/home/jason/projects/hermes-android` with message `fixtures: export Wave 1 canonical wire fixtures`) covering:
   - `gateway.ready.json`
   - `profiles.activity.json`
   - `voice.transcript.append.json` (request + result)
   - `prompt.submit.json` (voice-live delegation request + result)
   - `session.events.since.json` (request + result with `open_requests` & `snapshot_required` examples)
   - `server_requests.json` (`approval.request`, `clarify`, `sudo`, `secret`, `vault.unlock_prompt`, `vault.code`, `vault.save_login`, `request.cancel`)
   - `auth_pair.json` (`POST /api/auth/pair` request + response + `POST /api/auth/ws-ticket` response + `PUT /api/auth/devices/{device_id}/push` request)
   - `gemini_live_token.json` (`POST /api/audio/gemini-live/token` request + response)
   Each fixture file MUST be generated/validated in Python against the actual Pydantic contract / route schemas (not hand-typed prose) via a reproducible helper test/script in `hermes-agent-wave1`.

---

## 3. Owned Files Matrix

To keep Wave 1A and Wave 1B clean and avoid uncoordinated edits:

### Wave 1A (`t_36ad92e6`, `coder`)
| File | Status | Responsibility |
|---|---|---|
| `hermes_cli/dashboard_auth/mobile_tokens.py` | **NEW** | Host-root device/pair-code store (`0600`, atomic, flock), `MobileTokenProvider`, rate limiter, endpoint + SPKI discovery, QR URI builder |
| `hermes_cli/dashboard_auth/audit.py` | Modify | Add `MOBILE_*` `AuditEvent` members and `"pair_code"`, `"bearer_token"` to `_REDACTED_FIELDS` |
| `hermes_cli/dashboard_auth/public_paths.py` | Modify | Add `"/api/auth/pair"` to `PUBLIC_API_PATHS` |
| `hermes_cli/dashboard_auth/token_auth.py` | Modify | Add `allow_session_fallback`, `register_token_route_pattern`, and `mobile` provider scope on `/api/*` + profile-scope guard |
| `hermes_cli/dashboard_auth/routes.py` | Modify | Add `POST /api/auth/pair`, `DELETE /api/auth/devices/{device_id}`, `PUT /api/auth/devices/{device_id}/push`; update `POST /api/auth/ws-ticket` for `TokenPrincipal` + `profile_scope`; register token routes |
| `hermes_cli/web_server.py` | Modify | Accept `token_authenticated` in `_require_token`; register `MobileTokenProvider` in `_configure_auth_gate` / startup without breaking empty-provider fail-closed tests |
| `hermes_cli/web_server_chat.py` | Modify | Propagate `profile_scope` + `profile_home` in `_consume_ws_ticket` and reject revoked mobile devices |
| `hermes_cli/web_routers/chat_ws.py` | Modify | Fix `identity['profile_scope']` default so profile-bound tickets keep `profile_scope != 'host'` |
| `hermes_cli/subcommands/mobile.py` | **NEW** | `build_mobile_parser` + `cmd_mobile` (`pair`, `list`, `revoke`) |
| `hermes_cli/main.py` | Modify | Wire `build_mobile_parser` / `cmd_mobile` |
| `tests/hermes_cli/test_mobile_auth_pairing.py` | **NEW** | Unit + FastAPI E2E + WS subprotocol + CLI + rate-limit + revocation + profile-scope tests |

### Wave 1B (`t_f7d3bfa3`, `coder` — runs after Wave 1A commits)
| File | Status | Responsibility |
|---|---|---|
| `tools/voice_gemini_live.py` | **NEW** | `GEMINI_LIVE_VOICE_PERSONA`, `3` coarse tool declarations, `mint_gemini_live_token` (`v1beta/auth_tokens`, `uses: 1`, `fieldMask`, `secret_scope` key lookup) |
| `hermes_cli/web_models.py` | Modify | Add `GeminiLiveTokenRequest` (`extra="forbid"`) |
| `hermes_cli/web_routers/audio.py` | Modify | Add `POST /api/audio/gemini-live/token` + `register_token_route("/api/audio/gemini-live/token", allow_session_fallback=True)` |
| `tui_gateway/contracts/canonical.py` | Modify | Add `VoiceTranscriptAppendParams`, `VoiceTranscriptAppendResult`, `canonical_method("voice.transcript.append", ...)` |
| `tui_gateway/contracts/events.py` | Modify | Add `ProfilesActivityPayload`, `event("profiles.activity", ...)` |
| `persistence/sqlite/conversation/_store/messages.py` | Modify | Add `append_voice_transcript(...)` (atomic SQLite write + `(session_id, client_turn_id)` dedup + alternation guard) |
| `gateway/session_surface.py` | Modify | Add `dedupe_voice_context(...)` stripping already-persisted `voice:%` turns from `voice_context` |
| `gateway/session_authority.py` | Modify | Integrate `dedupe_voice_context` in `_submit`; expose serialized tail append helper |
| `gateway/session_controls.py` | Modify | Register & implement `voice.transcript.append` (ownership, `session:submit`, SQLite + warm `AIAgent._session_messages` + `_refresh_agent_cache_message_count`) |
| `tui_gateway/ws.py` & `tui_gateway/server.py` & `tui_gateway/change_watcher.py` | Modify | Stamp `transport.host_scoped` / `bound_profile`; implement `compute_profile_activity` + `broadcast_profile_activity` using `_profile_runtime_scope(home)` and skipping tombstoned/markerless dirs |
| `apps/shared/src/gateway-contract.generated.ts` & `gateway-contract.openrpc.json` | Generated | Output of `scripts/hermes-python scripts/gen_gateway_contracts.py` |
| `tests/tui_gateway/test_voice_transcript_append.py`, `tests/tui_gateway/test_profiles_activity.py`, `tests/tools/test_voice_gemini_live.py` | **NEW** | Unit, isolation, contract (`HERMES_TEST_ISOLATION=1`), prompt-cache preservation, and `REDCHECK` verification |
| `/home/jason/projects/hermes-android/fixtures/wave1/*.json` | **NEW** | Exported canonical wire fixtures in `hermes-android` repo |

---

## 4. Verification Gate Commands & Required `REDCHECK`s

### Wave 1A Gate
```bash
cd /home/jason/projects/hermes-agent-wave1
scripts/run_tests.sh \
  tests/hermes_cli/test_mobile_auth_pairing.py \
  tests/hermes_cli/test_dashboard_token_auth.py \
  tests/hermes_cli/test_dashboard_auth_middleware.py \
  tests/hermes_cli/test_dashboard_auth_session_token_gate.py \
  tests/hermes_cli/test_dashboard_basic_auth_plugin_enable.py \
  tests/hermes_cli/test_webapp_socket_tickets.py \
  tests/hermes_cli/test_webapp_gated_sign_out.py
scripts/hermes-python scripts/check
```
**Required 1A `REDCHECK`s (prove test fails before fix / fails when invariant is violated):**
1. Replaying a used/expired `pair_code` returns `401` and 6th bad `pair_code` from one IP returns `429` with `Retry-After`.
2. Revoked device token immediately returns `401` on `POST /api/auth/ws-ticket` and REST routes.
3. Profile-bound token (`profile_scope = "profile:work"`) gets `403` on `?profile=default` / other profile REST calls AND `AuthorityConnection.host_scoped is False` over `/api/ws` (refuses sibling profile RPCs with `profile_mismatch`).
4. Empty `HERMES_HOME` (no basic/nous/session-token/mobile devices) still raises `SystemExit` on `_configure_auth_gate("0.0.0.0", ...)`.

### Wave 1B Gate
```bash
cd /home/jason/projects/hermes-agent-wave1
scripts/hermes-python scripts/gen_gateway_contracts.py
scripts/run_tests.sh \
  tests/tui_gateway/contracts/test_generated.py \
  tests/gateway/test_canonical_wire_contract.py \
  tests/ci/test_docs_drift.py \
  tests/tools/test_voice_gemini_live.py \
  tests/tui_gateway/test_voice_transcript_append.py \
  tests/tui_gateway/test_profiles_activity.py
scripts/hermes-python scripts/check
```
**Required 1B `REDCHECK`s:**
1. `POST /api/audio/gemini-live/token` never returns the raw `GEMINI_API_KEY`, resolves distinct keys across two on-disk profile homes (`_config_profile_scope`), and sends `fieldMask` locking all fields except `sessionResumption`.
2. `voice.transcript.append` rejects `role="system"`, rejects unsubscribed/foreign actors (`permission_denied`), deduplicates repeated `(session_id, client_turn_id)`, keeps warm `AIAgent._session_messages` + `message_count` synced (no cache eviction on next `prompt.submit`), and omits already-persisted voice turns from `voice_context`.
3. `profiles.activity` strips message text / tool args, delivers cross-profile updates ONLY to `host_scoped=True` transports, restricts `host_scoped=False` transports to their bound profile only, and skips tombstoned `.deleted` / markerless directories.
4. `scripts/hermes-python scripts/gen_gateway_contracts.py` + `tests/tui_gateway/contracts/test_generated.py` pass with zero diff; all JSON fixtures in `/home/jason/projects/hermes-android/fixtures/wave1/` validate cleanly against the Python contracts.
