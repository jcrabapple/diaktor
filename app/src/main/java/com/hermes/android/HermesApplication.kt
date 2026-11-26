package com.hermes.android

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.PushTransport
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.push.PushKeyManager
import com.hermes.android.security.AndroidKeystoreTokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

class HermesApplication : Application() {

    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val credentialStore by lazy { AndroidKeystoreTokenStore(this) }
    val pushKeyManager by lazy { PushKeyManager(this) }
    val restClient by lazy { HermesRestClient(credentialStore) }
    val gatewayClient by lazy {
        JsonRpcGatewayClient(
            scope = appScope,
            credentialStore = credentialStore,
            restClient = restClient,
            appVersion = "2.2",
        )
    }
    val database: HermesDatabase by lazy { HermesDatabase.getDatabase(this) }
    val databaseStore: HermesDatabaseStore by lazy { HermesDatabaseStore(database) }
    val gatewayCoordinator: GatewaySessionCoordinator by lazy {
        GatewaySessionCoordinator(databaseStore)
    }
    val settingsRepository by lazy { SettingsRepository(this) }

    val clipboardManager: ClipboardManager by lazy {
        getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    }

    suspend fun syncPushRegistrationIfPaired(endpointUrl: String): Result<String> {
        val server = database.serverDao().getActiveServer()
            ?: database.serverDao().listServers().firstOrNull()
            ?: return Result.failure(IllegalStateException("No paired Hermes host"))
        val endpoints = database.serverDao().getEndpoints(server.serverId)
        val epEntity = endpoints.firstOrNull()
            ?: return Result.failure(IllegalStateException("No host endpoint configured"))
        val material = pushKeyManager.getOrCreateKeyMaterial()
        val transportEnum = if (FlavorPushTransport.TRANSPORT_ID == "fcm") {
            PushTransport.FCM
        } else {
            PushTransport.UNIFIED_PUSH
        }
        val request = MobilePushRegisterRequest(
            transport = transportEnum,
            endpoint = endpointUrl.trim(),
            p256dh = material.p256dhBase64Url,
            auth = material.authBase64Url,
        )
        return runCatching {
            restClient.registerPush(
                serverId = server.serverId,
                deviceId = server.deviceId,
                endpoint = EndpointDescriptor(
                    url = epEntity.url,
                    kind = EndpointKind(epEntity.kind),
                    spkiSha256 = epEntity.spkiSha256,
                ),
                request = request,
                allowInsecureLan = epEntity.allowInsecureLan,
            )
            pushKeyManager.saveRegisteredEndpoint(FlavorPushTransport.TRANSPORT_ID, endpointUrl.trim())
            "Registered ${FlavorPushTransport.DISPLAY_NAME} (E2EE P-256)"
        }
    }

    override fun onCreate() {
        super.onCreate()
        publishVoiceStageShortcut()
    }

    private fun publishVoiceStageShortcut() {
        runCatching {
            val voiceIntent = Intent(this, MainActivity::class.java).apply {
                action = ACTION_START_VOICE_STAGE
            }
            val shortcut = ShortcutInfoCompat.Builder(this, SHORTCUT_ID_VOICE_STAGE)
                .setShortLabel("Hermes Voice")
                .setLongLabel("Start Hermes Live Voice")
                .setIcon(IconCompat.createWithResource(this, android.R.drawable.ic_btn_speak_now))
                .setIntent(voiceIntent)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)
        }
    }

    companion object {
        const val ACTION_START_VOICE_STAGE = "com.hermes.android.action.START_VOICE_STAGE"
        const val SHORTCUT_ID_VOICE_STAGE = "hermes_start_voice_stage"
    }
}
