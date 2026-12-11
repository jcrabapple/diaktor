package com.hermes.android.security

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.R
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.SessionKey
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.MessageCompletePayload
import com.hermes.android.protocol.model.MessageDeltaPayload
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.ui.state.Tier2SessionState
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * Verifies `:app` Wave 2A security hardening (`REDCHECK-D2`, `AndroidKeystoreTokenStore` AES-GCM
 * encryption, and `SettingsRepository` plaintext password removal).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSecurityAndKeystoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `REDCHECK-D2 AndroidManifest disables allowBackup and cleartext traffic and wires network_security_config`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val flags = app.applicationInfo.flags

        assertEquals(
            "AndroidManifest must set android:allowBackup=\"false\" (FLAG_ALLOW_BACKUP == 0)",
            0,
            flags and ApplicationInfo.FLAG_ALLOW_BACKUP,
        )
        assertEquals(
            "AndroidManifest must set android:usesCleartextTraffic=\"false\" (FLAG_USES_CLEARTEXT_TRAFFIC == 0)",
            0,
            flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC,
        )

        // Parse compiled res/xml/network_security_config.xml directly
        val parser = app.resources.getXml(R.xml.network_security_config)
        var sawBaseConfigFalse = false
        var sawAnyCleartextTrue = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val attr = parser.getAttributeValue(null, "cleartextTrafficPermitted")
                if (parser.name == "base-config" && attr == "false") {
                    sawBaseConfigFalse = true
                }
                if (attr == "true") {
                    sawAnyCleartextTrue = true
                }
            }
            event = parser.next()
        }
        parser.close()
        assertTrue("Expected <base-config cleartextTrafficPermitted=\"false\" /> in network_security_config.xml", sawBaseConfigFalse)
        assertFalse("No cleartextTrafficPermitted=\"true\" rule may exist in network_security_config.xml", sawAnyCleartextTrue)
    }

    @Test
    fun `AndroidKeystoreTokenStore encrypts bearer token with AES-GCM, binds serverId AAD, and writes zero cleartext to disk`() = runBlocking {
        val dsFile = File(tempFolder.newFolder("keystore_ds"), "device_credentials.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) { dsFile }
            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val keyProvider = object : SecretKeyProvider {
                override fun getOrCreateSecretKey(): SecretKey = aesKey
            }
            val tokenStore = AndroidKeystoreTokenStore(dataStore, keyProvider)

            val rawBearer = "hm_dev_a1b2c3d4e5f6_top_secret_keystore_wrapped_token_987654"
            val rawRefresh = "rt_top_secret_refresh_token_keystore_987654"
            val cred = DeviceCredential(
                serverId = "0123456789abcdef0123456789abcdef",
                deviceId = "dev_a1b2c3d4e5f6",
                bearerToken = rawBearer,
                profileScope = "host",
                defaultProfile = "default",
                refreshToken = rawRefresh,
                accessTokenExpiresAtMs = 1_800_043_200_000L,
                authProvider = "basic",
            )
            tokenStore.saveCredential(cred)

            // 1. Round-trip decrypt succeeds
            val loaded = tokenStore.getCredential(cred.serverId)
            assertNotNull(loaded)
            assertEquals(cred, loaded)
            assertEquals(setOf(cred.serverId), tokenStore.listServerIds())

            // 2. Inspect raw bytes on disk: raw bearer/refresh secrets must NEVER appear in plaintext
            assertTrue(dsFile.exists())
            val diskLatin1 = dsFile.readBytes().toString(StandardCharsets.ISO_8859_1)
            assertFalse("Raw bearer secret leaked to DataStore file on disk", diskLatin1.contains("top_secret_keystore_wrapped_token"))
            assertFalse("Raw refresh secret leaked to DataStore file on disk", diskLatin1.contains("top_secret_refresh_token_keystore"))
            assertFalse("Raw hm_dev_ prefix leaked to DataStore file on disk", diskLatin1.contains("hm_dev_a1b2c3d4e5f6"))

            // 3. Key rotation / wrong key fails closed (returns null, does not crash)
            val rotatedKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrongKeyStore = AndroidKeystoreTokenStore(
                dataStore,
                object : SecretKeyProvider {
                    override fun getOrCreateSecretKey(): SecretKey = rotatedKey
                },
            )
            assertNull("Decryption with mismatched AES-GCM key must fail closed", wrongKeyStore.getCredential(cred.serverId))

            // 4. Delete wipes entry
            tokenStore.deleteCredential(cred.serverId)
            assertNull(tokenStore.getCredential(cred.serverId))
            assertTrue(tokenStore.listServerIds().isEmpty())

            // 5. Tier2UiState typealias seam binds :core:security ServerTransportAuthSummary cleanly
            val transportStore = ServerTransportAuthStore(dataStore, keyProvider)
            transportStore.saveCloudflareAccess(cred.serverId, "cf_app_seam_123456", "cf_app_secret")
            val tier2State = Tier2SessionState(transportAuthSummary = transportStore.summaryFor(cred.serverId))
            assertTrue(tier2State.transportAuthSummary.hasCloudflareAccess)
            assertEquals("cf_app…3456", tier2State.transportAuthSummary.cfClientIdPreview)
        } finally {
            dsScope.cancel()
        }
    }

    @Test
    fun `SettingsRepository never persists plaintext password and scrubs legacy password key`() = runBlocking {
        val dsFile = File(tempFolder.newFolder("settings_ds"), "settings.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) { dsFile }
            // Simulate legacy v0 plaintext password on disk
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("password")] = "legacy_v0_plaintext_password"
            }

            val repo = SettingsRepository(dataStore)
            assertEquals("", repo.settings.first().password)

            repo.saveSettings(
                baseUrl = "https://hermes.tailnet.ts.net",
                password = "attempted_new_plaintext_password",
                selectedModel = "hermes-agent",
            )
            val saved = repo.settings.first()
            assertEquals("https://hermes.tailnet.ts.net", saved.baseUrl)
            assertEquals("", saved.password)

            val diskText = dsFile.readBytes().toString(StandardCharsets.ISO_8859_1)
            assertFalse("Legacy password must be scrubbed from DataStore", diskText.contains("legacy_v0_plaintext_password"))
            assertFalse("New password argument must never be written to DataStore", diskText.contains("attempted_new_plaintext_password"))
        } finally {
            dsScope.cancel()
        }
    }

    @Test
    fun `GatewaySessionCoordinator bridges protocol events into HermesDatabaseStore and isolates Lane B prompts in memory`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        try {
            val store = HermesDatabaseStore(db)
            val coordinator = GatewaySessionCoordinator(store)

            // 1. GatewayEvent MessageDelta stays in overlay until MessageComplete commits
            val key = SessionKey("srv-bridge", "coder", "sess-bridge")
            coordinator.onGatewayEvent(
                serverId = key.serverId,
                defaultProfileName = key.profileName,
                event = GatewayEvent.MessageDelta(
                    meta = EventMeta(sessionId = key.sessionId, seq = 5L, replayEpoch = "ep-1"),
                    payload = MessageDeltaPayload(text = "Bridged ", turnId = "t-1", segment = 0, offset = 0),
                ),
            )
            coordinator.onGatewayEvent(
                serverId = key.serverId,
                defaultProfileName = key.profileName,
                event = GatewayEvent.MessageDelta(
                    meta = EventMeta(sessionId = key.sessionId, seq = 6L, replayEpoch = "ep-1"),
                    payload = MessageDeltaPayload(text = "reply", turnId = "t-1", segment = 0, offset = 8),
                ),
            )
            assertEquals(0, db.timelineDao().countSessionItems(key.serverId, key.profileName, key.sessionId))

            coordinator.onGatewayEvent(
                serverId = key.serverId,
                defaultProfileName = key.profileName,
                event = GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = key.sessionId, seq = 7L, replayEpoch = "ep-1"),
                    payload = MessageCompletePayload(status = "complete"),
                ),
            )
            val committed = db.timelineDao().listSessionItems(key.serverId, key.profileName, key.sessionId)
            assertEquals(1, committed.size)
            assertEquals("Bridged reply", committed.single().content)

            // 3. Lane A Approval persists to Room; Lane B Secret stays volatile in activeLaneBPrompt only
            coordinator.onServerRequest(
                serverId = key.serverId,
                profileName = key.profileName,
                requestId = "srq-approve-1",
                payload = ServerRequestPayload.Approval(
                    sessionId = key.sessionId,
                    requestId = "req-1",
                    command = "git diff",
                    description = "Inspect diff",
                    choices = listOf("allow_once", "deny"),
                ),
            )
            assertEquals(1, db.pendingRequestDao().listOpenRequestsForServer(key.serverId).size)

            coordinator.onServerRequest(
                serverId = key.serverId,
                profileName = key.profileName,
                requestId = "srq-secret-1",
                payload = ServerRequestPayload.Secret(
                    sessionId = key.sessionId,
                    envVar = "PROD_API_KEY",
                    prompt = "Enter API key",
                ),
            )
            assertNotNull(coordinator.activeLaneBPrompt.value)
            assertEquals("srq-secret-1", coordinator.activeLaneBPrompt.value?.requestId)
            // Still strictly 1 row in pending_server_requests (the Lane A approval)
            assertEquals(1, db.pendingRequestDao().listOpenRequestsForServer(key.serverId).size)
        } finally {
            db.close()
        }
    }
}
