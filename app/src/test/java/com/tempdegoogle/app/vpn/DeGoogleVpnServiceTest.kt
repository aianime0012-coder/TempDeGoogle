package com.tempdegoogle.app.vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeGoogleVpnServiceTest {

    @Test
    fun sessionTracker_staleSessionCannotClearNewerSession() {
        val tracker = VpnSessionTracker()
        val first = tracker.startNewSession()
        assertTrue(tracker.isCurrent(first))

        val second = tracker.startNewSession()
        assertFalse(tracker.isCurrent(first))
        assertTrue(tracker.isCurrent(second))

        // Stale stop/onDestroy from first session must not clear second session
        assertFalse(tracker.endSessionIfCurrent(first))
        assertTrue(tracker.isCurrent(second))

        // Ending the active session succeeds and clears current
        assertTrue(tracker.endSessionIfCurrent(second))
        assertFalse(tracker.isCurrent(second))
        assertFalse(tracker.isCurrent(0L))
        assertFalse(tracker.endSessionIfCurrent(0L))
    }

    @Test
    fun defaultFirewalledPackages_excludesCoreGms() {
        assertFalse("com.google.android.gms" in DeGoogleVpnService.DEFAULT_FIREWALLED_PACKAGES)
        assertFalse("com.android.vending" in DeGoogleVpnService.DEFAULT_FIREWALLED_PACKAGES)
        assertFalse("com.google.android.gsf" in DeGoogleVpnService.DEFAULT_FIREWALLED_PACKAGES)
    }
}
