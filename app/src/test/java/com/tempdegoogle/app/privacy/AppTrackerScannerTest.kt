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
        assertTrue("Meta App Events" in report.embeddedTrackers)
        assertTrue("AppsFlyer Attribution" in report.embeddedTrackers)
        assertEquals(RiskLevel.CRITICAL, report.riskLevel)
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
}
