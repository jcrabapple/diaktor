package com.hermes.android.protocol.crypto

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class WebPushKeyMaterial(
    val privateKeyPkcs8: ByteArray,
    val publicKeyUncompressed: ByteArray,
    val authSecret: ByteArray,
) {
    val p256dhBase64Url: String
        get() = WebPushCrypto.encodeBase64Url(publicKeyUncompressed)

    val authBase64Url: String
        get() = WebPushCrypto.encodeBase64Url(authSecret)

    override fun toString(): String = "WebPushKeyMaterial(p256dhLen=${publicKeyUncompressed.size}, auth=<redacted>)"
}

/**
 * Pure JVM/Android RFC 8291 + RFC 8188 (`aes128gcm`) WebPush content encryption & decryption.
 *
 * Interoperates byte-for-byte with `hermes_cli/dashboard_auth/mobile_push.py` so approval previews
 * traverse UnifiedPush / FCM relays exclusively as authenticated AEAD ciphertext.
 */
object WebPushCrypto {
    private const val CURVE_NAME = "secp256r1"
    private const val UNCOMPRESSED_POINT_PREFIX: Byte = 0x04
    private const val UNCOMPRESSED_POINT_SIZE = 65
    private const val AUTH_SECRET_SIZE = 16
    private const val SALT_SIZE = 16
    private const val CEK_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val GCM_TAG_BITS = 128

    private val WEBPUSH_INFO_PREFIX = "WebPush: info\u0000".toByteArray(Charsets.US_ASCII)
    private val CEK_INFO = "Content-Encoding: aes128gcm\u0000".toByteArray(Charsets.US_ASCII)
    private val NONCE_INFO = "Content-Encoding: nonce\u0000".toByteArray(Charsets.US_ASCII)

    private val secureRandom = SecureRandom()

    fun generateKeyMaterial(): WebPushKeyMaterial {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        val kp = kpg.generateKeyPair()
        val pub = encodeUncompressedPoint(kp.public as ECPublicKey)
        val auth = ByteArray(AUTH_SECRET_SIZE).also { secureRandom.nextBytes(it) }
        return WebPushKeyMaterial(
            privateKeyPkcs8 = kp.private.encoded,
            publicKeyUncompressed = pub,
            authSecret = auth,
        )
    }

    fun decryptAes128Gcm(
        body: ByteArray,
        privateKeyPkcs8: ByteArray,
        publicKeyUncompressed: ByteArray,
        authSecret: ByteArray,
    ): ByteArray {
        require(body.size >= SALT_SIZE + 4 + 1 + UNCOMPRESSED_POINT_SIZE + 17) {
            "aes128gcm payload too short (${body.size} bytes)"
        }
        require(publicKeyUncompressed.size == UNCOMPRESSED_POINT_SIZE && publicKeyUncompressed[0] == UNCOMPRESSED_POINT_PREFIX) {
            "Subscriber public key must be 65-byte uncompressed P-256 point"
        }
        require(authSecret.size == AUTH_SECRET_SIZE) {
            "WebPush auth secret must be 16 bytes"
        }

        val salt = body.copyOfRange(0, SALT_SIZE)
        val idLen = body[SALT_SIZE + 4].toInt() and 0xFF
        require(idLen == UNCOMPRESSED_POINT_SIZE) {
            "Unsupported aes128gcm keyid length: $idLen"
        }
        val headerEnd = SALT_SIZE + 5 + idLen
        require(body.size > headerEnd + 16) { "aes128gcm ciphertext missing" }

        val asPublicBytes = body.copyOfRange(SALT_SIZE + 5, headerEnd)
        val ciphertext = body.copyOfRange(headerEnd, body.size)

        val kf = KeyFactory.getInstance("EC")
        val privateKey = kf.generatePrivate(PKCS8EncodedKeySpec(privateKeyPkcs8)) as ECPrivateKey
        val asPublicKey = decodeUncompressedPoint(asPublicBytes)

        val ecdhSecret = computeEcdhSecret(privateKey, asPublicKey)
        val keyInfo = concat(WEBPUSH_INFO_PREFIX, publicKeyUncompressed, asPublicBytes)
        val ikm = hkdfSha256(ikm = ecdhSecret, salt = authSecret, info = keyInfo, length = 32)
        val cek = hkdfSha256(ikm = ikm, salt = salt, info = CEK_INFO, length = CEK_SIZE)
        val nonce = hkdfSha256(ikm = ikm, salt = salt, info = NONCE_INFO, length = NONCE_SIZE)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        val padded = cipher.doFinal(ciphertext)

        var end = padded.size
        while (end > 0 && padded[end - 1] == 0.toByte()) {
            end--
        }
        require(end > 0 && padded[end - 1] == 0x02.toByte()) {
            "Invalid RFC 8188 record delimiter"
        }
        return padded.copyOfRange(0, end - 1)
    }

    fun encryptAes128Gcm(
        plaintext: ByteArray,
        subscriberP256dhBase64Url: String,
        authSecretBase64Url: String,
        recordSize: Int = 4096,
    ): ByteArray {
        val uaPublicBytes = decodeBase64Url(subscriberP256dhBase64Url)
        val authSecret = decodeBase64Url(authSecretBase64Url)
        require(uaPublicBytes.size == UNCOMPRESSED_POINT_SIZE && uaPublicBytes[0] == UNCOMPRESSED_POINT_PREFIX)
        require(authSecret.size == AUTH_SECRET_SIZE)

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        val serverKp = kpg.generateKeyPair()
        val asPublicBytes = encodeUncompressedPoint(serverKp.public as ECPublicKey)
        val uaPublicKey = decodeUncompressedPoint(uaPublicBytes)

        val salt = ByteArray(SALT_SIZE).also { secureRandom.nextBytes(it) }
        val ecdhSecret = computeEcdhSecret(serverKp.private as ECPrivateKey, uaPublicKey)
        val keyInfo = concat(WEBPUSH_INFO_PREFIX, uaPublicBytes, asPublicBytes)
        val ikm = hkdfSha256(ikm = ecdhSecret, salt = authSecret, info = keyInfo, length = 32)
        val cek = hkdfSha256(ikm = ikm, salt = salt, info = CEK_INFO, length = CEK_SIZE)
        val nonce = hkdfSha256(ikm = ikm, salt = salt, info = NONCE_INFO, length = NONCE_SIZE)

        val paddedRecord = ByteArray(plaintext.size + 1)
        plaintext.copyInto(paddedRecord, 0)
        paddedRecord[plaintext.size] = 0x02

        val effectiveRs = maxOf(recordSize, paddedRecord.size + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        val ciphertext = cipher.doFinal(paddedRecord)

        val header = ByteBuffer.allocate(SALT_SIZE + 4 + 1 + UNCOMPRESSED_POINT_SIZE)
            .put(salt)
            .putInt(effectiveRs)
            .put(UNCOMPRESSED_POINT_SIZE.toByte())
            .put(asPublicBytes)
            .array()
        return concat(header, ciphertext)
    }

    fun encodeBase64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decodeBase64Url(raw: String): ByteArray =
        Base64.getUrlDecoder().decode(raw.trim())

    internal fun encodeUncompressedPoint(publicKey: ECPublicKey): ByteArray {
        val x = bigIntTo32Bytes(publicKey.w.affineX)
        val y = bigIntTo32Bytes(publicKey.w.affineY)
        return ByteArray(UNCOMPRESSED_POINT_SIZE).apply {
            this[0] = UNCOMPRESSED_POINT_PREFIX
            x.copyInto(this, 1)
            y.copyInto(this, 33)
        }
    }

    internal fun decodeUncompressedPoint(encoded: ByteArray): ECPublicKey {
        require(encoded.size == UNCOMPRESSED_POINT_SIZE && encoded[0] == UNCOMPRESSED_POINT_PREFIX) {
            "Expected 65-byte uncompressed P-256 point"
        }
        val x = BigInteger(1, encoded.copyOfRange(1, 33))
        val y = BigInteger(1, encoded.copyOfRange(33, 65))
        val params = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec(CURVE_NAME))
        }.getParameterSpec(ECParameterSpec::class.java)
        val kf = KeyFactory.getInstance("EC")
        return kf.generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
    }

    private fun computeEcdhSecret(privateKey: ECPrivateKey, peerPublicKey: ECPublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(peerPublicKey, true)
        return ka.generateSecret()
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extractKey = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(extractKey, ikm)
        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter: Byte = 1
        while (offset < length) {
            val input = ByteArray(t.size + info.size + 1)
            t.copyInto(input, 0)
            info.copyInto(input, t.size)
            input[input.size - 1] = counter
            t = hmacSha256(prk, input)
            val copyLen = minOf(t.size, length - offset)
            t.copyInto(result, offset, 0, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun bigIntTo32Bytes(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        if (raw.size >= 32) {
            raw.copyInto(out, 0, raw.size - 32, raw.size)
        } else {
            raw.copyInto(out, 32 - raw.size, 0, raw.size)
        }
        return out
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            a.copyInto(out, pos)
            pos += a.size
        }
        return out
    }
}
