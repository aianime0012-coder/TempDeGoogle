package com.tempdegoogle.app.privacy

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class RiskLevel(val label: String) {
    CRITICAL("Critical"),
    HIGH("High"),
    MODERATE("Moderate"),
    LOW("Low")
}

data class TrackedDataAccess(
    val category: String,
    val permission: String,
    val isGranted: Boolean
)

data class AppPrivacyReport(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val trackedData: List<TrackedDataAccess>,
    val embeddedTrackers: List<String>,
    val riskScore: Int,
    val riskLevel: RiskLevel
)

/**
 * Scans installed apps on-device (no root required) to identify:
 * 1. Which sensitive user/device data each app can access (and whether it is currently granted).
 * 2. Which analytics/ad/crash-reporting tracker SDKs are embedded in the app's manifest components.
 */
object AppTrackerScanner {

    private data class PermissionRule(
        val permission: String,
        val category: String,
        val weight: Int
    )

    private val locationPermissions = setOf(
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val permissionRules = listOf(
        PermissionRule(Manifest.permission.ACCESS_BACKGROUND_LOCATION, "Background Location", 25),
        PermissionRule(Manifest.permission.ACCESS_FINE_LOCATION, "Precise Location", 18),
        PermissionRule(Manifest.permission.ACCESS_COARSE_LOCATION, "Approx. Location", 10),
        PermissionRule("com.google.android.gms.permission.AD_ID", "Advertising ID", 10),
        PermissionRule(Manifest.permission.READ_CONTACTS, "Contacts", 18),
        PermissionRule(Manifest.permission.GET_ACCOUNTS, "Google/Device Accounts", 14),
        PermissionRule(Manifest.permission.READ_CALL_LOG, "Call Log", 22),
        PermissionRule(Manifest.permission.READ_SMS, "SMS Messages", 22),
        PermissionRule(Manifest.permission.CAMERA, "Camera", 14),
        PermissionRule(Manifest.permission.RECORD_AUDIO, "Microphone", 16),
        PermissionRule(Manifest.permission.READ_PHONE_STATE, "Device / SIM ID", 12),
        PermissionRule(Manifest.permission.ACTIVITY_RECOGNITION, "Physical Activity", 12),
        PermissionRule(Manifest.permission.BLUETOOTH_SCAN, "Nearby Bluetooth", 10),
        PermissionRule(Manifest.permission.QUERY_ALL_PACKAGES, "Installed App List", 8)
    )

    private val trackerSignatures: List<Pair<String, String>> = listOf(
        "com.google.android.gms.measurement" to "Google Firebase Analytics",
        "com.google.firebase.analytics" to "Google Firebase Analytics",
        "com.google.firebase.crashlytics" to "Firebase Crashlytics",
        "com.google.android.gms.ads" to "Google AdMob / GMS Ads",
        "com.facebook.appevents" to "Meta / Facebook SDK",
        "com.facebook.sdk" to "Meta / Facebook SDK",
        "com.appsflyer" to "AppsFlyer Attribution",
        "com.adjust.sdk" to "Adjust Attribution",
        "io.branch.referral" to "Branch.io DeepLink Tracker",
        "com.onesignal" to "OneSignal Push/Analytics",
        "io.sentry" to "Sentry Telemetry",
        "com.mixpanel" to "Mixpanel Analytics",
        "com.amplitude" to "Amplitude Analytics",
        "com.applovin" to "AppLovin Ads",
        "com.unity3d.ads" to "Unity Ads"
    )

    private val compiledTrackerSignatures: List<Pair<Regex, String>> = trackerSignatures.map { (sig, label) ->
        Regex("(?:^|[._])${Regex.escape(sig)}(?:$|[._])") to label
    }

    suspend fun scanInstalledApps(context: Context): List<AppPrivacyReport> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val permFlags = PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS
        val componentFlags = PackageManager.GET_META_DATA or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or
            PackageManager.GET_ACTIVITIES or
            PackageManager.MATCH_DISABLED_COMPONENTS

        val installed = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
        val reports = ArrayList<Pair<Int, AppPrivacyReport>>(installed.size)

        for (appInfo in installed) {
            currentCoroutineContext().ensureActive()
            if (appInfo.packageName == context.packageName) continue

            val permInfo = runCatching { pm.getPackageInfo(appInfo.packageName, permFlags) }.getOrNull()
                ?: continue
            val compInfo = runCatching { pm.getPackageInfo(appInfo.packageName, componentFlags) }.getOrNull()

            val appName = appInfo.nonLocalizedLabel?.toString()
                ?: runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(appInfo.packageName)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            val (rawScore, report) = analyzePackageInfoWithRawScore(
                packageName = appInfo.packageName,
                appName = appName,
                isSystemApp = isSystem,
                isEnabled = appInfo.enabled,
                permInfo = permInfo,
                compInfo = compInfo ?: permInfo
            )
            if (report.trackedData.isNotEmpty() || report.embeddedTrackers.isNotEmpty()) {
                reports.add(rawScore to report)
            }
        }

        reports.sortedWith(
            compareByDescending<Pair<Int, AppPrivacyReport>> { it.first }
                .thenByDescending { it.second.embeddedTrackers.size }
                .thenBy { it.second.appName.lowercase() }
        ).map { it.second }
    }

    internal fun analyzePackageInfoWithRawScore(
        packageName: String,
        appName: String,
        isSystemApp: Boolean,
        isEnabled: Boolean,
        permInfo: PackageInfo,
        compInfo: PackageInfo
    ): Pair<Int, AppPrivacyReport> {
        val reqPerms = permInfo.requestedPermissions ?: emptyArray()
        val reqFlags = permInfo.requestedPermissionsFlags ?: IntArray(0)

        val grantedSet = HashSet<String>()
        val requestedSet = HashSet<String>()
        for (i in reqPerms.indices) {
            val perm = reqPerms[i]
            requestedSet.add(perm)
            val isGranted = i < reqFlags.size && (reqFlags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            if (isGranted) grantedSet.add(perm)
        }

        val componentNames = buildList {
            compInfo.services?.forEach { add(it.name) }
            compInfo.receivers?.forEach { add(it.name) }
            compInfo.providers?.forEach { add(it.name) }
            compInfo.activities?.forEach { add(it.name) }
            compInfo.applicationInfo?.metaData?.keySet()?.forEach { add(it) }
        }

        return evaluateSignalsWithRawScore(
            packageName = packageName,
            appName = appName,
            isSystemApp = isSystemApp,
            isEnabled = isEnabled,
            requestedPermissions = requestedSet,
            grantedPermissions = grantedSet,
            componentAndMetaNames = componentNames
        )
    }

    internal fun evaluateSignals(
        packageName: String,
        appName: String,
        isSystemApp: Boolean,
        isEnabled: Boolean,
        requestedPermissions: Set<String>,
        grantedPermissions: Set<String>,
        componentAndMetaNames: List<String>
    ): AppPrivacyReport = evaluateSignalsWithRawScore(
        packageName = packageName,
        appName = appName,
        isSystemApp = isSystemApp,
        isEnabled = isEnabled,
        requestedPermissions = requestedPermissions,
        grantedPermissions = grantedPermissions,
        componentAndMetaNames = componentAndMetaNames
    ).second

    /**
     * Pure-Kotlin evaluation function (also unit-testable on JVM without Android framework mocks).
     */
    internal fun evaluateSignalsWithRawScore(
        packageName: String,
        appName: String,
        isSystemApp: Boolean,
        isEnabled: Boolean,
        requestedPermissions: Set<String>,
        grantedPermissions: Set<String>,
        componentAndMetaNames: List<String>
    ): Pair<Int, AppPrivacyReport> {
        val trackedData = mutableListOf<TrackedDataAccess>()
        var nonLocationScore = 0
        var maxLocationScore = 0

        for (rule in permissionRules) {
            val isGranted = rule.permission in grantedPermissions
            val isRequested = isGranted || rule.permission in requestedPermissions
            if (isRequested) {
                trackedData.add(
                    TrackedDataAccess(
                        category = rule.category,
                        permission = rule.permission,
                        isGranted = isGranted
                    )
                )
                val pts = if (isGranted) rule.weight else (rule.weight / 3)
                if (rule.permission in locationPermissions) {
                    maxLocationScore = maxOf(maxLocationScore, pts)
                } else {
                    nonLocationScore += pts
                }
            }
        }

        val trackers = linkedSetOf<String>()
        for (name in componentAndMetaNames) {
            val lower = name.lowercase()
            for ((regex, label) in compiledTrackerSignatures) {
                if (regex.containsMatchIn(lower)) {
                    trackers.add(label)
                }
            }
        }

        val rawScore = if (!isEnabled) {
            0
        } else {
            nonLocationScore + maxLocationScore + (trackers.size * 12)
        }
        val cappedScore = rawScore.coerceIn(0, 100)
        val riskLevel = when {
            cappedScore >= 70 -> RiskLevel.CRITICAL
            cappedScore >= 45 -> RiskLevel.HIGH
            cappedScore >= 20 -> RiskLevel.MODERATE
            else -> RiskLevel.LOW
        }

        return rawScore to AppPrivacyReport(
            packageName = packageName,
            appName = appName,
            isSystemApp = isSystemApp,
            isEnabled = isEnabled,
            trackedData = trackedData,
            embeddedTrackers = trackers.toList(),
            riskScore = cappedScore,
            riskLevel = riskLevel
        )
    }

    private fun matchesPackageBoundary(name: String, sig: String): Boolean {
        return name.startsWith(sig) || name.contains(".$sig") || name.contains("_$sig")
    }
}
