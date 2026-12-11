package com.hermes.android.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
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

/**
 * Unit tests for `:core:security` (`AndroidKeystoreTokenStore`, `ServerTransportAuthStore`, and
 * `ServerTransportAuthSummary`), verifying AES-256-GCM encryption, `serverId` AAD binding,
 * fail-closed decryption on key rotation / cross-server AAD substitution, and zero cleartext on disk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoreSecurityKeystoreAndTransportAuthTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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

            // 3. Cross-server ciphertext substitution fails closed via serverId AAD binding
            val otherServerId = "fedcba9876543210fedcba9876543210"
            dataStore.edit { prefs ->
                val originalCiphertext = prefs[stringPreferencesKey("cred_v1_${cred.serverId}")]!!
                prefs[stringPreferencesKey("cred_v1_$otherServerId")] = originalCiphertext
            }
            assertNull(
                "Cross-server ciphertext substitution must fail closed via AES-GCM serverId AAD",
                tokenStore.getCredential(otherServerId),
            )

            // 4. Key rotation / wrong key fails closed (returns null, does not crash)
            val rotatedKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrongKeyStore = AndroidKeystoreTokenStore(
                dataStore,
                object : SecretKeyProvider {
                    override fun getOrCreateSecretKey(): SecretKey = rotatedKey
                },
            )
            assertNull("Decryption with mismatched AES-GCM key must fail closed", wrongKeyStore.getCredential(cred.serverId))

            // 5. Delete wipes entry
            tokenStore.deleteCredential(cred.serverId)
            tokenStore.deleteCredential(otherServerId)
            assertNull(tokenStore.getCredential(cred.serverId))
            assertTrue(tokenStore.listServerIds().isEmpty())
        } finally {
            dsScope.cancel()
        }
    }

    @Test
    fun `ServerTransportAuthStore encrypts Cloudflare Access and mTLS secrets, binds serverId AAD, exposes getConfigForServer, and hydrates cleanly`() = runBlocking {
        val dsFile = File(tempFolder.newFolder("transport_ds"), "hermes_transport_auth_v1.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) { dsFile }
            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val keyProvider = object : SecretKeyProvider {
                override fun getOrCreateSecretKey(): SecretKey = aesKey
            }
            val store = ServerTransportAuthStore(dataStore, keyProvider)

            val serverId = "srv_wear_transport_01"
            val cfClientId = "cf_id_1234567890_end1"
            val cfClientSecret = "cf_secret_ultra_sensitive_transport_value_9988"
            val pkcs12Bytes = "fake-pkcs12-binary-payload-bytes-for-test".toByteArray(StandardCharsets.UTF_8)
            val certPassphrase = "mtls_cert_passphrase_super_secret_7766"

            assertNull(store.getConfigForServer(serverId))

            store.saveCloudflareAccess(
                serverId = serverId,
                clientId = cfClientId,
                clientSecret = cfClientSecret,
            )
            store.saveClientCertificate(
                serverId = serverId,
                pkcs12Bytes = pkcs12Bytes,
                passphrase = certPassphrase,
                label = "pixel-watch-mtls.p12",
            )

            // 1. Direct lookup via getConfigForServer (used for explicit phone->watch handoff)
            val activeCfg = store.getConfigForServer(serverId)
            assertNotNull(activeCfg)
            assertTrue(activeCfg!!.hasCloudflareAccess)
            assertTrue(activeCfg.hasClientCert)
            assertEquals(cfClientId, activeCfg.cfAccessClientId)
            assertEquals(cfClientSecret, activeCfg.cfAccessClientSecret)
            assertArrayEquals(pkcs12Bytes, activeCfg.clientCertPkcs12Bytes)
            assertEquals(certPassphrase, activeCfg.clientCertPassphrase)

            // 2. Masked UI summary in com.hermes.android.security.ServerTransportAuthSummary
            val summary = store.summaryFor(serverId)
            assertEquals(serverId, summary.serverId)
            assertTrue(summary.hasCloudflareAccess)
            assertEquals("cf_id_…end1", summary.cfClientIdPreview)
            assertTrue(summary.hasClientCert)
            assertEquals("pixel-watch-mtls.p12", summary.clientCertLabel)
            assertFalse(summary.toString().contains(cfClientSecret))
            assertFalse(summary.toString().contains(certPassphrase))

            // 3. Origin normalization & synchronous EndpointDescriptor resolution (https + wss)
            store.registerServerOrigins(
                serverId = serverId,
                endpointUrls = listOf("https://hermesapi.snakepit.us/api/ws", "http://100.64.1.10:9121"),
            )
            assertEquals("https://hermesapi.snakepit.us:443", ServerTransportAuthStore.normalizeOrigin("wss://HERMESAPI.snakepit.us/api/ws"))
            assertEquals("http://100.64.1.10:9121", ServerTransportAuthStore.normalizeOrigin("ws://100.64.1.10:9121/api/ws"))
            val resolvedHttps = store.resolveForEndpoint(
                EndpointDescriptor(url = "https://hermesapi.snakepit.us", kind = EndpointKind.PUBLIC),
            )
            assertNotNull(resolvedHttps)
            assertEquals(cfClientSecret, resolvedHttps?.cfAccessClientSecret)

            // 4. Raw disk bytes contain zero cleartext transport secrets
            assertTrue(dsFile.exists())
            val diskLatin1 = dsFile.readBytes().toString(StandardCharsets.ISO_8859_1)
            assertFalse("CF client secret leaked in cleartext on disk", diskLatin1.contains(cfClientSecret))
            assertFalse("mTLS passphrase leaked in cleartext on disk", diskLatin1.contains(certPassphrase))
            assertFalse("PKCS12 payload leaked in cleartext on disk", diskLatin1.contains("fake-pkcs12-binary-payload"))

            // 5. Cross-server AAD swap in DataStore fails closed on hydrateAllFromDisk
            val attackerServerId = "srv_wear_attacker_02"
            dataStore.edit { prefs ->
                val rawCipher = prefs[stringPreferencesKey("transport_auth_$serverId")]!!
                prefs[stringPreferencesKey("transport_auth_$attackerServerId")] = rawCipher
            }

            val reloadedStore = ServerTransportAuthStore(dataStore, keyProvider)
            reloadedStore.hydrateAllFromDisk()
            val hydratedCfg = reloadedStore.getConfigForServer(serverId)
            assertNotNull(hydratedCfg)
            assertEquals(cfClientSecret, hydratedCfg?.cfAccessClientSecret)
            assertArrayEquals(pkcs12Bytes, hydratedCfg?.clientCertPkcs12Bytes)
            assertNull(
                "Cross-server AAD mismatch must fail closed during hydrateAllFromDisk",
                reloadedStore.getConfigForServer(attackerServerId),
            )

            // 6. Wrong key fails closed on hydrateAllFromDisk
            val wrongKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrongKeyStore = ServerTransportAuthStore(
                dataStore,
                object : SecretKeyProvider {
                    override fun getOrCreateSecretKey(): SecretKey = wrongKey
                },
            )
            wrongKeyStore.hydrateAllFromDisk()
            assertNull(wrongKeyStore.getConfigForServer(serverId))

            // 7. clearForServer wipes cache and disk entry
            store.clearForServer(serverId)
            store.clearForServer(attackerServerId)
            assertNull(store.getConfigForServer(serverId))
            val afterClearStore = ServerTransportAuthStore(dataStore, keyProvider)
            afterClearStore.hydrateAllFromDisk()
            assertNull(afterClearStore.getConfigForServer(serverId))
        } finally {
            dsScope.cancel()
        }
    }
}
