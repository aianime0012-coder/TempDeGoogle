package com.tempdegoogle.app.shizuku

enum class DeGoogleTier(
    val title: String,
    val description: String
) {
    TELEMETRY(
        title = "Telemetry & Bloat",
        description = "Ad services, feedback, location history, and background analytics. Safe to freeze."
    ),
    USER_APPS(
        title = "Google Apps",
        description = "Chrome, YouTube, Gmail, Maps, Photos, Drive, Google Search."
    ),
    CORE_SERVICES(
        title = "Core GMS (Strict)",
        description = "Play Services, Play Store, GSF. Closest to GrapheneOS, may pause push notifications & Play Integrity."
    )
}

enum class DeGooglePreset(
    val label: String,
    val summary: String,
    val tiers: Set<DeGoogleTier>
) {
    LIGHT(
        label = "Telemetry Only",
        summary = "Keeps Play Store & apps working while freezing background Google telemetry.",
        tiers = setOf(DeGoogleTier.TELEMETRY)
    ),
    BALANCED(
        label = "Apps + Telemetry",
        summary = "Freezes Google user apps & telemetry; keeps core GMS for banking/push.",
        tiers = setOf(DeGoogleTier.TELEMETRY, DeGoogleTier.USER_APPS)
    ),
    STRICT(
        label = "Strict (Graphene-like)",
        summary = "Freezes Telemetry, Google Apps, and Core GMS (Play Services & Play Store).",
        tiers = setOf(DeGoogleTier.TELEMETRY, DeGoogleTier.USER_APPS, DeGoogleTier.CORE_SERVICES)
    )
}

data class GooglePackageSpec(
    val packageName: String,
    val displayName: String,
    val tier: DeGoogleTier
)

object GooglePackageCatalog {
    val packages: List<GooglePackageSpec> = listOf(
        // Tier 1: Telemetry & Bloat
        GooglePackageSpec("com.google.android.adservices.api", "Android Ad Services", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.gms.location.history", "Google Location History", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.feedback", "Market Feedback Agent", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.mainline.telemetry", "Mainline Telemetry", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.partnersetup", "Google Partner Setup", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.onetimeinitializer", "One Time Initializer", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.printservice.recommendation", "Print Service Recommendation", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.apps.turbo", "Device Health Services", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.as", "Android System Intelligence", DeGoogleTier.TELEMETRY),
        GooglePackageSpec("com.google.android.as.oss", "Private Compute Services", DeGoogleTier.TELEMETRY),

        // Tier 2: Google User Apps
        GooglePackageSpec("com.android.chrome", "Google Chrome", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.googlequicksearchbox", "Google App / Search", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.youtube", "YouTube", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.apps.maps", "Google Maps", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.gm", "Gmail", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.apps.photos", "Google Photos", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.apps.docs", "Google Drive", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.calendar", "Google Calendar", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.apps.messaging", "Google Messages", DeGoogleTier.USER_APPS),
        GooglePackageSpec("com.google.android.dialer", "Google Phone", DeGoogleTier.USER_APPS),

        // Tier 3: Core Google Services
        GooglePackageSpec("com.google.android.gms", "Google Play Services", DeGoogleTier.CORE_SERVICES),
        GooglePackageSpec("com.android.vending", "Google Play Store", DeGoogleTier.CORE_SERVICES),
        GooglePackageSpec("com.google.android.gsf", "Google Services Framework", DeGoogleTier.CORE_SERVICES),
        GooglePackageSpec("com.google.android.syncadapters.contacts", "Google Contacts Sync", DeGoogleTier.CORE_SERVICES),
        GooglePackageSpec("com.google.android.syncadapters.calendar", "Google Calendar Sync", DeGoogleTier.CORE_SERVICES)
    )

    fun packagesForPreset(preset: DeGooglePreset): List<GooglePackageSpec> =
        packages.filter { it.tier in preset.tiers }
}
