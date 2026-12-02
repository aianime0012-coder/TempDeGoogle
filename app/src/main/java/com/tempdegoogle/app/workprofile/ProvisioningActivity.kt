package com.tempdegoogle.app.workprofile

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Handles Android 12–14+ managed profile provisioning callbacks
 * (ACTION_GET_PROVISIONING_MODE and ACTION_ADMIN_POLICY_COMPLIANCE).
 */
class ProvisioningActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        when (intent?.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> {
                val result = Intent().apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        putExtra(
                            DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                            DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
                        )
                    }
                }
                setResult(RESULT_OK, result)
            }

            DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE -> {
                DeGoogleDeviceAdminReceiver.applyInitialProfilePolicy(this)
                setResult(RESULT_OK)
            }

            else -> setResult(RESULT_CANCELED)
        }
        finish()
    }
}
