package com.tempdegoogle.app.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellUserServiceTest {

    @Test
    fun buildPmArgs_enableAndDisable() {
        assertEquals(
            listOf("pm", "enable", "--user", "0", "com.google.android.gms"),
            ShellUserService.buildPmCommandArgs("com.google.android.gms", userId = 0, enable = true)
        )
        assertEquals(
            listOf("pm", "disable-user", "--user", "10", "com.android.vending"),
            ShellUserService.buildPmCommandArgs("com.android.vending", userId = 10, enable = false)
        )
    }

    @Test
    fun buildPmArgs_rejectsInvalidPackageOrUser() {
        assertNull(ShellUserService.buildPmCommandArgs("com.foo; rm -rf /", userId = 0, enable = false))
        assertNull(ShellUserService.buildPmCommandArgs("", userId = 0, enable = true))
        assertNull(ShellUserService.buildPmCommandArgs("com.foo\nid", userId = 0, enable = true))
        assertNull(ShellUserService.buildPmCommandArgs("com.google.android.gms", userId = -1, enable = true))
    }

    @Test
    fun workProfileArgs_requirePositiveUserId() {
        assertEquals(
            listOf("am", "start-user", "10"),
            ShellUserService.buildWorkProfileRunningArgs(userId = 10, running = true)
        )
        assertEquals(
            listOf("am", "stop-user", "-f", "10"),
            ShellUserService.buildWorkProfileRunningArgs(userId = 10, running = false)
        )
        assertEquals(
            listOf("pm", "remove-user", "--wait", "10"),
            ShellUserService.buildRemoveWorkProfileArgs(userId = 10, sdkInt = 30)
        )
        assertEquals(
            listOf("pm", "remove-user", "10"),
            ShellUserService.buildRemoveWorkProfileArgs(userId = 10, sdkInt = 29)
        )

        // Never allow stopping or removing primary user 0 or negative IDs
        assertNull(ShellUserService.buildWorkProfileRunningArgs(userId = 0, running = false))
        assertNull(ShellUserService.buildWorkProfileRunningArgs(userId = -1, running = true))
        assertNull(ShellUserService.buildRemoveWorkProfileArgs(userId = 0))
        assertNull(ShellUserService.buildRemoveWorkProfileArgs(userId = -5))
    }

    @Test
    fun buildPmArgs_handlesAllowedCharsAndRejectsShellMetacharacters() {
        assertEquals(
            listOf("pm", "enable", "--user", "0", "com.example.app_1"),
            ShellUserService.buildPmCommandArgs("com.example.app_1", userId = 0, enable = true)
        )
        for (bad in listOf("com.foo bar", "com.foo-bar", "com/foo", "com.foo|id", "com.foo`id`", " com.foo")) {
            assertNull("Expected null for $bad", ShellUserService.buildPmCommandArgs(bad, userId = 0, enable = false))
        }
    }

    @Test
    fun buildRemoveArgs_handlesApi34() {
        assertEquals(
            listOf("pm", "remove-user", "--wait", "10"),
            ShellUserService.buildRemoveWorkProfileArgs(userId = 10, sdkInt = 34)
        )
    }
}
