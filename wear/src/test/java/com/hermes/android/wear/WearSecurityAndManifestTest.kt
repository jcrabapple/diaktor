package com.hermes.android.wear

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * `REDCHECK-W1`: Verifies `:wear` manifest security invariants (`allowBackup="false"`,
 * `usesCleartextTraffic="false"`, `network_security_config.xml` `cleartextTrafficPermitted="false"`,
 * `com.google.android.wearable.standalone="true"`, and stripped phone Telecom/ReadAloud components).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearSecurityAndManifestTest {

    @Test
    fun `REDCHECK-W1 wear manifest disables backup and cleartext, sets standalone true, and strips Telecom permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)

        assertEquals(
            "applicationId must match :app for Wear Data Layer peer authentication",
            "com.hermes.android",
            context.packageName,
        )
        assertEquals(
            "REDCHECK-W1: android:allowBackup must be false",
            0,
            appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP,
        )
        assertEquals(
            "REDCHECK-W1: android:usesCleartextTraffic must be false",
            0,
            appInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC,
        )
        assertNotNull("Manifest meta-data bundle must exist", appInfo.metaData)
        assertTrue(
            "REDCHECK-W1: com.google.android.wearable.standalone must be true",
            appInfo.metaData.getBoolean("com.google.android.wearable.standalone", false),
        )

        // Parse R.xml.network_security_config and assert base-config cleartextTrafficPermitted="false" and zero "true" entries
        val parser = context.resources.getXml(R.xml.network_security_config)
        var sawBaseConfigFalse = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                for (i in 0 until parser.attributeCount) {
                    val attrName = parser.getAttributeName(i)
                    val attrVal = parser.getAttributeValue(i)
                    if (attrName == "cleartextTrafficPermitted") {
                        assertFalse(
                            "REDCHECK-W1: network_security_config must never permit cleartext traffic",
                            attrVal.equals("true", ignoreCase = true),
                        )
                        if (parser.name == "base-config" && attrVal == "false") {
                            sawBaseConfigFalse = true
                        }
                    }
                }
            }
            event = parser.next()
        }
        assertTrue(
            "REDCHECK-W1: network_security_config must declare <base-config cleartextTrafficPermitted=\"false\" />",
            sawBaseConfigFalse,
        )

        // Verify phone-only Telecom & multicast permissions were stripped via tools:node="remove"
        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requestedPerms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(requestedPerms.contains(android.Manifest.permission.RECORD_AUDIO))
        assertTrue(requestedPerms.contains(android.Manifest.permission.FOREGROUND_SERVICE_MICROPHONE))
        assertFalse(
            "MANAGE_OWN_CALLS must be stripped from :wear merged manifest",
            requestedPerms.contains("android.permission.MANAGE_OWN_CALLS"),
        )
        assertFalse(
            "CHANGE_WIFI_MULTICAST_STATE must be stripped from :wear merged manifest",
            requestedPerms.contains("android.permission.CHANGE_WIFI_MULTICAST_STATE"),
        )

        // Verify ReadAloudService is stripped while HermesVoiceService, Tile, Complication, and Listener exist
        assertNotNull(
            pm.getServiceInfo(
                ComponentName(context, com.hermes.android.audio.service.HermesVoiceService::class.java),
                0,
            )
        )
        assertNotNull(
            pm.getServiceInfo(
                ComponentName(context, com.hermes.android.wear.tile.DiaktorVoiceTileService::class.java),
                0,
            )
        )
        assertNotNull(
            pm.getServiceInfo(
                ComponentName(context, com.hermes.android.wear.complication.DiaktorVoiceComplicationService::class.java),
                0,
            )
        )
        assertNotNull(
            pm.getServiceInfo(
                ComponentName(context, com.hermes.android.wear.service.WearPairingListenerService::class.java),
                0,
            )
        )
        try {
            pm.getServiceInfo(
                ComponentName(context.packageName, "com.hermes.android.audio.readaloud.ReadAloudService"),
                0,
            )
            fail("ReadAloudService must be removed from :wear merged manifest")
        } catch (_: PackageManager.NameNotFoundException) {
            // Expected
        }
    }
}
