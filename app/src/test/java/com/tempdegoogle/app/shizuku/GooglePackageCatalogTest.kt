package com.tempdegoogle.app.shizuku

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePackageCatalogTest {

    private val packageRegex = Regex("^[a-zA-Z0-9_.]+$")

    @Test
    fun `all catalog package names are valid`() {
        for (spec in GooglePackageCatalog.packages) {
            assertTrue("Invalid package: ${spec.packageName}", packageRegex.matches(spec.packageName))
        }
    }

    @Test
    fun `light preset excludes core gms`() {
        val lightPackages = GooglePackageCatalog.packagesForPreset(DeGooglePreset.LIGHT)
        assertTrue(lightPackages.isNotEmpty())
        assertFalse(lightPackages.any { it.tier == DeGoogleTier.CORE_SERVICES })
    }

    @Test
    fun `strict preset includes core gms`() {
        val strictPackages = GooglePackageCatalog.packagesForPreset(DeGooglePreset.STRICT)
        assertTrue(strictPackages.any { it.packageName == "com.google.android.gms" })
        assertTrue(strictPackages.any { it.packageName == "com.android.vending" })
    }

    @Test
    fun `balanced preset includes apps and telemetry but excludes core gms and has no duplicates`() {
        val balanced = GooglePackageCatalog.packagesForPreset(DeGooglePreset.BALANCED)
        assertTrue(balanced.any { it.tier == DeGoogleTier.TELEMETRY })
        assertTrue(balanced.any { it.tier == DeGoogleTier.USER_APPS })
        assertFalse(balanced.any { it.tier == DeGoogleTier.CORE_SERVICES })

        val names = GooglePackageCatalog.packages.map { it.packageName }
        assertTrue(names.size == names.toSet().size)
    }
}
