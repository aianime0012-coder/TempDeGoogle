package com.tempdegoogle.app.vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleBlocklistTest {

    @Test
    fun `normalizes case whitespace and trailing dots`() {
        assertTrue(GoogleBlocklist.isBlockedDomain("  SSL.GOOGLE-ANALYTICS.COM..  "))
        assertTrue(GoogleBlocklist.isBlockedDomain("App-Measurement.Com."))
        assertFalse(GoogleBlocklist.isBlockedDomain(""))
        assertFalse(GoogleBlocklist.isBlockedDomain("   "))
        assertFalse(GoogleBlocklist.isBlockedDomain("."))
    }

    @Test
    fun `enforces dot boundary and does not overblock parent domains`() {
        assertFalse(GoogleBlocklist.isBlockedDomain("notgoogle-analytics.com"))
        assertFalse(GoogleBlocklist.isBlockedDomain("my-doubleclick.net"))
        assertFalse(GoogleBlocklist.isBlockedDomain("googleapis.com"))
        assertFalse(GoogleBlocklist.isBlockedDomain("google.com"))
    }

    @Test
    fun `matches extraDomains for exact and subdomains`() {
        val extras = setOf("telemetry.example.org")
        assertTrue(GoogleBlocklist.isBlockedDomain("telemetry.example.org", extras))
        assertTrue(GoogleBlocklist.isBlockedDomain("v2.telemetry.example.org", extras))
        assertFalse(GoogleBlocklist.isBlockedDomain("mytelemetry.example.org", extras))
        assertFalse(GoogleBlocklist.isBlockedDomain("example.org", extras))
    }
}
