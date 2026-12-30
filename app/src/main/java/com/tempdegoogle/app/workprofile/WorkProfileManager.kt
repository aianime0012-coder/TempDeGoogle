package com.tempdegoogle.app.workprofile

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Parcel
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
    val isDeviceOwner: Boolean = false,
    val hasSecondaryProfileOnDevice: Boolean,
    val workProfileUserId: Int? = null,
    val isWorkProfilePaused: Boolean = false,
    val hiddenGoogleAppsCount: Int,
    val crossProfileIsolated: Boolean
)

class WorkProfileManager(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
    private val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
    private val adminComponent = ComponentName(context, DeGoogleDeviceAdminReceiver::class.java)

    private fun isInsideManagedWorkProfile(): Boolean {
        val userId = Process.myUid() / 100000
        if (userId <= 0 || !dpm.isProfileOwnerApp(context.packageName)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { userManager.isManagedProfile }.getOrDefault(true)
        } else {
            true
        }
    }

    suspend fun getStatus(): WorkProfileStatus = withContext(Dispatchers.IO) {
        val supported = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
        val isProfileOwner = isInsideManagedWorkProfile()
        val isDeviceOwnerOrAdmin = dpm.isDeviceOwnerApp(context.packageName) || dpm.isAdminActive(adminComponent)
        val workUser = findManagedWorkProfile()
        val hasSecondary = workUser != null
        val workUserId = workUser?.let { parseUserId(it) }

        val isPaused = if (workUser != null && !isProfileOwner) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { userManager.isQuietModeEnabled(workUser) }.getOrDefault(false)
            } else {
                false
            }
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

        WorkProfileStatus(
            isProvisioningSupported = supported,
            isRunningInsideWorkProfile = isProfileOwner,
            isDeviceOwner = isDeviceOwnerOrAdmin && !isProfileOwner,
            hasSecondaryProfileOnDevice = hasSecondary,
            workProfileUserId = workUserId,
            isWorkProfilePaused = isPaused,
            hiddenGoogleAppsCount = hiddenCount,
            crossProfileIsolated = isolated
        )
    }

    /**
     * Finds the managed work profile where TempDeGoogle is installed, avoiding
     * misidentifying Clone or Private Space profiles on Android 14-15.
     */
    private fun findManagedWorkProfile(): UserHandle? {
        val currentUser = Process.myUserHandle()
        val candidates = userManager.userProfiles.filter { it != currentUser }
        if (candidates.isEmpty()) return null
        val la = launcherApps ?: return candidates.firstOrNull()
        return candidates.firstOrNull { user ->
            runCatching {
                la.getActivityList(context.packageName, user).isNotEmpty()
            }.getOrDefault(false)
        }
    }

    private fun parseUserId(handle: UserHandle): Int? {
        val parcel = Parcel.obtain()
        return try {
            handle.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            parcel.readInt().takeIf { it > 0 }
        } catch (_: Exception) {
            Regex("\\d+").find(handle.toString())?.value?.toIntOrNull()?.takeIf { it > 0 }
        } finally {
            parcel.recycle()
        }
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
        if (!isInsideManagedWorkProfile()) return@withContext 0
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
        if (!isInsideManagedWorkProfile()) return false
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
        val la = launcherApps ?: return false
        val workUser = findManagedWorkProfile() ?: return false
        val component = ComponentName(context.packageName, MainActivity::class.java.name)
        return runCatching {
            la.startMainActivity(component, workUser, null, null)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    suspend fun clearDeviceOwner(): Boolean = withContext(Dispatchers.IO) {
        val isDo = dpm.isDeviceOwnerApp(context.packageName)
        val isAdmin = dpm.isAdminActive(adminComponent)
        if (!isDo && !isAdmin) return@withContext false

        runCatching {
            if (isDo) {
                dpm.clearDeviceOwnerApp(context.packageName)
            }
            if (dpm.isAdminActive(adminComponent)) {
                dpm.removeActiveAdmin(adminComponent)
            }
            !dpm.isDeviceOwnerApp(context.packageName) && !dpm.isAdminActive(adminComponent)
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun wipeWorkProfile(): Boolean {
        if (!isInsideManagedWorkProfile() || dpm.isDeviceOwnerApp(context.packageName)) {
            return false
        }
        // Profile Owners always call wipeData(0) to remove a Managed Work Profile (wipeDevice requires Device Owner)
        return runCatching {
            dpm.wipeData(0)
            true
        }.getOrDefault(false)
    }
}
