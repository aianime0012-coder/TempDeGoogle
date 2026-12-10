package com.tempdegoogle.app.workprofile

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import com.tempdegoogle.app.MainActivity
import com.tempdegoogle.app.shizuku.GooglePackageCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WorkProfileStatus(
    val isProvisioningSupported: Boolean,
    val isRunningInsideWorkProfile: Boolean,
    val hasSecondaryProfileOnDevice: Boolean,
    val workProfileUserId: Int? = null,
    val isWorkProfilePaused: Boolean = false,
    val hiddenGoogleAppsCount: Int,
    val crossProfileIsolated: Boolean
)

class WorkProfileManager(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
    private val adminComponent = ComponentName(context, DeGoogleDeviceAdminReceiver::class.java)

    fun getStatus(): WorkProfileStatus {
        val supported = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
        val isProfileOwner = dpm.isProfileOwnerApp(context.packageName)
        val currentUser = Process.myUserHandle()
        val workUser = userManager.userProfiles.firstOrNull { it != currentUser }
        val hasSecondary = workUser != null
        val workUserId = workUser?.let { parseUserId(it) }
        val isPaused = if (workUser != null && !isProfileOwner) {
            runCatching {
                val quiet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && userManager.isQuietModeEnabled(workUser)
                val stopped = !userManager.isUserRunning(workUser)
                quiet || stopped
            }.getOrDefault(false)
        } else {
            false
        }

        var hiddenCount = 0
        var isolated = false
        if (isProfileOwner) {
            for (spec in GooglePackageCatalog.packages) {
                val isHidden = runCatching {
                    dpm.isApplicationHidden(adminComponent, spec.packageName)
                }.getOrDefault(false)
                if (isHidden) hiddenCount++
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                isolated = runCatching {
                    dpm.getUserRestrictions(adminComponent)
                        .getBoolean(UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE, false)
                }.getOrDefault(false)
            }
        }

        return WorkProfileStatus(
            isProvisioningSupported = supported,
            isRunningInsideWorkProfile = isProfileOwner,
            hasSecondaryProfileOnDevice = hasSecondary,
            workProfileUserId = workUserId,
            isWorkProfilePaused = isPaused,
            hiddenGoogleAppsCount = hiddenCount,
            crossProfileIsolated = isolated
        )
    }

    private fun parseUserId(handle: UserHandle): Int? {
        val fromText = Regex("\\d+").find(handle.toString())?.value?.toIntOrNull()
        val id = fromText ?: handle.hashCode()
        return id.takeIf { it > 0 }
    }

    fun createProvisionIntent(): Intent {
        return Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                adminComponent
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_EDUCATION_SCREENS, false)
            }
        }
    }

    suspend fun setGoogleAppsHidden(hide: Boolean): Int = withContext(Dispatchers.IO) {
        if (!dpm.isProfileOwnerApp(context.packageName)) return@withContext 0
        var changed = 0
        for (spec in GooglePackageCatalog.packages) {
            val ok = runCatching {
                dpm.setApplicationHidden(adminComponent, spec.packageName, hide)
            }.getOrDefault(false)
            if (ok) changed++
        }
        changed
    }

    fun setCrossProfileIsolation(isolated: Boolean): Boolean {
        if (!dpm.isProfileOwnerApp(context.packageName)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                if (isolated) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE)
                } else {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE)
                }
                true
            }.getOrDefault(false)
        } else {
            false
        }
    }

    fun openInWorkProfile(): Boolean {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return false
        val currentUser = Process.myUserHandle()
        val workUser = userManager.userProfiles.firstOrNull { it != currentUser } ?: return false
        val component = ComponentName(context.packageName, MainActivity::class.java.name)
        return runCatching {
            launcherApps.startMainActivity(component, workUser, null, null)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun wipeWorkProfile(): Boolean {
        if (!dpm.isProfileOwnerApp(context.packageName) || dpm.isDeviceOwnerApp(context.packageName)) {
            return false
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                dpm.wipeDevice(0)
            } else {
                dpm.wipeData(0)
            }
            true
        }.getOrDefault(false)
    }
}
