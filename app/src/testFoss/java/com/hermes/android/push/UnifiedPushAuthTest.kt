package com.hermes.android.push

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnifiedPushAuthTest {

    @Test
    fun secB2UnifiedPushAuthorizationRejectsStaticAndForgedTokens() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        FlavorPushTransport.clearAuthState(context)

        // Before registration, no token is stored -> every broadcast must be rejected.
        assertFalse(
            FlavorPushTransport.isAuthorizedBroadcast(
                expectedToken = FlavorPushTransport.readStoredToken(context),
                expectedDistributor = FlavorPushTransport.readConfiguredDistributor(context),
                receivedToken = "hermes_default",
                senderPackage = "io.heckel.ntfy",
            )
        )

        val token = FlavorPushTransport.getOrCreateInstanceToken(context)
        assertTrue(token.length == 32 && token != "hermes_default")

        // Static token or mismatched token fails.
        assertFalse(
            FlavorPushTransport.isAuthorizedBroadcast(
                expectedToken = token,
                expectedDistributor = "io.heckel.ntfy",
                receivedToken = "hermes_default",
                senderPackage = "io.heckel.ntfy",
            )
        )

        // Matching token from wrong sender package on API 34+ fails.
        assertFalse(
            FlavorPushTransport.isAuthorizedBroadcast(
                expectedToken = token,
                expectedDistributor = "io.heckel.ntfy",
                receivedToken = token,
                senderPackage = "com.evil.rogueapp",
            )
        )

        // Matching token from expected distributor passes.
        assertTrue(
            FlavorPushTransport.isAuthorizedBroadcast(
                expectedToken = token,
                expectedDistributor = "io.heckel.ntfy",
                receivedToken = token,
                senderPackage = "io.heckel.ntfy",
            )
        )

        // Endpoint validation rejects cleartext, userinfo, and hostless URLs.
        assertTrue(FlavorPushTransport.isValidHttpsEndpoint("https://ntfy.sh/up123456"))
        assertFalse(FlavorPushTransport.isValidHttpsEndpoint("http://ntfy.sh/up123456"))
        assertFalse(FlavorPushTransport.isValidHttpsEndpoint("https://user:pass@ntfy.sh/up123456"))
        assertFalse(FlavorPushTransport.isValidHttpsEndpoint("https:///only-path"))
    }
}
