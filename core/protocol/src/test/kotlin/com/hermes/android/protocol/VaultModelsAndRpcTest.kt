package com.hermes.android.protocol

import com.hermes.android.protocol.model.LoginIdentifier
import com.hermes.android.protocol.model.VaultOrigin
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultModelsAndRpcTest {

    @Test
    fun `origin normalizes bare hosts, ports, paths, queries, and strips userinfo`() {
        assertEquals("https://example.com", VaultOrigin.origin("example.com"))
        assertEquals("https://example.com", VaultOrigin.origin("HTTPS://Example.COM:443/login?next=1#frag"))
        assertEquals("http://example.com", VaultOrigin.origin("http://example.com:80/auth"))
        assertEquals("https://example.com:8443", VaultOrigin.origin("https://user:pass@example.com:8443/sign-in"))
        assertEquals("http://[::1]:8080", VaultOrigin.origin("http://[::1]:8080/dashboard"))
        assertEquals("https://[2001:db8::1]", VaultOrigin.origin("https://[2001:db8::1]:443/"))
    }

    @Test
    fun `origin rejects blank, whitespace, invalid schemes, and malformed hosts`() {
        assertNull(VaultOrigin.origin(""))
        assertNull(VaultOrigin.origin("   "))
        assertNull(VaultOrigin.origin("example.com /path"))
        assertNull(VaultOrigin.origin("ftp://example.com"))
        assertNull(VaultOrigin.origin("javascript:alert(1)"))
        assertNull(VaultOrigin.origin("https://.example.com"))
        assertNull(VaultOrigin.origin("https://example.com:99999"))
        assertNull(VaultOrigin.origin("https://[not-ipv6]"))
    }

    @Test
    fun `host and site helpers preserve IPv6 and non-default ports`() {
        assertEquals("example.com", VaultOrigin.host("https://example.com:8443"))
        assertEquals("example.com:8443", VaultOrigin.site("https://example.com:8443"))
        assertEquals("[::1]", VaultOrigin.host("http://[::1]:8080"))
        assertEquals("[::1]:8080", VaultOrigin.site("http://[::1]:8080"))
    }

    @Test
    fun `parseLogins keeps only login items, marks external backends read-only, and flattens labels`() {
        val raw = Json.parseToJsonElement(
            """
            {
              "items": [
                {
                  "id": "v1",
                  "kind": "login",
                  "label": "Work\r\nPortal",
                  "origin": "https://portal.example.com:8443",
                  "identifier": "sam@example.com",
                  "identifier_type": "email",
                  "has_otp": true,
                  "backend": "local"
                },
                {
                  "id": "op:2",
                  "kind": "login",
                  "label": "Bank",
                  "origin": "https://bank.example.com",
                  "identifier": "+1 555 0100",
                  "identifier_type": "phone",
                  "has_otp": false,
                  "backend": "onepassword"
                },
                {
                  "id": "card1",
                  "kind": "card",
                  "label": "Corporate Visa"
                },
                {
                  "id": "",
                  "kind": "login",
                  "label": "Broken"
                }
              ]
            }
            """.trimIndent(),
        )

        val parsed = VaultOrigin.parseLogins(raw)
        assertEquals(2, parsed.size)

        val local = parsed[0]
        assertEquals("v1", local.id)
        assertEquals("Work Portal", local.label)
        assertEquals("https://portal.example.com:8443", local.origin)
        assertEquals(LoginIdentifier.EMAIL, local.identifierType)
        assertTrue(local.hasOtp)
        assertTrue(local.removable)

        val external = parsed[1]
        assertEquals("op:2", external.id)
        assertEquals(LoginIdentifier.PHONE, external.identifierType)
        assertFalse(external.hasOtp)
        assertFalse(external.removable)
        assertEquals("onepassword", external.backend)
    }
}
