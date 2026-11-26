package com.hermes.android.protocol

import com.hermes.android.protocol.crypto.WebPushCrypto
import com.hermes.android.protocol.model.DecryptedPushPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPushCryptoTest {

    @Test
    fun roundTripAes128GcmEncryptAndDecrypt() {
        val material = WebPushCrypto.generateKeyMaterial()
        assertEquals(65, material.publicKeyUncompressed.size)
        assertEquals(0x04.toByte(), material.publicKeyUncompressed[0])
        assertEquals(16, material.authSecret.size)

        val plaintext = """{"v":1,"lane":"A","kind":"approval","prompt_id":"apr-1","session_id":"s1","profile":"default","title":"Approval: terminal","preview":"Run tests"}"""
            .toByteArray(Charsets.UTF_8)

        val ciphertext = WebPushCrypto.encryptAes128Gcm(
            plaintext = plaintext,
            subscriberP256dhBase64Url = material.p256dhBase64Url,
            authSecretBase64Url = material.authBase64Url,
        )
        assertFalse(String(ciphertext, Charsets.ISO_8859_1).contains("Run tests"))

        val decrypted = WebPushCrypto.decryptAes128Gcm(
            body = ciphertext,
            privateKeyPkcs8 = material.privateKeyPkcs8,
            publicKeyUncompressed = material.publicKeyUncompressed,
            authSecret = material.authSecret,
        )
        assertEquals(String(plaintext, Charsets.UTF_8), String(decrypted, Charsets.UTF_8))
    }

    @Test
    fun decryptsCiphertextProducedByPythonMobilePushServer() {
        // Generated directly by hermes_cli.dashboard_auth.mobile_push.encrypt_webpush_aes128gcm
        val pkcs8 = WebPushCrypto.decodeBase64Url(
            "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgyJ8EEMiHRZdtiUotedrRTxb2g-c_kKOwP7BiJs6NW-ihRANCAAQZ2YwH13s-e3gOP5bOTn-ptggNhWAR__DfL4zxsndtXkDxMRk7mM5Rv3VRRIkzkal0D6ey39Wi8-rszYuzAjtc"
        )
        val pub = WebPushCrypto.decodeBase64Url(
            "BBnZjAfXez57eA4_ls5Of6m2CA2FYBH_8N8vjPGyd21eQPExGTuYzlG_dVFEiTORqXQPp7Lf1aLz6uzNi7MCO1w"
        )
        val auth = WebPushCrypto.decodeBase64Url("MDEyMzQ1Njc4OWFiY2RlZg")
        val serverCiphertext = WebPushCrypto.decodeBase64Url(
            "DlHJIzgarx8HCRYCgCO2NgAAEABBBFhX3WrQg3rqBOgnUG14STqOyCB2u8AGf-nvs50bK-7UbVeUTz9rY4bpywyUX05czTAHuEifQrlO3P7fHBfwHCqTHEiKQ7mLqDymYLYh6By0DgiUBmzLkt2IP0AOS9XvfrUfGKe_3SI0N7_xsTgKsSbt9HISFG9my8oXHmcm_u7YqhlQmpOShCVHmm5FDrJBUcVTqb-eLHKW1iigTnGNH9l4kZf6QPtrecLp8ZEYbR8AErd4k6GwJlopyzCMLyNuVxpdMAjmhDvqqOTGF7es952S11866D-XNCuT9l7b1_UPYUL_7f8EKxJQ"
        )

        val decrypted = WebPushCrypto.decryptAes128Gcm(
            body = serverCiphertext,
            privateKeyPkcs8 = pkcs8,
            publicKeyUncompressed = pub,
            authSecret = auth,
        )
        val parsed = HermesJson.decodeFromString(
            DecryptedPushPayload.serializer(),
            String(decrypted, Charsets.UTF_8),
        )
        assertEquals("A", parsed.lane)
        assertEquals("approval", parsed.kind)
        assertEquals("apr-interop", parsed.promptId)
        assertEquals("s1", parsed.sessionId)
        assertEquals("default", parsed.profile)
        assertEquals("Approval: terminal", parsed.title)
        assertEquals("echo hello", parsed.preview)
    }

    @Test
    fun rejectsTamperedCiphertext() {
        val material = WebPushCrypto.generateKeyMaterial()
        val ciphertext = WebPushCrypto.encryptAes128Gcm(
            plaintext = "secret alert".toByteArray(),
            subscriberP256dhBase64Url = material.p256dhBase64Url,
            authSecretBase64Url = material.authBase64Url,
        )
        ciphertext[ciphertext.lastIndex] = (ciphertext[ciphertext.lastIndex].toInt() xor 0xFF).toByte()
        var threw = false
        try {
            WebPushCrypto.decryptAes128Gcm(
                body = ciphertext,
                privateKeyPkcs8 = material.privateKeyPkcs8,
                publicKeyUncompressed = material.publicKeyUncompressed,
                authSecret = material.authSecret,
            )
        } catch (_: Exception) {
            threw = true
        }
        assertTrue("Expected AEAD tag failure on tampered ciphertext", threw)
    }
}
