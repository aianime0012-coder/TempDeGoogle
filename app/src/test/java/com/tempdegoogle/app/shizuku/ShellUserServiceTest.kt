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
}
