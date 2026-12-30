package com.tempdegoogle.app.privacy

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTrackerScannerTest {

    @Test
    fun `detects granted permissions and embedded tracker SDKs`() {
        val report = AppTrackerScanner.evaluateSignals(
            packageName = "com.example.social",
            appName = "SocialApp",
            isSystemApp = false,
            isEnabled = true,
            requestedPermissions = setOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.CAMERA,
                "com.google.android.gms.permission.AD_ID"
            ),
            grantedPermissions = setOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                "com.google.android.gms.permission.AD_ID"
            ),
            componentAndMetaNames = listOf(
                "com.google.android.gms.measurement.AppMeasurementService",
                "com.facebook.appevents.AppEventsLogger",
                "com.appsflyer.SingleInstallBroadcastReceiver"
            )
        )

        assertEquals(3, report.trackedData.size)
        assertTrue(report.trackedData.any { it.category == "Precise Location" && it.isGranted })
        assertTrue(report.trackedData.any { it.category == "Camera" && !it.isGranted })
        assertTrue("Google Firebase Analytics" in report.embeddedTrackers)
        assertTrue("Meta / Facebook SDK" in report.embeddedTrackers)
        assertTrue("AppsFlyer Attribution" in report.embeddedTrackers)
        assertEquals(RiskLevel.HIGH, report.riskLevel)
    }

    @Test
    fun `app with no tracking signals gets low risk and zero score`() {
        val report = AppTrackerScanner.evaluateSignals(
            packageName = "org.foss.calculator",
            appName = "Calculator",
            isSystemApp = false,
            isEnabled = true,
            requestedPermissions = emptySet(),
            grantedPermissions = emptySet(),
            componentAndMetaNames = emptyList()
        )

        assertEquals(0, report.riskScore)
        assertEquals(RiskLevel.LOW, report.riskLevel)
        assertTrue(report.trackedData.isEmpty())
        assertTrue(report.embeddedTrackers.isEmpty())
    }

    @Test
    fun `does not double count location tiers or false-positive on substring`() {
        val report = AppTrackerScanner.evaluateSignals(
            packageName = "com.example.maps",
            appName = "Maps",
            isSystemApp = false,
            isEnabled = true,
            requestedPermissions = setOf(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            grantedPermissions = setOf(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            componentAndMetaNames = listOf("com.example.audio.sentry.PlayerService")
        )

        // Only highest location weight (25), not 25+18+10=53; audio.sentry should not match io.sentry
        assertEquals(25, report.riskScore)
        assertTrue(report.embeddedTrackers.isEmpty())
    }

    @Test
    fun `disabled app gets zero risk score`() {
        val report = AppTrackerScanner.evaluateSignals(
            packageName = "com.example.frozen",
            appName = "Frozen",
            isSystemApp = false,
            isEnabled = false,
            requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            grantedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            componentAndMetaNames = listOf("com.appsflyer.Receiver")
        )
        assertEquals(0, report.riskScore)
        assertEquals(RiskLevel.LOW, report.riskLevel)
    }

    @Test
    fun `requested-only permissions use one-third weight and deduplicates labels`() {
        val report = AppTrackerScanner.evaluateSignals(
            packageName = "com.example.sdk",
            appName = "SdkApp",
            isSystemApp = false,
            isEnabled = true,
            requestedPermissions = setOf(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION, // 25 -> 8
                Manifest.permission.ACCESS_COARSE_LOCATION,     // 10 -> 10 (granted, wins maxOf)
                Manifest.permission.CAMERA                      // 14 -> 4
            ),
            grantedPermissions = setOf(Manifest.permission.ACCESS_COARSE_LOCATION),
            componentAndMetaNames = listOf(
                "COM.GOOGLE.ANDROID.GMS.MEASUREMENT.AppMeasurementService",
                "wrapper.com.google.firebase.analytics.FirebaseReceiver",
                "prefix_io.sentry.android.core.SentryInitProvider"
            )
        )
        assertEquals(listOf("Google Firebase Analytics", "Sentry Telemetry"), report.embeddedTrackers)
        assertEquals(10 + 4 + 24, report.riskScore)
        assertEquals(RiskLevel.MODERATE, report.riskLevel)
    }

    @Test
    fun `caps riskScore at 100 while preserving rawScore for sorting`() {
        val (rawScore, report) = AppTrackerScanner.evaluateSignalsWithRawScore(
            packageName = "com.example.heavy",
            appName = "Heavy",
            isSystemApp = false,
            isEnabled = true,
            requestedPermissions = setOf(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_SMS,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CAMERA
            ),
            grantedPermissions = setOf(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_SMS,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CAMERA
            ),
            componentAndMetaNames = listOf("com.appsflyer.Receiver", "com.adjust.sdk.Adjust")
        )
        assertTrue(rawScore > 100)
        assertEquals(100, report.riskScore)
        assertEquals(RiskLevel.CRITICAL, report.riskLevel)
    }
}
