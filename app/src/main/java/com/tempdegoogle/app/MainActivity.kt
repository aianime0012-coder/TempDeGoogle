package com.tempdegoogle.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tempdegoogle.app.ui.DeGoogleViewModel
import com.tempdegoogle.app.ui.TempDeGoogleAppScreen
import com.tempdegoogle.app.ui.TempDeGoogleTheme
import com.tempdegoogle.app.ui.ThemeMode

class MainActivity : ComponentActivity() {

    private val viewModel: DeGoogleViewModel by viewModels()

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onVpnPermissionResult(granted = result.resultCode == RESULT_OK)
    }

    private val workProfileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            viewModel.showBanner("Work Profile setup was cancelled or is unsupported on this ROM.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Best-effort for Android 13+ FGS notification */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(useDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
            }

            TempDeGoogleTheme(themeMode = themeMode) {
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshAll(rescanTrackers = false)
                }
                TempDeGoogleAppScreen(
                    viewModel = viewModel,
                    onRequestVpnAndStart = { activateShizukuAfterGrant ->
                        requestVpnAndStart(activateShizukuAfterGrant)
                    },
                    onLaunchWorkProfileProvisioning = {
                        val intent = viewModel.createProvisionWorkProfileIntent()
                        if (intent.resolveActivity(packageManager) != null) {
                            runCatching { workProfileLauncher.launch(intent) }
                                .onFailure { viewModel.showBanner("Work Profile provisioning is not supported on this device.") }
                        } else {
                            viewModel.showBanner("Managed Work Profile provisioning is unavailable on this ROM.")
                        }
                    },
                    onOpenAppSettings = { pkg ->
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", pkg, null)
                        }
                        runCatching { startActivity(intent) }
                            .onFailure { viewModel.showBanner("Could not open Android App Settings.") }
                    },
                    onOpenUrl = { url ->
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        runCatching { startActivity(intent) }
                            .onFailure { viewModel.showBanner("No browser app found to open link.") }
                    }
                )
            }
        }
    }

    private fun requestVpnAndStart(activateShizukuAfterGrant: Boolean): Boolean {
        val prepareIntent = runCatching { VpnService.prepare(this) }.getOrNull()
        return if (prepareIntent != null) {
            viewModel.setPendingShizukuAfterVpnGrant(activateShizukuAfterGrant)
            val launched = runCatching { vpnPermissionLauncher.launch(prepareIntent) }.isSuccess
            if (!launched) {
                viewModel.setPendingShizukuAfterVpnGrant(false)
                viewModel.showBanner("Failed to open system VPN permission dialog.")
            }
            false
        } else {
            viewModel.startVpnFirewall()
        }
    }
}
