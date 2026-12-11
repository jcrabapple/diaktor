# Wave 8 Wear OS Technical Specification (`projects/hermes-android`)

> **Authority Order:** `WAVE8_WEAR_SPEC.md > DIRECTION-wear.md (visual/UX) > WAVE2_ANDROID_SPEC.md > WAVE1_BACKEND_SPEC.md > DESIGN.md > Hermes Agent Android App - Plan.md`
>
> **Status:** Binding specification for Kanban tasks `t_9e557138` (`WAVE8-DESIGN`), `t_ad0410ce` (`WAVE8-CORE-SEC`), `t_6de08201` (`WAVE8-IMPL`), and `t_dcefac72` (`WAVE8-REVIEW`)
> **Target Codebase:** `/home/jason/projects/hermes-android` (branch `main`, base `4c48aaa`, Diaktor `v1.3.0` / `versionCode = 9`)
> **Backend Reference:** `/home/jason/projects/hermes-agent-wave1` (`hermes_cli/dashboard_auth/routes.py`, `hermes_cli/web_routers/audio.py`, `tui_gateway/contracts/`)
> **Target Device:** Google Pixel Watch 5 (Wear OS 6+, round AMOLED display, built-in speaker & microphone, rotary crown, Bluetooth A2DP / HFP / LE Audio, Wi-Fi / LTE / Wear Bluetooth IP proxy)
> **Generated:** 2026-12-10 (empirically verified against repository source, Google Maven AAR metadata, and live Gradle 8.9 / AGP 8.7.0 / Kotlin 2.0.21 build, Robolectric, and Lint probes)

---

## Implementer Summary

Wave 8 adds a standalone-capable Wear OS companion app (`:wear`, `minSdk = 30`, `compileSdk = 35`, `applicationId = "com.hermes.android"`) targeting Pixel Watch 5 alongside a Play-flavor-only Wear OS Data Layer pairing bridge in `:app` (`src/play`, keeping `src/foss` 100% free of Google Play Services). `:wear` connects directly to the Hermes gateway using `:core:protocol` (`HermesRestClient`, `JsonRpcGatewayClient`), shares Keystore AES-256-GCM credential and mTLS/Cloudflare Access storage via a newly extracted `:core:security` library module (`AndroidKeystoreTokenStore`, `ServerTransportAuthStore`), and drives a strictly half-duplex chained voice pipeline (`preferChainedDirectly = true`, `HermesStreamingAudioSessions` + `ChainedVoiceFallback` + `HermesVoiceService` with `telecomBridgeFactory = null`, zero Gemini Live WebSocket connections). Profile selection on the watch is restricted to a closed 2-way toggle between `"default"` and `"voice"`.

---

## 0. Verified Host, Toolchain & Dependency Baseline

### 0.1 Verified Host & Repository Baseline (`4c48aaa`)

| Check | Verified Value | Source / Command |
|---|---|---|
| Git HEAD | `4c48aaa` (`chore: bump version to 1.3.0 (versionCode 9)`), clean working tree | `git -C /home/jason/projects/hermes-android log -1 --oneline` |
| Git remote & card contract | `origin = https://github.com/jcrabapple/diaktor.git`; all Wave 8 cards specify `completion_contract = "local-only"` | `git remote -v`, `kanban_show` |
| JDK 21 (mandatory) | `/home/jason/.jdks/ms-21.0.9` (`java` is absent from default worker `PATH`; `JAVA_HOME` MUST be exported even for `./gradlew --stop`) | `ls /home/jason/.jdks` |
| Android SDK | `/home/jason/Android/Sdk` (`platforms/android-35` installed) | `ls /home/jason/Android/Sdk/platforms` |
| Host memory guard | 62 GiB RAM (`~40 GiB` available), 31 GiB swap; single-worker `--no-daemon --max-workers=1 -Dorg.gradle.parallel=false` + `JAVA_HOME=/home/jason/.jdks/ms-21.0.9 ./gradlew --stop` mandatory | `free -h` |
| Toolchain pins (`gradle/libs.versions.toml`) | Gradle `8.9`, AGP `8.7.0`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, `compileSdk = 35`, `targetSdk = 35`, `:app`/`:core:*` `minSdk = 28`, `composeBom = 2024.12.01` (`Compose 1.7.6`), `kotlinxCoroutines = 1.9.0`, `androidxCore = 1.13.1`, `robolectric = 4.17` | `gradle/libs.versions.toml:1-34` |
| Test XML counter script | `/var/home/jason/.hermes/skills/software-development/hermes-android-app/scripts/test_counts.py` (no `scripts/` dir exists inside `hermes-android`) | `ls /home/jason/projects/hermes-android` |
| Pristine cached XML test baseline | `:core:protocol:test = 67`, `:core:database:testDebugUnitTest = 13`, `:core:audio:testDebugUnitTest = 33`, `:app:testFossDebugUnitTest = 187`, `:app:testPlayDebugUnitTest = 25` (0 failures) | `python3 .../scripts/test_counts.py /home/jason/projects/hermes-android` |

### 0.2 Empirically Verified Wave 8 Dependency Pins (`D1` -- Binding)

Every candidate Wear OS and Play Services Wearable artifact on Google Maven (`dl.google.com/dl/android/maven2`) was audited for `aar-metadata.properties` (`minCompileSdk`, `minAndroidGradlePluginVersion`), `.kotlin_module` bytecode metadata version, Compose BOM `2024.12.01` (`1.7.6`) version drift, and verified in a live Gradle `8.9` + AGP `8.7.0` + Kotlin `2.0.21` + `minSdk 30` / `compileSdk 35` build (`compileDebugKotlin`, Robolectric `4.17` `testDebugUnitTest` with `createComposeRule()`, `assembleDebug`, and `lintDebug` with `0` errors).

| Catalog Key | Maven Coordinates | Pinned Version | AAR `minCompileSdk` / `minAgp` / Kotlin Metadata | Empirical Verification & Rejection Notes |
|---|---|---|---|---|
| `wearCompose` | `androidx.wear.compose:compose-foundation`<br>`androidx.wear.compose:compose-material`<br>`androidx.wear.compose:compose-navigation`<br>`androidx.wear.compose:compose-ui-tooling` | **`1.4.1`** | `34` / `1.0.0` / `(1, 8, 0)` | Resolves all `androidx.compose.*` transitives strictly to **`1.7.6`** (100% match with `composeBom = 2024.12.01`, zero BOM override) and `androidx.core:*` strictly to `1.13.1`. Includes built-in rotary crown scrolling in `ScalingLazyColumn`.<br>*Rejected:* `1.5.6` silently overrides `composeBom 2024.12.01` from `1.7.6` to `1.8.2` across 30+ Compose artifacts; `1.6.2` emits Kotlin `(2, 1, 0)` metadata (`kotlin-stdlib:2.1.20`); `1.7.2` requires `minCompileSdk = 37` and `minAgp = 9.1.0`. |
| `wearTiles` | `androidx.wear.tiles:tiles`<br>`androidx.wear.tiles:tiles-material`<br>`androidx.wear.tiles:tiles-testing` | **`1.4.1`** | `34` / `1.0.0` / Java bytecode | Clean compile, Robolectric unit test, and `0` lint errors on AGP `8.7.0` + `compileSdk 35`.<br>*Rejected:* `1.6.2` emits Kotlin `(2, 1, 0)` metadata (`kotlin-stdlib:2.1.20`). |
| `wearProtolayout` | `androidx.wear.protolayout:protolayout`<br>`androidx.wear.protolayout:protolayout-material`<br>`androidx.wear.protolayout:protolayout-expression` | **`1.2.1`** | `34` / `1.0.0` / Java bytecode | Exact transitive companion to `androidx.wear.tiles:1.4.1`, keeping `androidx.core:core` at `1.13.1`.<br>*Rejected:* `1.4.2` requires Kotlin `2.1.20` metadata. |
| `wearComplications` | `androidx.wear.watchface:watchface-complications-data-source-ktx` | **`1.2.1`** | `34` / `1.0.0` / `(1, 8, 0)` | Provides `SuspendingComplicationDataSourceService` and `ComplicationDataSourceUpdateRequester`, aligning with `protolayout-expression:1.2.1` and `coroutines:1.9.0`. |
| `wearOngoing` | `androidx.wear:wear-ongoing` | **`1.1.0`** | `34` / `8.1.1` / Java bytecode | Watch-face ongoing voice indicator (`OngoingActivity`, `Status`) while `HermesVoiceService` runs. |
| `wearToolingPreview` | `androidx.wear:wear-tooling-preview` | **`1.0.0`** | `34` / `1.0.0` / `(1, 8, 0)` | Round Wear device preview annotations (`WearDevices.SMALL_ROUND`, `WearDevices.LARGE_ROUND`). |
| `concurrentFutures` | `androidx.concurrent:concurrent-futures-ktx` | **`1.2.0`** | JVM / `(1, 8, 0)` | Bridges coroutines to `ListenableFuture` (`CallbackToFutureAdapter` + transitive `com.google.guava:listenablefuture:1.0`) for `TileService` without bundling the 3 MB `com.google.guava:guava` JAR. |
| `playServicesWearable` | `com.google.android.gms:play-services-wearable` | **`19.0.0`** | `minSdk 21` (`tasks:18.2.0`, `base:18.5.0`, `basement:18.4.0`) | Verified compile, dex, lint, and runtime classpath resolution. Allowed **ONLY** in `:wear` (`implementation`) and `:app` (`playImplementation` / `testPlayImplementation`). |
| `kotlinxCoroutines` (existing `1.9.0`) | `org.jetbrains.kotlinx:kotlinx-coroutines-play-services` | **`1.9.0`** | JVM / Kotlin `2.0.0` | Matches existing `kotlinxCoroutines = "1.9.0"` (`Task<T>.await()`). Allowed **ONLY** in `:wear` and `:app` `playImplementation` / `testPlayImplementation`. |

#### Exact `gradle/libs.versions.toml` Additions (Binding)

Append under `[versions]`:

```toml
wearMinSdk = "30"
wearCompose = "1.4.1"
wearTiles = "1.4.1"
wearProtolayout = "1.2.1"
wearComplications = "1.2.1"
wearOngoing = "1.1.0"
wearToolingPreview = "1.0.0"
concurrentFutures = "1.2.0"
playServicesWearable = "19.0.0"
```

Append under `[libraries]`:

```toml
# Wear OS Compose, Tiles, ProtoLayout, Complications & Data Layer (Wave 8)
androidx-wear-compose-foundation = { group = "androidx.wear.compose", name = "compose-foundation", version.ref = "wearCompose" }
androidx-wear-compose-material = { group = "androidx.wear.compose", name = "compose-material", version.ref = "wearCompose" }
androidx-wear-compose-navigation = { group = "androidx.wear.compose", name = "compose-navigation", version.ref = "wearCompose" }
androidx-wear-compose-ui-tooling = { group = "androidx.wear.compose", name = "compose-ui-tooling", version.ref = "wearCompose" }
androidx-wear-ongoing = { group = "androidx.wear", name = "wear-ongoing", version.ref = "wearOngoing" }
androidx-wear-tooling-preview = { group = "androidx.wear", name = "wear-tooling-preview", version.ref = "wearToolingPreview" }
androidx-wear-tiles = { group = "androidx.wear.tiles", name = "tiles", version.ref = "wearTiles" }
androidx-wear-tiles-material = { group = "androidx.wear.tiles", name = "tiles-material", version.ref = "wearTiles" }
androidx-wear-tiles-testing = { group = "androidx.wear.tiles", name = "tiles-testing", version.ref = "wearTiles" }
androidx-wear-protolayout = { group = "androidx.wear.protolayout", name = "protolayout", version.ref = "wearProtolayout" }
androidx-wear-protolayout-material = { group = "androidx.wear.protolayout", name = "protolayout-material", version.ref = "wearProtolayout" }
androidx-wear-protolayout-expression = { group = "androidx.wear.protolayout", name = "protolayout-expression", version.ref = "wearProtolayout" }
androidx-wear-watchface-complications-ktx = { group = "androidx.wear.watchface", name = "watchface-complications-data-source-ktx", version.ref = "wearComplications" }
androidx-concurrent-futures-ktx = { group = "androidx.concurrent", name = "concurrent-futures-ktx", version.ref = "concurrentFutures" }
play-services-wearable = { group = "com.google.android.gms", name = "play-services-wearable", version.ref = "playServicesWearable" }
kotlinx-coroutines-play-services = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-play-services", version.ref = "kotlinxCoroutines" }
```

---

## 1. Module Topology & Exact Boundaries

### 1.1 Wave 8 Acyclic Module Graph

```
        +-------------------------------+          +-------------------------------+
        |             :app              |          |             :wear             |
        |   (com.android.application)   |          |   (com.android.application)   |
        |   minSdk 28 | foss & play     |          |   minSdk 30 | Pixel Watch 5   |
        |  playImpl: wearable:19.0.0    |          |   impl: wearable:19.0.0       |
        |  fossImpl: ZERO Play Services |          |   NO :core:database / NO Live |
        +---+-------+-------+-------+---+          +-------+-----------+-----------+
            |       |       |       |                      |           |
            |       |       |       +----------+-----------+           |
            |       |       |                  |                       |
            |       |       v                  v                       v
            |       |  +------------+   +--------------+        +-------------+
            |       |  | :core:db   |   |:core:security|        | :core:audio |
            |       |  | (Room 2.7) |   | (Keystore +  |        | (Chained +  |
            |       |  +------------+   |  mTLS/CF +   |        |  VoiceSvc)  |
            |       |                   |  HandoffDTO) |        +------+------+
            |       |                   +------+-------+               |
            |       |                          |                       |
            +-------+--------------------------+-----------------------+
                                               |
                                               v
                                     +-------------------+
                                     |  :core:protocol   |
                                     |  (kotlin("jvm"))  |
                                     |  OkHttp/Ktor/RPC  |
                                     |  SPKI/Ticket/LAN  |
                                     +-------------------+
```

### 1.2 `:core:security` Extraction Contract (`D2` -- Binding)

1. **Gradle Configuration (`core/security/build.gradle.kts`, `settings.gradle.kts`):**
   - Add `":core:security"` to `settings.gradle.kts`.
   - Plugins: `alias(libs.plugins.android.library)`, `alias(libs.plugins.kotlin.android)`, `alias(libs.plugins.kotlin.serialization)`.
   - `namespace = "com.hermes.android.security"`, `compileSdk = 35`, `minSdk = 28`, `jvmTarget = "17"`, `testOptions.unitTests.isIncludeAndroidResources = true`.
   - Dependencies:
     - `api(project(":core:protocol"))`
     - `api(libs.androidx.datastore.preferences)`
     - `implementation(libs.androidx.core.ktx)`
     - `implementation(libs.kotlinx.coroutines.android)`
     - `implementation(libs.kotlinx.serialization.json)`
     - `testImplementation`: `libs.junit`, `libs.kotlinx.coroutines.test`, `libs.robolectric`, `libs.androidx.test.core`.
   - **Prohibition:** `:core:security` MUST NOT depend on `play-services-wearable`, Compose, Room, `:core:database`, `:core:audio`, or `:app`.

2. **Moved Classes & Compile-Safe Seam Resolution:**
   - Move `app/src/main/java/com/hermes/android/security/AndroidKeystoreTokenStore.kt` -> `core/security/src/main/java/com/hermes/android/security/AndroidKeystoreTokenStore.kt` keeping `package com.hermes.android.security` (`SecretKeyProvider`, `AndroidKeystoreSecretKeyProvider`, `AndroidKeystoreTokenStore`) and all AES-256-GCM (`AES/GCM/NoPadding`, 12-byte IV, 128-bit tag, `serverId` AAD, `BLOB_VERSION = 1`, plaintext buffer zeroing) semantics identical.
   - Move `app/src/main/java/com/hermes/android/security/ServerTransportAuthStore.kt` -> `core/security/src/main/java/com/hermes/android/security/ServerTransportAuthStore.kt` keeping `package com.hermes.android.security`:
     - **Verified cross-package dependency fix:** `ServerTransportAuthStore.kt:13` currently imports `com.hermes.android.ui.state.ServerTransportAuthSummary` (declared in `app/src/main/java/com/hermes/android/ui/state/Tier2UiState.kt:106-112`). Move `data class ServerTransportAuthSummary(...)` into `ServerTransportAuthStore.kt` under `package com.hermes.android.security`, and replace lines 106-112 of `Tier2UiState.kt` in `:app` with:
       ```kotlin
       typealias ServerTransportAuthSummary = com.hermes.android.security.ServerTransportAuthSummary
       ```
       This keeps every call site in `:app` (`HermesShellViewModel.kt`, `ControlPlaneScreens.kt:2206`, `Tier2UiState.kt:124`) binary- and source-compatible with zero UI file churn.
     - Add `fun getConfigForServer(serverId: String): TransportAuthConfig? = byServerId[serverId]` on `ServerTransportAuthStore` so `:app` (`play` flavor) can read active mTLS/Cloudflare Access transport credentials when the user explicitly confirms a phone-to-watch credential handoff.
   - Remain in `:app` (`app/src/main/java/com/hermes/android/security/`): `EncryptedBackupCodec.kt` (depends on `:app` `SettingsRepository` and UI theme enums) and `OidcLoopbackAuth.kt` (Custom Tabs phone browser PKCE).
   - Wire `implementation(project(":core:security"))` in `app/build.gradle.kts`.

3. **Shared Pure-Kotlin Wear Handoff Wire Models (`core/security/.../wear/WearHandoffModels.kt`):**
   - Placed in `package com.hermes.android.security.wear` inside `:core:security` (using only `kotlinx.serialization`, `EndpointDescriptor`, `HermesJson`, and `SecretRedactor`, with **zero** `com.google.android.gms.*` imports) so `:app` (`play`) and `:wear` share one authoritative schema without duplicating DTOs or polluting `:app` (`foss`) with Play Services.

### 1.3 `:wear` Module Contract (`D3` -- Binding)

1. **Gradle Configuration (`wear/build.gradle.kts`, `settings.gradle.kts`):**
   - Add `":wear"` to `settings.gradle.kts`.
   - Plugins: `alias(libs.plugins.android.application)`, `alias(libs.plugins.kotlin.android)`, `alias(libs.plugins.kotlin.serialization)`, `alias(libs.plugins.kotlin.compose)`.
   - `namespace = "com.hermes.android.wear"`.
   - `defaultConfig`:
     - `applicationId = "com.hermes.android"` (MUST match `:app` so Wear OS Data Layer `MessageClient` and `DataClient` authenticate same-package + same-certificate peer nodes).
     - `minSdk = libs.versions.wearMinSdk.get().toInt()` (`30`).
     - `targetSdk = libs.versions.targetSdk.get().toInt()` (`35`).
     - `compileSdk = libs.versions.compileSdk.get().toInt()` (`35`).
     - `versionCode = 30_000_009` (`30_000_000 + :app versionCode`, required by Google Play multi-APK rules for Wear OS APKs sharing `applicationId`).
     - `versionName = "1.3.0"`.
   - Dependencies:
     - `implementation(project(":core:protocol"))`
     - `implementation(project(":core:security"))`
     - `implementation(project(":core:audio"))`
     - `platform(libs.androidx.compose.bom)` (`2024.12.01`)
     - `libs.androidx.core.ktx`, `libs.androidx.activity.compose`, `libs.androidx.lifecycle.viewmodel.compose`, `libs.androidx.datastore.preferences`
     - `libs.androidx.compose.ui`, `libs.androidx.compose.ui.tooling.preview` (`debugImplementation` `ui.tooling`, `ui.test.manifest`)
     - `libs.androidx.wear.compose.foundation`, `libs.androidx.wear.compose.material`, `libs.androidx.wear.compose.navigation`, `libs.androidx.wear.compose.ui.tooling`
     - `libs.androidx.wear.ongoing`, `libs.androidx.wear.tooling.preview`
     - `libs.androidx.wear.tiles`, `libs.androidx.wear.tiles.material`
     - `libs.androidx.wear.protolayout`, `libs.androidx.wear.protolayout.material`, `libs.androidx.wear.protolayout.expression`
     - `libs.androidx.wear.watchface.complications.ktx`, `libs.androidx.concurrent.futures.ktx`
     - `libs.play.services.wearable`, `libs.kotlinx.coroutines.android`, `libs.kotlinx.coroutines.play.services`, `libs.kotlinx.serialization.json`
     - `testImplementation`: `platform(libs.androidx.compose.bom)`, `libs.junit`, `libs.kotlinx.coroutines.test`, `libs.turbine`, `libs.robolectric`, `libs.androidx.test.core`, `libs.androidx.compose.ui.test.junit4`, `libs.androidx.wear.tiles.testing`, `libs.okhttp.mockwebserver`.
   - **Prohibition:** `:wear` MUST NOT depend on `:core:database` (avoids bundling 15 MB native `sqlite-bundled` JNI on the watch and avoids flash writes per streaming event) and MUST NOT depend on `androidx.compose.material3:material3` (phone/tablet M3) or `camerax`/`zxing-cpp`.

2. **Manifest & Network Security Config (`wear/src/main/AndroidManifest.xml`, `wear/src/main/res/xml/network_security_config.xml`):**
   - `wear/src/main/res/xml/network_security_config.xml` MUST match `:app` verbatim:
     ```xml
     <?xml version="1.0" encoding="utf-8"?>
     <network-security-config>
         <base-config cleartextTrafficPermitted="false" />
     </network-security-config>
     ```
   - `wear/src/main/AndroidManifest.xml` MUST enforce:
     - `<uses-feature android:name="android.hardware.type.watch" android:required="true" />`
     - `<uses-permission android:name="android.permission.INTERNET" />`
     - `<uses-permission android:name="android.permission.RECORD_AUDIO" />`
     - `<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />`
     - `<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />`
     - `<uses-permission android:name="android.permission.WAKE_LOCK" />`
     - `<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />`
     - `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />`
     - `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />`
     - `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />`
     - `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />`
     - `<uses-permission android:name="android.permission.VIBRATE" />`
     - Strip unused phone Telecom permission & ReadAloud service merged from `:core:audio`:
       - `<uses-permission android:name="android.permission.MANAGE_OWN_CALLS" tools:node="remove" />`
       - `<uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" tools:node="remove" />`
       - `<service android:name="com.hermes.android.audio.readaloud.ReadAloudService" tools:node="remove" />`
     - `<application>`:
       - `android:name=".WearHermesApplication"`
       - `android:allowBackup="false"`
       - `android:usesCleartextTraffic="false"`
       - `android:networkSecurityConfig="@xml/network_security_config"`
       - `android:icon="@mipmap/ic_launcher"` / `android:roundIcon="@mipmap/ic_launcher_round"` (reuse launcher vector resources so `MissingApplicationIcon` lint stays clean)
       - `<uses-library android:name="com.google.android.wearable" android:required="false" />`
       - `<meta-data android:name="com.google.android.wearable.standalone" android:value="true" />` (mandatory for standalone operation and `WearStandaloneAppFlag` Lint rule).

### 1.4 `:app` `play` vs `foss` SourceSet Isolation (`D4` -- Binding)

1. **Flavor-Scoped Dependencies in `app/build.gradle.kts`:**
   - Add **only** to `play` configurations:
     ```kotlin
     playImplementation(libs.play.services.wearable)
     playImplementation(libs.kotlinx.coroutines.play.services)
     testPlayImplementation(libs.play.services.wearable)
     testPlayImplementation(libs.kotlinx.coroutines.play.services)
     ```
   - `fossCompileClasspath`, `fossDebugRuntimeClasspath`, and `fossReleaseRuntimeClasspath` MUST contain **zero** `com.google.android.gms:*` artifacts.

2. **Flavor Seam (`FlavorWearBridge`, mirroring `FlavorPushTransport`):**
   - `app/src/main/java/com/hermes/android/wear/WearCompanionModels.kt` (zero GMS imports):
     - `data class ConnectedWatchNode(val nodeId: String, val displayName: String, val isNearby: Boolean)`
     - `sealed interface WearHandoffOutcome`:
       - `data class Acked(val watchName: String, val deviceId: String?) : WearHandoffOutcome`
       - `data class SentPendingAck(val watchName: String) : WearHandoffOutcome`
       - `data class Rejected(val reason: String) : WearHandoffOutcome`
       - `data class Failure(val message: String) : WearHandoffOutcome`
     - `data class WearCompanionUiState(val isSupported: Boolean = false, val connectedWatches: List<ConnectedWatchNode> = emptyList(), val isScanning: Boolean = false, val isSending: Boolean = false, val statusMessage: String? = null, val errorMessage: String? = null)`
   - `app/src/foss/java/com/hermes/android/wear/FlavorWearBridge.kt` (zero GMS imports):
     - `const val IS_SUPPORTED: Boolean = false`
     - `suspend fun discoverWatches(context: Context): List<ConnectedWatchNode> = emptyList()`
     - `suspend fun publishNonSecretHostHint(context: Context, hint: WearHostHintPayload) = Unit`
     - `suspend fun sendPairHandoff(context: Context, nodeId: String, payload: WearPairHandoffPayload): WearHandoffOutcome = WearHandoffOutcome.Failure("Wear OS Data Layer handoff is unavailable in the FOSS build. Pair directly on the watch with a pair code.")`
   - `app/src/play/java/com/hermes/android/wear/FlavorWearBridge.kt`:
     - `const val IS_SUPPORTED: Boolean = true`
     - Implements discovery, non-secret `DataClient` hint push, and ephemeral `MessageClient` credential/pair-code push + `/diaktor/wear/pair_ack` listener behind an injectable `WearDataLayerTransport` interface so `app/src/testPlay/java/com/hermes/android/wear/PlayWearBridgeTest.kt` tests all branches deterministically on the host JVM.
   - **JVM 255-Slot Composable Guard:** Route `wearCompanion: WearCompanionUiState` inside `ParityRoadmapUiState` and `onRefreshWatches` / `onSendWatchHandoff` inside `ParityRoadmapActions` (`app/src/main/java/com/hermes/android/ui/state/ParityRoadmapState.kt`). Do NOT add new top-level parameters to `InstrumentDeckShell`.

---

## 2. Direct Watch Transport, Security Invariants & Pairing Protocol

### 2.1 Direct Watch-to-Gateway Network & Security Contract (`D5` -- Binding)

1. **No Phone-Tethered Audio Proxy:**
   - `:wear` runs `:core:protocol`'s `HermesRestClient` and `JsonRpcGatewayClient` directly inside the watch process. Over Wi-Fi or LTE, sockets terminate directly from the watch radio to the Hermes host; when Wi-Fi is off and the watch is Bluetooth-connected to a phone, Wear OS transparently proxies TCP/TLS sockets at the OS network layer without `:app` touching audio or credentials.
2. **TLS, SPKI Pinning, Cleartext Guard & No-Redirect Policy:**
   - Global `cleartextTrafficPermitted="false"` and `allowBackup="false"` in `:wear`.
   - `WearHermesApplication.onCreate()` registers `HermesOkHttpFactory.setTransportAuthProvider(serverTransportAuthStore::resolveForEndpoint)` and hydrates `serverTransportAuthStore.hydrateAllFromDisk()` before opening sockets, matching `HermesApplication.kt:583-589`.
   - All REST and WebSocket connections are built via `HermesOkHttpFactory` (`followRedirects(false)`, `followSslRedirects(false)`, post-DNS `LanCleartextInterceptor` restricting `allowInsecureLan = true` strictly to RFC1918 and Tailscale CGNAT `100.64.0.0/10`, and `SpkiPinningTrustManager` + `PinnedEndpointHostnameVerifier` whenever `EndpointDescriptor.spkiSha256` is non-blank).
3. **30-Second Single-Use WebSocket Ticket Subprotocol & Revocation Halt:**
   - `/api/ws` upgrades mint a 30s single-use ticket via `POST /api/auth/ws-ticket` (`Authorization: Bearer <token>`) and dial `wss://<host>/api/ws` with `Sec-WebSocket-Protocol: hermes-gateway-v1, hermes-gateway-ticket.<ticket>` (zero query parameters on `/api/ws`).
   - Streaming audio WebSockets (`/api/audio/transcribe-stream?profile=<p>` and `/api/audio/speak-stream?profile=<p>`) mint one-use tickets via `HermesRestClient.prepareAudioStreamSocket(...)` (`POST /api/webapp/socket-ticket?socket=<name>&profile=<p>`) and authenticate strictly via `Sec-WebSocket-Protocol`.
   - WebSocket close `4401` or HTTP `401` on `/api/auth/ws-ticket` transitions `JsonRpcGatewayClient` to `ConnectionState.AuthRevoked`, immediately stops `VoiceSessionController`, and surfaces a re-pair prompt on the watch.

### 2.2 Wear OS Data Layer Pairing Protocol (`D6` -- Binding)

1. **Capability & Data Layer Paths (`WearHandoffConstants` in `WearHandoffModels.kt`):**
   - Capability advertised in `wear/src/main/res/values/wear.xml` (`android_wear_capabilities`): `"diaktor_wear_companion"`.
   - `PATH_HOST_HINT = "/diaktor/wear/host_hint"` (`DataClient` -- **non-secret metadata only**).
   - `PATH_PAIR_HANDOFF = "/diaktor/wear/pair_handoff"` (`MessageClient` -- ephemeral phone -> watch handoff).
   - `PATH_PAIR_ACK = "/diaktor/wear/pair_ack"` (`MessageClient` -- ephemeral watch -> phone acknowledgement).

2. **Hard Secret-Exclusion Invariant for `DataClient`:**
   - Because Play Services `DataClient` (`DataItem`) persists payloads in GMS SQLite storage and cloud node sync, `WearHostHintPayload` written to `/diaktor/wear/host_hint` carries **only** non-secret fields:
     ```kotlin
     @Serializable
     data class WearHostHintPayload(
         val schemaVersion: Int = 1,
         val serverId: String,
         val serverName: String,
         val primaryUrl: String,
         val spkiSha256: String? = null,
         val allowInsecureLan: Boolean = false,
         val updatedAtEpochMs: Long,
     )
     ```
   - `WearHostHintPayload` (and any `DataMap` / `PutDataRequest`) MUST NEVER contain `bearerToken`, `refreshToken`, `pairCode`, `cfAccessClientSecret`, `clientCertPkcs12Base64`, or `clientCertPassphrase`. A serializer/builder guard MUST reject any `WearHostHintPayload` whose fields match `SecretRedactor` token patterns (`hm_dev_`, `Bearer `, etc.).

3. **Ephemeral `MessageClient` Handoff Schema (`WearPairHandoffPayload`):**
   - Sent exclusively via `MessageClient.sendMessage(targetNodeId, PATH_PAIR_HANDOFF, utf8Bytes)` (zero GMS disk persistence; `utf8Bytes.fill(0)` in `finally` immediately after `sendMessage` returns):
     ```kotlin
     @Serializable
     enum class WearHandoffMode {
         @SerialName("credential_clone") CREDENTIAL_CLONE,
         @SerialName("pair_code_redeem") PAIR_CODE_REDEEM,
     }

     @Serializable
     data class WearHandedOffCredential(
         val deviceId: String,
         val bearerToken: String,
         val profileScope: String = "host",
         val defaultProfile: String = "default",
         val refreshToken: String? = null,
         val accessTokenExpiresAtMs: Long? = null,
         val authProvider: String? = null,
     ) {
         override fun toString(): String =
             "WearHandedOffCredential(deviceId=$deviceId, bearerToken=${SecretRedactor.REDACTED}, " +
                 "refreshToken=${if (refreshToken.isNullOrBlank()) "none" else SecretRedactor.REDACTED}, " +
                 "profileScope=$profileScope, defaultProfile=$defaultProfile)"
     }

     @Serializable
     data class WearHandedOffTransportAuth(
         val cfAccessClientId: String? = null,
         val cfAccessClientSecret: String? = null,
         val clientCertPkcs12Base64: String? = null,
         val clientCertPassphrase: String? = null,
         val clientCertLabel: String? = null,
     ) {
         override fun toString(): String =
             "WearHandedOffTransportAuth(hasCf=${!cfAccessClientId.isNullOrBlank()}, " +
                 "hasCert=${!clientCertPkcs12Base64.isNullOrBlank()}, label=$clientCertLabel)"
     }

     @Serializable
     data class WearPairHandoffPayload(
         val schemaVersion: Int = 1,
         val handoffId: String,
         val issuedAtEpochMs: Long,
         val mode: WearHandoffMode,
         val serverId: String = "",
         val serverName: String,
         val endpoints: List<EndpointDescriptor>,
         val allowInsecureLan: Boolean = false,
         val credential: WearHandedOffCredential? = null,
         val pairCode: String? = null,
         val transportAuth: WearHandedOffTransportAuth? = null,
     ) {
         override fun toString(): String =
             "WearPairHandoffPayload(v=$schemaVersion, handoffId=$handoffId, mode=$mode, " +
                 "serverId=$serverId, serverName=$serverName, endpoints=${endpoints.size}, " +
                 "credential=${credential?.toString()}, pairCode=${if (pairCode == null) "null" else SecretRedactor.REDACTED}, " +
                 "transportAuth=${transportAuth?.toString()})"
     }

     @Serializable
     data class WearPairAckPayload(
         val schemaVersion: Int = 1,
         val handoffId: String,
         val accepted: Boolean,
         val watchDeviceName: String,
         val distinctDeviceId: String? = null,
         val errorReason: String? = null,
     )
     ```
   - **Two Supported Handoff Modes:**
     - `CREDENTIAL_CLONE` (default 1-tap from an already-paired phone): Pushes the active server's `EndpointDescriptor` list, `DeviceCredential` from `:app`'s `AndroidKeystoreTokenStore`, and optional `TransportAuthConfig` from `:app`'s `ServerTransportAuthStore`. Watch persists `ownsDistinctDeviceId = false` alongside the host metadata.
     - `PAIR_CODE_REDEEM` (optional separate-token flow when user supplies a fresh `hermes mobile pair` short code in the phone's watch handoff dialog): Pushes `endpoints` + `pairCode` (+ optional `transportAuth`); the watch calls `POST /api/auth/pair` directly to mint its own distinct `device_id` and `bearer_token` on the Hermes host and persists `ownsDistinctDeviceId = true`.

4. **Explicit User Confirmation on Phone (`:app` `play` flavor):**
   - Phone NEVER auto-pushes credentials to a watch in the background.
   - Surface a `"Send to Watch"` action in two places when `FlavorWearBridge.IS_SUPPORTED == true`:
     1. `PairingScreen` post-pair confirmation card (`PairingScreen.kt:318-361`).
     2. `Settings -> Host` section (`ControlPlaneScreens.kt:3423+`, next to `Pair Hermes Host`).
   - Tapping `"Send to Watch"` discovers reachable watch nodes (`CapabilityClient.getCapability("diaktor_wear_companion", FILTER_REACHABLE)` merged with `NodeClient.connectedNodes`) and presents an explicit confirmation dialog naming the target watch (`node.displayName`) and host (`serverName`), with optional pair-code input for `PAIR_CODE_REDEEM`. Only after the user taps **"Confirm & Send"** does `FlavorWearBridge.sendPairHandoff` transmit `PATH_PAIR_HANDOFF` and await `PATH_PAIR_ACK` (`8_000 ms` timeout).

5. **Caller, Node, Freshness & Overwrite Verification on Watch (`:wear`):**
   - `WearPairingListenerService : WearableListenerService` declared in `wear/src/main/AndroidManifest.xml` with `<data android:scheme="wear" android:host="*" android:pathPrefix="/diaktor/wear/" />` relies on GMS `WearableListenerService` binder UID/certificate verification (same `applicationId = "com.hermes.android"` + identical signing key) AND runs a second application-layer verification gate (`WearHandoffReceiver`):
     1. **Connected-Node Check:** Verify `event.sourceNodeId.isNotBlank()` and `event.sourceNodeId` is present in `NodeClient.connectedNodes.await().map { it.id }.toSet()`. Reject unknown/unpaired source nodes.
     2. **Freshness & Replay Guard:** Verify `payload.schemaVersion == 1`, `kotlin.math.abs(clockMs() - payload.issuedAtEpochMs) <= 120_000L` (`MAX_HANDOFF_SKEW_MS`), and `payload.handoffId` is not in the bounded 32-entry consumed-ID LRU set.
     3. **Endpoint Security Policy Check:** Validate every `EndpointDescriptor` in `payload.endpoints` via `LanSecurityPolicy.validate(ep, allowInsecureLan = payload.allowInsecureLan, allowLoopbackCleartext = false)` before accepting. Reject payloads with empty `endpoints`.
     4. **Overwrite Consent on Watch:**
        - If `:wear` currently has **no** paired server (`activeServerId == null`), immediately persist the credential into `AndroidKeystoreTokenStore` (and optional `transportAuth` into `ServerTransportAuthStore`), send `WearPairAckPayload(accepted = true, ...)`, and navigate to the Main Voice Screen.
        - If `:wear` is **already paired** to an active server, do NOT silently overwrite credentials in the background: stage the validated handoff in volatile memory for at most `60_000 ms` and surface a wrist confirmation prompt (`"Replace host with <serverName> from <phone>?"` Yes/No); on No or timeout, wipe the volatile payload and send `WearPairAckPayload(accepted = false, errorReason = "declined_on_watch")`.
     5. **Buffer Zeroing:** Always execute `event.data.fill(0)` inside a `finally` block immediately after decoding.

### 2.3 Standalone Watch Fallback Pairing & In-App Unpair (`D7` -- Binding)

1. **Preset URL & Manual Pair-Code Flow:**
   - Works standalone on Wi-Fi/LTE with zero phone app or alongside a `foss`-flavor phone.
   - The `:wear` Pairing Screen displays:
     - Waiting-for-phone-handoff indicator (auto-populates Host URL / SPKI if a non-secret `/diaktor/wear/host_hint` `DataItem` is present).
     - **"Pair Manually"** flow pre-populated with preset URL **`https://hermesapi.snakepit.us`** (`PRESET_HOST_URL = "https://hermesapi.snakepit.us"`, `EndpointKind.PUBLIC`), an editable Host URL input, conditional RFC1918/Tailscale `allowInsecureLan` toggle when an `http://` private/CGNAT address is entered (public `http://` hard-blocked via `LanSecurityPolicy`), and a short `pair_code` input (`ABCD-EFGH`, uppercase `HermesMono`).
2. **Backend Wire Compatibility (`platform = "android"`):**
   - Verified in `/home/jason/projects/hermes-agent-wave1/hermes_cli/dashboard_auth/routes.py:643`: `_MobilePairBody.platform` enforces `Literal["android", "ios"]`.
   - `:wear` MUST send `platform = "android"` in `MobilePairRequest` and identify the watch hardware via `deviceName = "${Build.MODEL?.takeIf { it.isNotBlank() } ?: "Pixel Watch 5"} (Wear OS)"`, `appVersion = "1.3.0"`.
   - On `PairOutcome.Success`, persist `DeviceCredential` in `AndroidKeystoreTokenStore`, host/endpoints + `ownsDistinctDeviceId = true` in `WearPreferencesStore`, and connect `JsonRpcGatewayClient`.
   - On `PairOutcome.RateLimited(retryAfterSeconds, _)`, surface `"Retry in ${retryAfterSeconds}s"` and NEVER auto-retry `POST /api/auth/pair`.
3. **Reachable In-App Unpair / Revoke Path (Standing Grant/Revoke Rule):**
   - The bottom of the Main Voice Screen's rotary `ScalingLazyColumn` MUST expose a `"Host & Unpair"` chip opening a compact confirmation dialog (`"Unpair <serverName>?"`).
   - On confirmation:
     1. Immediately stop `HermesVoiceService` / `VoiceSessionController` and disconnect `JsonRpcGatewayClient`.
     2. Capture `(serverId, deviceId, primaryEndpoint, allowInsecureLan, ownsDistinctDeviceId)` in memory, then **only when `ownsDistinctDeviceId == true`** attempt a best-effort `3_000 ms`-bounded `restClient.revokeDevice(serverId, deviceId, primaryEndpoint, allowInsecureLan)`. **CRITICAL:** When `ownsDistinctDeviceId == false` (`CREDENTIAL_CLONE` from phone), `:wear` MUST NOT call `DELETE /api/auth/devices/{device_id}`, because doing so would revoke the phone's shared `device_id` (`4401`).
     3. Unconditionally in `finally`: call `credentialStore.deleteCredential(serverId)`, `transportAuthStore.clearForServer(serverId)`, clear host/session entries in `WearPreferencesStore`, refresh Tile/Complication, and return to the Pairing Screen.

---

## 3. Chained-Only Voice Pipeline, `HermesVoiceService` & Watch Audio Routing

### 3.1 Chained-Only Voice Pipeline Contract (`D8` -- Binding)

1. **Zero Gemini Live on Watch (Battery & Complexity Invariant):**
   - `:wear` MUST NEVER call `POST /api/audio/gemini-live/token` and MUST NEVER open a WebSocket to `generativelanguage.googleapis.com` (`BidiGenerateContentConstrained`).
   - `WearHermesApplication` configures `VoiceSessionController` with:
     - `preferChainedDirectly = true` (enters the half-duplex chained fast path at `VoiceSessionController.kt:305-339`, skipping `activateCommunicationMode()`, skipping `playback.start()`, and returning before `socket.connect()`).
     - `socket = DisabledWearGeminiLiveSocket(appScope)` -- a fail-closed `GeminiLiveSocket` whose `GeminiLiveTokenProvider` and `GeminiLiveWebSocketTransport` throw `UnsupportedOperationException("Gemini Live is disabled on Wear OS")` if ever invoked, guaranteeing defense-in-depth even if `preferChainedDirectly` were mutated.
     - `capture = AndroidAudioRecordCapture()` (`VOICE_RECOGNITION` 16 kHz PCM16 mono when `setUseCommunicationSource(false)` is set by the chained fast path).
     - `playback = NoOpAudioPlaybackSink` (unused in chained mode; TTS audio plays through `AndroidStreamingMediaPcmPlayer` and `AndroidMediaPlayerVoicePlayer`).
     - `routeController = AndroidAudioRouteController(this)` (`requestVoiceAudioFocus(forCommunication = false)`).
     - `chainedBackend = WearChainedVoiceBackend(...)` implementing `ChainedVoiceBackend`:
       - **Streaming STT (primary):** `restClient.prepareAudioStreamSocket(..., path = "/api/audio/transcribe-stream", socketName = "transcribe-stream", profile = activeProfile.wireName, ...)` -> `openHermesStreamingStt(...)` (`HermesStreamingAudioSessions.kt:236`).
       - **Batch WAV STT (fallback):** `restClient.transcribeAudio(..., profile = activeProfile.wireName, ...)` (`POST /api/audio/transcribe`).
       - **Streaming Agent Turn:** `ChainedVoiceTurnRunner` over `JsonRpcGatewayClient` (`prompt.submit` with `profile = activeProfile.wireName`, `surface = "voice-live"`, `voiceTurn = true`, `submissionId = "watch-${UUID.randomUUID()}"`).
       - **Streaming PCM TTS (primary):** `restClient.prepareAudioStreamSocket(..., path = "/api/audio/speak-stream", socketName = "speak-stream", profile = activeProfile.wireName, ...)` -> `openHermesStreamingTts(..., pcmPlayer = streamingPcmPlayer)` (`HermesStreamingAudioSessions.kt:97`), stripping `<think>...</think>` blocks via `ThinkBlockDeltaFilter`.
       - **Sentence HTTP TTS (fallback):** `StreamingSentenceChunker` -> `restClient.speakText(..., profile = activeProfile.wireName, ...)` -> `AndroidMediaPlayerVoicePlayer(this)`.
       - **Warm Model Leases:** `restClient.setTtsLease(..., lease = "diaktor:wear", active = true/false, profile = activeProfile.wireName)` and `setSttLease(...)`.

2. **Sharing `ChainedVoiceTurnRunner` Across `:app` and `:wear`:**
   - Move `ChainedVoiceTurnRunner`, `ChainedVoiceGatewayAdapter`, and `JsonRpcChainedVoiceGatewayAdapter` from `app/src/main/java/com/hermes/android/data/repository/ChainedVoiceTurnRunner.kt` into `:core:audio` at `core/audio/src/main/java/com/hermes/android/audio/chained/ChainedVoiceTurnRunner.kt`:
     - Replace its sole `:core:database` call (`LocalSessionIds.isOfflinePlaceholder(id)` at lines 148 and 498) with an identical self-contained predicate `isOfflinePlaceholderSessionId(id)` (`offline-*` or `local-*` not matching `^local-[0-9a-fA-F]{16,}$`) so `:core:audio` remains decoupled from `:core:database`.
     - Keep `typealias ChainedVoiceTurnRunner = com.hermes.android.audio.chained.ChainedVoiceTurnRunner` (plus `typealias ChainedVoiceGatewayAdapter` and `typealias JsonRpcChainedVoiceGatewayAdapter`) in `app/src/main/java/com/hermes/android/data/repository/ChainedVoiceTurnRunner.kt` so `:app` and `ChainedVoiceTurnRunnerTest.kt` compile unchanged while `:wear` inherits full `session.resume` liveness probing and mid-turn reconnect recovery.

### 3.2 `HermesVoiceService` with `telecomBridgeFactory = null` & Watch Battery Guards (`D9` -- Binding)

1. **Fixing `VoiceServiceRuntimeRegistry.telecomBridgeFactory = null` in `:core:audio` (`HermesVoiceService.kt:113-132, 226-235`):**
   - **Verified defect on disk:** `HermesVoiceService.kt:227-228` currently evaluates:
     ```kotlin
     val bridge = VoiceServiceRuntimeRegistry.telecomBridgeFactory?.invoke(this)
         ?: CoreTelecomBridge(this)
     ```
     Because `telecomBridgeFactory` defaults to `null`, setting `VoiceServiceRuntimeRegistry.telecomBridgeFactory = null` on `:wear` currently falls through `?: CoreTelecomBridge(this)` and invokes Jetpack `CallsManager` VoIP registration anyway.
   - **Binding fix in `HermesVoiceService.kt`:**
     - Define `val DEFAULT_TELECOM_BRIDGE_FACTORY: (Context) -> VoiceTelecomBridge = { ctx -> CoreTelecomBridge(ctx) }` on `VoiceServiceRuntimeRegistry`.
     - Initialize `var telecomBridgeFactory: ((Context) -> VoiceTelecomBridge)? = DEFAULT_TELECOM_BRIDGE_FACTORY` and reset it to `DEFAULT_TELECOM_BRIDGE_FACTORY` inside `VoiceServiceRuntimeRegistry.reset()`.
     - Update `HermesVoiceService.startVoiceForeground` (`lines 226-235`) to omit the Elvis fallback:
       ```kotlin
       if (telecomHandle == null) {
           val bridge = VoiceServiceRuntimeRegistry.telecomBridgeFactory?.invoke(this)
           if (bridge != null) {
               telecomHandle = bridge.startCall(
                   scope = serviceScope,
                   displayName = activeDisplayName,
                   sessionTag = activeSessionTag,
                   onRemoteDisconnect = { stopVoiceForeground() },
               )
           }
       }
       ```
   - **Result:** `:app` (which leaves `telecomBridgeFactory` at its default) continues to register `CoreTelecomBridge` identically; `:wear` explicitly sets `VoiceServiceRuntimeRegistry.telecomBridgeFactory = null` before starting `HermesVoiceService`, guaranteeing zero `CallsManager` / `MANAGE_OWN_CALLS` invocations on the watch.

2. **Watch Foreground Service & Battery Lifespan Guards:**
   - `HermesVoiceService` runs on `:wear` ONLY while a voice session is active (`foregroundServiceType="microphone|mediaPlayback"`, `RECORD_AUDIO` runtime permission verified before `ContextCompat.startForegroundService`).
   - **15-Minute Watch WakeLock Cap:** `:wear` registers `VoiceServiceRuntimeRegistry.powerLockFactory = { ctx -> WearVoicePowerLockHandle(ctx, maxWakeLockMs = 15 * 60 * 1_000L) }` (vs. the phone's 4-hour cap) and releases both `PARTIAL_WAKE_LOCK` and `WIFI_MODE_FULL_LOW_LATENCY` immediately upon `stopVoiceForeground()`.
   - **45-Second Idle Listening Auto-Stop:** When `VoiceSessionState.phase == VoicePhase.LISTENING` and `userSpeakingNow == false` continuously for `45_000 ms` with no active turn or pending approval, `:wear`'s `WearVoiceViewModel` automatically invokes `ACTION_STOP_VOICE` on `HermesVoiceService` so an unintended tap never holds the watch mic or Wi-Fi radio open indefinitely.
   - **Wear Ongoing Activity (`androidx.wear:wear-ongoing:1.1.0`):** While `HermesVoiceService` is running, attach `OngoingActivity` (`Status.forPart(TextPart(phaseLabel))`) with a touch `PendingIntent` reopening `WearMainActivity` (`FLAG_ACTIVITY_SINGLE_TOP`) so returning to the Pixel Watch 5 watch face displays the active voice chip for 1-tap return.

### 3.3 Watch Speaker, Microphone & Bluetooth Earbud Routing (`D10` -- Binding)

| Hardware Topology on Pixel Watch 5 | Input Capture (`16 kHz` mono PCM16) | Output Playback (`USAGE_MEDIA` + `CONTENT_TYPE_SPEECH`) | Mode & Switching Behavior |
|---|---|---|---|
| **No BT headset connected** (Wrist standalone) | Pixel Watch 5 built-in microphone via `MediaRecorder.AudioSource.VOICE_RECOGNITION` (+ `NoiseSuppressor` if HAL exposes it) | Pixel Watch 5 built-in speaker (`AudioDeviceInfo.TYPE_BUILTIN_SPEAKER`) at full `USAGE_MEDIA` volume | Half-duplex: `AudioManager.MODE_NORMAL` (never `MODE_IN_COMMUNICATION`). Mic stops (`capture.stop()`) during `THINKING`/`SPEAKING` to prevent speaker-to-mic acoustic self-echo and restarts on TTS completion or barge-in. |
| **BT Classic Earbuds connected to watch** (`TYPE_BLUETOOTH_A2DP` output, optional `TYPE_BLUETOOTH_SCO` input) | Built-in wrist mic by default (`0 ms` startup, avoids narrowband HFP SCO handshake); switches to BT mic only if OS routes preferred input | Bluetooth earbuds over wideband stereo **A2DP** (`TYPE_BLUETOOTH_A2DP`) | Keeping `MODE_NORMAL` + `USAGE_MEDIA` preserves wideband A2DP audio instead of forcing narrowband 8 kHz HFP call audio. Disconnecting earbuds mid-reply pauses/stops current TTS (`ACTION_AUDIO_BECOMING_NOISY` receiver) or routes subsequent turns to built-in speaker. |
| **BT LE Audio Earbuds connected to watch** (`TYPE_BLE_HEADSET` / `TYPE_BLE_SPEAKER`, API 31+) | `TYPE_BLE_HEADSET` input when available (else built-in wrist mic) | `TYPE_BLE_HEADSET` / `TYPE_BLE_SPEAKER` wideband LE Audio media output | Automatic dynamic rerouting monitored via `AudioManager.registerAudioDeviceCallback`. |
| **No audio output device available** (`FEATURE_AUDIO_OUTPUT` absent or zero output sinks) | Built-in wrist mic (or BT mic if present) | Graceful **Captions-Only Fallback**: skips `AudioTrack`/`MediaPlayer` crash, renders streaming reply in live caption + rotary transcript, emits completion haptic | `WearAudioOutputObserver` exposes `WearAudioRouteBadge` (`WATCH_SPEAKER`, `BT_AUDIO`, `CAPTIONS_ONLY`) to the UI. |

- **Tap-to-Interrupt (Barge-In):** Tapping the state ring or Stop/Barge-In button during `SPEAKING` or `THINKING` invokes `voiceSessionController.interruptSpeaking()`, which flushes `AndroidStreamingMediaPcmPlayer` in `<20 ms`, sends `{"stop": true}` to `/api/audio/speak-stream`, dispatches `session.interrupt` for the active profile's session, and returns immediately to `LISTENING` (or `IDLE` if the user tapped End Session).

---

## 4. Strict 2-Way Profile Scope (`default` vs `voice`)

### 4.1 Closed 2-Profile Domain Model & Persistence (`D11` -- Binding)

1. **Closed Enum (No Third Profile Representable on Watch):**
   ```kotlin
   enum class WearVoiceProfile(val wireName: String, val displayLabel: String) {
       DEFAULT(wireName = "default", displayLabel = "Default"),
       VOICE(wireName = "voice", displayLabel = "Voice");

       fun toggled(): WearVoiceProfile = when (this) {
           DEFAULT -> VOICE
           VOICE -> DEFAULT
       }

       companion object {
           fun fromWireOrDefault(raw: String?): WearVoiceProfile =
               if (raw?.trim().equals("voice", ignoreCase = true)) VOICE else DEFAULT
       }
   }
   ```
   - `:wear` MUST NOT render a multi-profile list, `profiles.list` picker, Bot Roster, or Group Rooms UI. Only `WearVoiceProfile.DEFAULT` (`"default"`) and `WearVoiceProfile.VOICE` (`"voice"`) exist on the watch.

2. **Persistence & Credential-Scope Locking (`WearPreferencesStore`):**
   - Persist `active_wear_profile` (`"default"` | `"voice"`) and per-profile last attached stored session IDs (`last_session_id_default`, `last_session_id_voice`) in Jetpack `DataStore<Preferences>` (`wear_preferences`).
   - Initial default after pairing: `WearVoiceProfile.fromWireOrDefault(credential.defaultProfile)` (if the host's `default_profile` is `"voice"`, selects `VOICE`; for `"default"` or any other host profile name, selects `DEFAULT`).
   - **Profile-Bound Token Enforcement (`WAVE1_BACKEND_SPEC.md` D4/D7):**
     - If `credential.profileScope == "profile:voice"`, lock `activeProfile = WearVoiceProfile.VOICE` and disable the 2-way toggle (`isProfileLocked = true`).
     - If `credential.profileScope == "profile:default"`, lock `activeProfile = WearVoiceProfile.DEFAULT` and disable the 2-way toggle (`isProfileLocked = true`).
     - If `credential.profileScope == "host"`, both options in the 2-way selector are enabled.
     - If `credential.profileScope` is pinned to a non-watch profile (`"profile:coder"`, etc.), surface a clear pairing error `"Token pinned to unsupported profile; pair with host scope or default/voice"` rather than silently failing with HTTP `403 profile_scope_mismatch`.

3. **End-to-End Wire Propagation & Session Isolation:**
   - Every session and audio call from `:wear` MUST pass `profile = activeProfile.wireName`:
     - `session.create(profile = activeProfile.wireName, title = "Watch Voice")`
     - `session.resume(sessionId, profile = activeProfile.wireName, omitMessages = ...)`
     - `prompt.submit(..., profile = activeProfile.wireName, surface = "voice-live", voiceTurn = true)`
     - `session.interrupt(sessionId, profile = activeProfile.wireName)`
     - `/api/webapp/socket-ticket?socket=transcribe-stream&profile=<wireName>` and `/api/audio/transcribe-stream?profile=<wireName>`
     - `/api/webapp/socket-ticket?socket=speak-stream&profile=<wireName>` and `/api/audio/speak-stream?profile=<wireName>`
     - `/api/audio/transcribe?profile=<wireName>`, `/api/audio/speak?profile=<wireName>`, and `/api/audio/{tts,stt}/lease?profile=<wireName>`
   - Toggling the 2-way pill between `default` and `voice`:
     - Persists the new `WearVoiceProfile` to `WearPreferencesStore`.
     - Interrupts any in-flight turn on the previous profile cleanly and switches to the target profile's isolated `AttachedVoiceSession` (`ChainedVoiceTurnRunner` keys `attachedSessions` by `profile`).
     - Triggers `TileService.getUpdater(context).requestUpdate(DiaktorVoiceTileService::class.java)` and `ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, DiaktorVoiceComplicationService::class.java)).requestUpdateAll()` so the Wear Tile and Watch Face Complication immediately reflect the active profile.

---

## 5. Watch Surfaces, Server Approvals, Tile & Complication Contracts

*Visual styling, AMOLED color tokens, typography scale, ring choreography, and round-bezel spacing are governed by Maddox's `docs/creative/DIRECTION-wear.md` (`t_9e557138`). The contracts below define the mandatory functional state, semantics/`testTag`s, rotary behavior, and wire actions.*

### 5.1 Main Voice Screen Functional Contract (`D12` -- Binding)

1. **Required Controls & Semantics (`testTag`s for Robolectric UI Tests):**
   - `wear_profile_toggle`: 2-way profile pill (`Default` | `Voice`), minimum `48.dp` height, announces selected profile, toggles `WearVoiceProfile` on tap (disabled when `isProfileLocked == true`).
   - `wear_voice_state_ring`: Central interactive voice orb/ring reflecting `VoicePhase` (`IDLE`, `CONNECTING`, `LISTENING`, `THINKING`, `SPEAKING`, `MUTED`, `ERROR`) and input/output RMS:
     - Tap when `IDLE` or `ERROR`: checks `RECORD_AUDIO` permission (requesting if ungranted), resets/prepares watch voice session for `activeProfile`, and starts `HermesVoiceService` (`ACTION_START_VOICE`).
     - Tap when `LISTENING` and `userSpeakingNow == true`: calls `voiceSessionController.sendCurrentUtteranceNow()` (immediate noise-escape dispatch without waiting for VAD silence).
     - Tap when `LISTENING` and `userSpeakingNow == false`: toggles mute or stops session per secondary controls.
     - Tap when `SPEAKING` or `THINKING`: calls `voiceSessionController.interruptSpeaking()` (`<20 ms` barge-in).
   - `wear_live_caption`: Displays live partial user transcript (`userCaption`) while speaking and streaming assistant reply (`assistantCaption`) / active tool name (`activeTools.firstOrNull()`).
   - `wear_transcript_list`: `ScalingLazyColumn` (`androidx.wear.compose.foundation.lazy.ScalingLazyColumn`, `1.4.1` native rotary crown scroll + `PositionIndicator` + `TimeText`) holding recent in-memory `WearTranscriptTurn(id, role, text, profile)` items (bounded to 40 turns for the active profile) plus a `"New Chat"` reset chip (`wear_new_chat_button`) and `"Host & Unpair"` footer chip (`wear_unpair_button`).
   - `wear_stop_button`: Minimum `48.dp x 48.dp` touch target; stops `HermesVoiceService` (`ACTION_STOP_VOICE`) when active, or acts as explicit Barge-In / End control.

### 5.2 Server Approval Overlay & Lane B Deferral Contract (`D13` -- Binding)

1. **Lane A Tool/Exec Approvals (`ServerRequestPayload.Approval` & `GatewayEvent.ApprovalRequest`):**
   - `WearApprovalCoordinator` registers a `ServerRequestHandler` on `JsonRpcGatewayClient` and observes `GatewayEvent.ApprovalRequest`, `GatewayEvent.ApprovalCancelled`, and `GatewayEvent.RequestCancel`.
   - When an approval arrives for the active watch session, render a full-screen modal **Server Approval Overlay** (`testTag = "wear_approval_overlay"`) displaying:
     - Tool / kind header (`toolName ?: kind.name`, e.g., `terminal`).
     - Monospace command or path/host summary (`command.ifBlank { description }`), rotary-scrollable if multi-line.
     - Two explicit `48.dp+` actions:
       - **Allow (`wear_approval_yes_button`):** Settles with `"once"` if `"once"` is in `choices` (`fixtures/wave1/server_requests.json:14,28`), else `"allow_once"` if in `choices`, else `choices.firstOrNull { !it.equals("deny", ignoreCase = true) } ?: "once"`. **Never** sends `"always"` from the watch UI.
       - **Deny (`wear_approval_no_button`):** Settles with `"deny"`.
     - Settlement uses `incomingRequest.respondTyped(ApprovalClientResponse.serializer(), ApprovalClientResponse(choice = resolvedChoice))` when an `IncomingServerRequest` is open, falling back to `gatewayClient.respondApproval(ApprovalRespondParams(sessionId, executionGeneration, promptId, resolvedChoice, activeProfile.wireName.takeIf { it != "default" }))` for event-replayed prompts.
   - **Lockscreen-Gated Spoken Approval:** `voiceSessionController.spokenTranscriptInterceptor` on `:wear` may consume spoken `"allow once"` / `"yes"` or `"deny"` / `"no"` via `parseSpokenApproval(transcript)` (`SpokenApprovalEngine.kt:112`) **ONLY** when a `WearPendingApproval` is open **AND** `DeviceLockGate(context).isDeviceLocked() == false` (off-wrist / locked watch strictly refuses voice approval).
2. **Lane B Secrets (`sudo`, `secret`, `vault.*`) & Multi-Question `clarify`:**
   - `:wear` MUST NEVER collect or display passwords, sudo secrets, API keys, or 2FA codes on the wrist.
   - When `request.payload.isLaneBSecret == true`:
     1. Immediately call `voiceSessionController.enterPrivacyCurtain()` (mutes watch mic and discards buffered STT frames).
     2. Call `request.decline("Secret input deferred from Wear OS to phone or desktop")` so another connected Diaktor/Desktop window handles the prompt without deadlocking.
     3. Display a non-secret status banner `"Secret required on phone/desktop"` with a `"Resume Mic"` action calling `exitPrivacyCurtain()`.
   - When `request.payload is ServerRequestPayload.Clarify`: call `request.decline("Clarify prompt deferred from Wear OS to phone or desktop")` and show `"Question waiting on phone/desktop"`.

### 5.3 Wear Tile & Watch Face Complication Contract (`D14` -- Binding)

1. **One-Tap Launch Intent Contract (`WearLaunchIntents`):**
   - `ACTION_START_WATCH_VOICE = "com.hermes.android.wear.action.START_VOICE"`
   - `EXTRA_PROFILE = "extra_wear_profile"` (optional `"default"` | `"voice"`; defaults to persisted `activeProfile` in `WearPreferencesStore`).
   - When `WearMainActivity` receives `ACTION_START_WATCH_VOICE` (from `onCreate` or `onNewIntent`) while paired and `RECORD_AUDIO` is granted, it immediately starts a chained voice session on the target `WearVoiceProfile` (serving as the user-initiated activity launch gesture required by Android 14/15 foreground microphone service rules). If unpaired, it opens the Pairing Screen; if `RECORD_AUDIO` is not yet granted, it launches the permission prompt and starts voice immediately on grant.
2. **Wear Tile (`DiaktorVoiceTileService : TileService`):**
   - Uses `androidx.wear.tiles:tiles:1.4.1` + `androidx.wear.protolayout:protolayout-material:1.2.1` + `CallbackToFutureAdapter` (`androidx.concurrent:concurrent-futures-ktx:1.2.0`).
   - Renders:
     - Active profile header (`"DIAKTOR · DEFAULT"` or `"DIAKTOR · VOICE"`).
     - Primary tappable voice launch button/chip (`Clickable` -> `ActionBuilders.LaunchAction` targeting `ComponentName(packageName, WearMainActivity::class.java.name)` with string extra `EXTRA_PROFILE = activeProfile.wireName` or activity trampoline action `ACTION_START_WATCH_VOICE`).
     - Secondary compact profile-switch / alternate-profile launch chip so either `"default"` or `"voice"` is reachable in one tap from the Tile carousel.
   - Declared in `wear/src/main/AndroidManifest.xml` with `android.permission.BIND_TILE_PROVIDER` and action `androidx.wear.tiles.action.BIND_TILE_PROVIDER`.
3. **Watch Face Complication (`DiaktorVoiceComplicationService : SuspendingComplicationDataSourceService`):**
   - Uses `androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1`.
   - Supported types (`android.support.wearable.complications.SUPPORTED_TYPES`): `SHORT_TEXT,SMALL_IMAGE,MONOCHROMATIC_IMAGE`.
   - `SHORT_TEXT`: `text = PlainComplicationText.Builder(if (profile == VOICE) "Voice" else "Hermes").build()`, `title = PlainComplicationText.Builder("Diaktor").build()`, monochromatic vector icon, and `tapAction = PendingIntent.getActivity(context, 4201, Intent(context, WearMainActivity::class.java).setAction(ACTION_START_WATCH_VOICE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)`.
   - `getPreviewData(type)` returns deterministic non-null preview data for all three supported `ComplicationType`s.
   - Declared in `wear/src/main/AndroidManifest.xml` with `com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER` and action `android.support.wearable.complications.ACTION_COMPLICATION_UPDATE_REQUEST`.

---

## 6. Kanban Wave 8 Card Alignment, Owned Files, `REDCHECK`s & Verification Gates

### 6.1 Execution Graph & Owned Files Matrix (`D15` -- Binding)

`t_9e557138` (`WAVE8-DESIGN`, docs-only) and `t_ad0410ce` (`WAVE8-CORE-SEC`, security extraction + `:wear` build scaffold) are 100% file-disjoint and run after `t_c74393b1` (`WAVE8-SPEC`). `t_6de08201` (`WAVE8-IMPL`) gates on **both** `t_9e557138` and `t_ad0410ce`, followed by `t_dcefac72` (`WAVE8-REVIEW`).

| Kanban Card | Assignee | Owned Files (Verified on Disk or Marked `NEW`) |
|---|---|---|
| **`t_9e557138` (`WAVE8-DESIGN`)** | `designer` (Maddox) | `docs/creative/DIRECTION-wear.md` (**NEW**) -- strictly read-only on all Kotlin/Gradle/XML source files. |
| **`t_ad0410ce` (`WAVE8-CORE-SEC`)** | `coder` | - `settings.gradle.kts` (add `":core:security"`, `":wear"`)<br>- `gradle/libs.versions.toml` (add Wave 8 `[versions]` and `[libraries]` pins from §0.2 `D1`)<br>- `core/security/build.gradle.kts` (**NEW**)<br>- `core/security/src/main/AndroidManifest.xml` (**NEW**, minimal `<manifest />`)<br>- `core/security/src/main/java/com/hermes/android/security/AndroidKeystoreTokenStore.kt` (**MOVED** from `app/src/main/java/com/hermes/android/security/AndroidKeystoreTokenStore.kt`)<br>- `core/security/src/main/java/com/hermes/android/security/ServerTransportAuthStore.kt` (**MOVED** from `app/src/main/java/com/hermes/android/security/ServerTransportAuthStore.kt`, absorbing `ServerTransportAuthSummary` + `getConfigForServer`)<br>- `core/security/src/test/java/com/hermes/android/security/CoreSecurityKeystoreAndTransportAuthTest.kt` (**NEW**, Keystore AES-GCM + AAD + zero-cleartext + `ServerTransportAuthStore` unit tests)<br>- `app/build.gradle.kts` (add `implementation(project(":core:security"))`)<br>- `app/src/main/java/com/hermes/android/ui/state/Tier2UiState.kt` (`typealias ServerTransportAuthSummary = com.hermes.android.security.ServerTransportAuthSummary`)<br>- `app/src/test/java/com/hermes/android/security/AppSecurityAndKeystoreTest.kt` (keep `:app` manifest `REDCHECK-D2`, `SettingsRepository`, and `GatewaySessionCoordinator` tests compiling cleanly against `:core:security`)<br>- `wear/build.gradle.kts` (**NEW**, exact §1.3 `D3` pins)<br>- `wear/src/main/AndroidManifest.xml` (**NEW**, compilable hardened manifest scaffold with `allowBackup="false"`, `usesCleartextTraffic="false"`, `networkSecurityConfig`, `com.google.android.wearable.standalone="true"`)<br>- `wear/src/main/res/xml/network_security_config.xml` (**NEW**, `cleartextTrafficPermitted="false"`)<br>- `wear/src/main/res/values/strings.xml` & `wear/src/main/res/values/wear.xml` (**NEW**, app name + `diaktor_wear_companion` capability) |
| **`t_6de08201` (`WAVE8-IMPL`)** | `coder` | - `core/security/src/main/java/com/hermes/android/security/wear/WearHandoffModels.kt` (**NEW**, shared pure-Kotlin `@Serializable` Data Layer DTOs & validators, zero GMS imports) + unit tests in `core/security/src/test/...`<br>- `core/audio/src/main/java/com/hermes/android/audio/service/HermesVoiceService.kt` (§3.2 `D9` `DEFAULT_TELECOM_BRIDGE_FACTORY` fix so `telecomBridgeFactory = null` disables `CoreTelecomBridge`) + test in `core/audio/src/test/java/com/hermes/android/audio/HermesVoiceServiceRobolectricTest.kt`<br>- `core/audio/src/main/java/com/hermes/android/audio/chained/ChainedVoiceTurnRunner.kt` (**MOVED** from `:app` with `typealias` retained in `app/src/main/java/com/hermes/android/data/repository/ChainedVoiceTurnRunner.kt`)<br>- `wear/**` (`WearHermesApplication.kt`, `WearMainActivity.kt`, `data/WearPreferencesStore.kt`, `data/WearHandoffReceiver.kt`, `service/WearPairingListenerService.kt`, `voice/WearChainedVoiceBackend.kt`, `voice/DisabledWearGeminiLiveSocket.kt`, `voice/WearApprovalCoordinator.kt`, `voice/WearAudioOutputObserver.kt`, `ui/WearVoiceViewModel.kt`, `ui/WearAppRoot.kt`, `ui/MainVoiceScreen.kt`, `ui/ApprovalOverlay.kt`, `ui/WearPairingScreen.kt`, `tile/DiaktorVoiceTileService.kt`, `complication/DiaktorVoiceComplicationService.kt`, `wear/src/test/**`)<br>- `app/build.gradle.kts` (add `playImplementation` / `testPlayImplementation` for `play-services-wearable` and `kotlinx-coroutines-play-services`)<br>- `app/src/main/java/com/hermes/android/wear/WearCompanionModels.kt` (**NEW**, zero GMS imports)<br>- `app/src/foss/java/com/hermes/android/wear/FlavorWearBridge.kt` (**NEW**, zero GMS imports)<br>- `app/src/play/java/com/hermes/android/wear/FlavorWearBridge.kt` (**NEW**, `MessageClient`/`DataClient`/`CapabilityClient` handoff)<br>- `app/src/main/java/com/hermes/android/ui/state/ParityRoadmapState.kt`, `HermesShellViewModel.kt`, `PairingScreen.kt`, `ControlPlaneScreens.kt`, `InstrumentDeckShell.kt`, `MainActivity.kt` (wire Play-only `"Send to Watch"` confirmation dialog via `ParityRoadmapUiState`/`ParityRoadmapActions` without widening `InstrumentDeckShell` params)<br>- `app/src/testPlay/java/com/hermes/android/wear/PlayWearBridgeTest.kt` (**NEW**) & `app/src/testFoss/java/com/hermes/android/wear/FossNoPlayServicesWearTest.kt` (**NEW**) |
| **`t_dcefac72` (`WAVE8-REVIEW`)** | `reviewer` (`@preset/hermes-fallback-heavy`) | Strictly read-only audit of all Wave 8 commits against `WAVE8_WEAR_SPEC.md` and `DIRECTION-wear.md`. |

### 6.2 Mandatory Security & Contract `REDCHECK`s

Each `REDCHECK` below MUST have an automated unit/Robolectric test that is proven to **FAIL** when the guarded invariant is temporarily mutated and **PASS** when restored:

| ID | Invariant Under Test | Required Proof Test & Temporary Red-Check Mutation |
|---|---|---|
| **`REDCHECK-W1`** | `:wear` manifest disables backup & cleartext and enforces `network_security_config.xml` + standalone flag | Robolectric test in `:wear` (`WearSecurityAndManifestTest`) inspects `ApplicationInfo.flags` (`FLAG_ALLOW_BACKUP == 0`, `FLAG_USES_CLEARTEXT_TRAFFIC == 0`), parses `R.xml.network_security_config` asserting `<base-config cleartextTrafficPermitted="false" />` and zero `"true"` entries, and verifies `meta-data["com.google.android.wearable.standalone"] == true`. |
| **`REDCHECK-W2`** | `:wear` is strictly chained-only and NEVER mints a Gemini Live token or opens a Gemini Live socket, and `HermesVoiceService` runs with `telecomBridgeFactory = null` (zero `CallsManager` invocations) | Test starts a watch voice session through `WearVoiceViewModel` + `HermesVoiceService` (`telecomBridgeFactory = null`); asserts `state.chainedMode == true`, `0` requests hit `/api/audio/gemini-live/token`, `DisabledWearGeminiLiveSocket` throws if `preferChainedDirectly` is mutated to `false`, and `HermesVoiceServiceRobolectricTest` asserts `CoreTelecomBridge` is NOT invoked when `VoiceServiceRuntimeRegistry.telecomBridgeFactory = null`. |
| **`REDCHECK-W3`** | `:app` `foss` flavor has ZERO `play-services-wearable` dependency or runtime coupling | Gradle dependency verification (`:app:dependencies --configuration fossReleaseRuntimeClasspath` and `fossDebugRuntimeClasspath` contain zero `com.google.android.gms` lines) PLUS `FossNoPlayServicesWearTest` asserting `FlavorWearBridge.IS_SUPPORTED == false` and `Class.forName("com.google.android.gms.wearable.Wearable")` throws `ClassNotFoundException` on the `testFossDebugUnitTest` classpath. |
| **`REDCHECK-W4`** | Data Layer handoff requires explicit user confirmation, verifies connected `sourceNodeId` + 120s freshness + `LanSecurityPolicy`, never puts secrets in `DataClient`, redacts `toString()`, and zeroes `MessageEvent.data` | `WearHandoffReceiverTest` + `PlayWearBridgeTest` verify: (a) unknown `sourceNodeId`, stale `issuedAtEpochMs` (`> 120s`), replayed `handoffId`, or public `http://` endpoint is rejected; (b) `MessageEvent.data` byte array is all zeros (`0x00`) after `onMessageReceived` returns; (c) `WearPairHandoffPayload.toString()` and `WearHostHintPayload` contain zero raw `bearerToken` / `pairCode` substrings; (d) an already-paired watch stages an overwrite confirmation prompt instead of silently replacing credentials; (e) unpairing a `CREDENTIAL_CLONE` watch (`ownsDistinctDeviceId == false`) wipes local Keystore storage while making `0` `DELETE /api/auth/devices/{id}` calls. |
| **`REDCHECK-W5`** | Watch profile selector is strictly 2-way (`"default"` vs `"voice"`), persisted in DataStore, and propagated to all session/audio requests | `WearProfileAndVoiceSessionTest` verifies `WearVoiceProfile.entries.map { it.wireName } == listOf("default", "voice")`, toggling persists across `WearPreferencesStore` reload, switching from `default` to `voice` creates/resumes an isolated session with `profile = "voice"` on `session.create`, `prompt.submit`, `transcribe-stream`, and `speak-stream`, and profile-bound credentials (`profileScope = "profile:voice"`) lock the toggle. |
| **`REDCHECK-W6`** | Server Approval Overlay settles `"once"` / `"deny"` accurately, refuses `"always"`, and Lane B secrets (`sudo`/`secret`/`vault.*`) trigger Privacy Curtain + `decline()` without echoing secrets | `WearApprovalAndPrivacyTest` feeds `fixtures/wave1/server_requests.json` `approval` and `secret`/`sudo` frames; asserts tapping Yes sends `ApprovalClientResponse(choice = "once")`, tapping No sends `"deny"`, spoken approval is rejected when `isDeviceLocked == true`, and `secret`/`sudo` immediately mutes capture (`privacyCurtainActive == true`) and declines with `4404` (`SESSION_NOT_SHOWN`). |

### 6.3 Mandatory Host Build & Verification Gates

**Host Memory & Execution Rules (Binding for `coder` and `reviewer`):**
1. Check `free -h` before launching Gradle.
2. Always export `JAVA_HOME=/home/jason/.jdks/ms-21.0.9` and `ANDROID_HOME=/home/jason/Android/Sdk` (including before `./gradlew --stop`).
3. Pass `--no-daemon --max-workers=1 -Dorg.gradle.parallel=false` on every `./gradlew` invocation, and run **each stage in its own separate Gradle invocation** (never chain unit tests with `assemble` or `lint` in one command, which causes wall-clock Robolectric Compose `AppNotIdleException` flakes).

#### Gate A -- `WAVE8-CORE-SEC` (`t_ad0410ce`) Acceptance Commands

```bash
cd /home/jason/projects/hermes-android
export JAVA_HOME=/home/jason/.jdks/ms-21.0.9
export ANDROID_HOME=/home/jason/Android/Sdk
free -h

# 1. Core protocol + newly extracted :core:security unit tests
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :core:protocol:test :core:security:testDebugUnitTest

# 2. :wear dependency resolution & BOM zero-drift proof (androidx.compose.* MUST resolve to 1.7.6)
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :wear:dependencies --configuration debugRuntimeClasspath | grep -E "androidx\.(compose\.ui:ui:|wear\.(compose|tiles|protolayout|watchface))|play-services-wearable"

# 3. :app FOSS unit suite (proves zero regression from :core:security extraction)
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :app:testFossDebugUnitTest

# 4. :app FOSS APK assembly
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :app:assembleFossDebug

./gradlew --stop
```

#### Gate B -- `WAVE8-IMPL` (`t_6de08201`) & `WAVE8-REVIEW` (`t_dcefac72`) Full Wave 8 Acceptance Commands

```bash
cd /home/jason/projects/hermes-android
export JAVA_HOME=/home/jason/.jdks/ms-21.0.9
export ANDROID_HOME=/home/jason/Android/Sdk
free -h

# 1. Core modules unit suites
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :core:protocol:test :core:security:testDebugUnitTest :core:audio:testDebugUnitTest

# 2. :wear unit & Robolectric Compose/Tile/Complication/Pairing/Approval suite
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :wear:testDebugUnitTest

# 3. :app FOSS & Play unit suites (including FossNoPlayServicesWearTest and PlayWearBridgeTest)
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :app:testFossDebugUnitTest :app:testPlayDebugUnitTest

# 4. FOSS zero-Play-Services classpath proof (grep MUST exit 1 with 0 matching lines)
! (./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false \
  :app:dependencies --configuration fossReleaseRuntimeClasspath | grep -iE "com\.google\.android\.gms|play-services")

# 5. Assemble :wear, :app FOSS, and :app Play APKs
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false :wear:assembleDebug
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false :app:assembleFossDebug :app:assemblePlayDebug

# 6. Lint :wear (MUST exit 0 with 0 errors)
./gradlew --no-daemon --max-workers=1 -Dorg.gradle.parallel=false :wear:lintDebug

# 7. Per-module XML test count verification (MUST exit 0)
python3 /var/home/jason/.hermes/skills/software-development/hermes-android-app/scripts/test_counts.py \
  /home/jason/projects/hermes-android

./gradlew --stop
```

---

## 7. Explicit Scope Boundaries & Non-Goals

1. **No Physical Watch ADB Commands from Headless Workers:** Physical devices are off-limits to automated Kanban lanes (`~/.hermes/agent-hooks/device-consent.py`). All automated Wave 8 verification runs via host JVM + Robolectric (`sdk = [34]`) + `MockWebServer` + `tiles-testing`; on-wrist Pixel Watch 5 installation and Bluetooth earbud audio check will be performed by Jason post-review.
2. **No Backend Changes Required:** All pairing (`POST /api/auth/pair` with `platform = "android"`), ticket minting (`POST /api/auth/ws-ticket`, `POST /api/webapp/socket-ticket`), streaming STT/TTS (`/api/audio/transcribe-stream`, `/api/audio/speak-stream`, `/api/audio/transcribe`, `/api/audio/speak`, `/api/audio/{tts,stt}/lease`), and JSON-RPC `/api/ws` endpoints required by `:wear` are already shipped and verified in `hermes-agent`.
3. **No Room Database or Rich Markdown/WebView Surfaces on Watch:** `:wear` intentionally omits `:core:database`, `IsolatedPreviewWebView`, Mermaid/TeX rendering, Starmap, Kanban, Host Config, and Group Rooms to keep watch memory footprint, cold-start latency, and APK size minimal on Pixel Watch 5.
