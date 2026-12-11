package com.hermes.android.security.wear

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.security.SecurityPolicyException
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WearHandoffModelsTest {

    @Test
    fun `WearPairHandoffPayload round-trips JSON and redacts all secrets in toString`() {
        val rawBearer = "hm_dev_112233445566_super_secret_watch_clone_token"
        val rawRefresh = "rt_watch_refresh_secret_value_999"
        val rawPairCode = "WXYZ-7890"
        val rawCfSecret = "cf_secret_access_token_value_123"
        val rawCertB64 = "MIIKPgIBAzCCDmYGCSqGSIb3DQEHAaCCDl..."
        val rawCertPass = "p12-passphrase-secret"

        val payload = WearPairHandoffPayload(
            handoffId = "hoff_001",
            issuedAtEpochMs = 1_796_950_000_000L,
            mode = WearHandoffMode.CREDENTIAL_CLONE,
            serverId = "srv_abcdef012345",
            serverName = "Snakepit Hermes",
            endpoints = listOf(
                EndpointDescriptor(
                    url = "https://hermesapi.snakepit.us",
                    kind = EndpointKind.PUBLIC,
                    spkiSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                )
            ),
            credential = WearHandedOffCredential(
                deviceId = "dev_112233445566",
                bearerToken = rawBearer,
                profileScope = "host",
                defaultProfile = "voice",
                refreshToken = rawRefresh,
            ),
            pairCode = rawPairCode,
            transportAuth = WearHandedOffTransportAuth(
                cfAccessClientId = "cf_id_public",
                cfAccessClientSecret = rawCfSecret,
                clientCertPkcs12Base64 = rawCertB64,
                clientCertPassphrase = rawCertPass,
                clientCertLabel = "watch.p12",
            ),
        )

        val summary = payload.toString()
        assertFalse("Raw bearerToken leaked in toString()", summary.contains(rawBearer))
        assertFalse("Raw hm_dev_ prefix leaked in toString()", summary.contains("hm_dev_112233445566"))
        assertFalse("Raw refreshToken leaked in toString()", summary.contains(rawRefresh))
        assertFalse("Raw pairCode leaked in toString()", summary.contains(rawPairCode))
        assertFalse("Raw cfAccessClientSecret leaked in toString()", summary.contains(rawCfSecret))
        assertFalse("Raw clientCertPkcs12Base64 leaked in toString()", summary.contains(rawCertB64))
        assertFalse("Raw clientCertPassphrase leaked in toString()", summary.contains(rawCertPass))
        assertTrue(summary.contains("<REDACTED>"))

        val json = HermesJson.encodeToString(WearPairHandoffPayload.serializer(), payload)
        val decoded = HermesJson.decodeFromString(WearPairHandoffPayload.serializer(), json)
        assertEquals(payload, decoded)
    }

    @Test
    fun `WearHostHintPayload enforces zero-secret invariant and LanSecurityPolicy`() {
        val valid = WearHostHintPayload(
            serverId = "srv_01",
            serverName = "Snakepit",
            primaryUrl = "https://hermesapi.snakepit.us",
            updatedAtEpochMs = 1_796_950_000_000L,
        )
        val encoded = valid.encodeValidatedUtf8()
        val decoded = WearHostHintPayload.decodeValidatedUtf8(encoded)
        assertEquals(valid, decoded)

        // Reject bearer token stuffed into any host-hint field
        try {
            WearHostHintPayload(
                serverId = "srv_01",
                serverName = "hm_dev_112233445566_leaked_token",
                primaryUrl = "https://hermesapi.snakepit.us",
                updatedAtEpochMs = 1L,
            )
            fail("Expected WearHostHintPayload to reject hm_dev_ token in serverName")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Reject query secret or userinfo in primaryUrl
        try {
            WearHostHintPayload(
                serverId = "srv_01",
                serverName = "Snakepit",
                primaryUrl = "https://hermesapi.snakepit.us?token=secret",
                updatedAtEpochMs = 1L,
            )
            fail("Expected WearHostHintPayload to reject query parameters in primaryUrl")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Reject public cleartext http:// URL on inbound decode
        val publicHttpBytes = """
            {"schemaVersion":1,"serverId":"srv_01","serverName":"Bad","primaryUrl":"http://example.com","allowInsecureLan":true,"updatedAtEpochMs":1}
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        try {
            WearHostHintPayload.decodeValidatedUtf8(publicHttpBytes)
            fail("Expected decodeValidatedUtf8 to reject public http:// URL")
        } catch (_: SecurityPolicyException) {
            // Expected
        }
    }
}
