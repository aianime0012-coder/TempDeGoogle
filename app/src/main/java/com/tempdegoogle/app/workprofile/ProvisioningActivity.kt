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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val allowedModes = intent.getIntegerArrayListExtra(
                        DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES
                    )
                    if (allowedModes != null && DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE !in allowedModes) {
                        setResult(RESULT_CANCELED)
                        finish()
                        return
                    }
                    val result = Intent().apply {
                        putExtra(
                            DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                            DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
                        )
                    }
                    setResult(RESULT_OK, result)
                } else {
                    setResult(RESULT_OK, Intent())
                }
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
