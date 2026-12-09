package com.tempdegoogle.app.workprofile

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import com.tempdegoogle.app.R
import com.tempdegoogle.app.shizuku.DeGoogleTier
import com.tempdegoogle.app.shizuku.GooglePackageCatalog

class DeGoogleDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        applyInitialProfilePolicy(context)
    }

    companion object {
        fun applyInitialProfilePolicy(context: Context) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = ComponentName(context, DeGoogleDeviceAdminReceiver::class.java)

            runCatching { dpm.setProfileName(admin, context.getString(R.string.work_profile_name)) }
            runCatching { dpm.setProfileEnabled(admin) }

            // Hide telemetry & Google user apps by default; keep core GMS available unless user hides it
            for (spec in GooglePackageCatalog.packages) {
                if (spec.tier != DeGoogleTier.CORE_SERVICES) {
                    runCatching { dpm.setApplicationHidden(admin, spec.packageName, true) }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE) }
            }
        }
    }
}
