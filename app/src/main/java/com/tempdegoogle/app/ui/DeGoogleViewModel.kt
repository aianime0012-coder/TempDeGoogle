package com.tempdegoogle.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tempdegoogle.app.TempDeGoogleApp
import com.tempdegoogle.app.privacy.AppPrivacyReport
import com.tempdegoogle.app.privacy.AppTrackerScanner
import com.tempdegoogle.app.shizuku.DeGooglePreset
import com.tempdegoogle.app.shizuku.InstalledGooglePackage
import com.tempdegoogle.app.shizuku.ShizukuStatus
import com.tempdegoogle.app.vpn.DeGoogleVpnService
import com.tempdegoogle.app.vpn.VpnFirewallMode
import com.tempdegoogle.app.vpn.VpnFirewallState
import com.tempdegoogle.app.workprofile.WorkProfileStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DeGoogleViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TempDeGoogleApp
    private val shizuku = app.shizukuManager
    private val workProfile = app.workProfileManager
    private val prefs = app.getSharedPreferences("temp_degoogle_prefs", Context.MODE_PRIVATE)

    val shizukuStatus: StateFlow<ShizukuStatus> = shizuku.status
    val installedPackages: StateFlow<List<InstalledGooglePackage>> = shizuku.packages
    val shizukuLog: StateFlow<String> = shizuku.lastLog

    val vpnState: StateFlow<VpnFirewallState> = DeGoogleVpnService.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VpnFirewallState())

    private val _selectedPreset = MutableStateFlow(DeGooglePreset.BALANCED)
    val selectedPreset: StateFlow<DeGooglePreset> = _selectedPreset.asStateFlow()

    private val _vpnMode = MutableStateFlow(loadVpnMode())
    val vpnMode: StateFlow<VpnFirewallMode> = _vpnMode.asStateFlow()

    private val _firewalledPackages = MutableStateFlow(loadFirewalledPackages())
    val firewalledPackages: StateFlow<Set<String>> = _firewalledPackages.asStateFlow()

    private val _workProfileStatus = MutableStateFlow(workProfile.getStatus())
    val workProfileStatus: StateFlow<WorkProfileStatus> = _workProfileStatus.asStateFlow()

    private val _privacyReports = MutableStateFlow<List<AppPrivacyReport>>(emptyList())
    val privacyReports: StateFlow<List<AppPrivacyReport>> = _privacyReports.asStateFlow()

    private val _isScanningTrackers = MutableStateFlow(false)
    val isScanningTrackers: StateFlow<Boolean> = _isScanningTrackers.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyPackage = MutableStateFlow<String?>(null)
    val busyPackage: StateFlow<String?> = _busyPackage.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    init {
        viewModelScope.launch {
            DeGoogleVpnService.state.collect { state ->
                if (state.isRunning) {
                    _vpnMode.value = state.mode
                }
                state.errorMessage?.let { err ->
                    _bannerMessage.value = err
                    DeGoogleVpnService.clearError()
                }
            }
        }
        refreshAll(rescanTrackers = true)
    }

    fun refreshAll(forceRebindShizuku: Boolean = false, rescanTrackers: Boolean = false) {
        shizuku.refreshStatus(forceRebind = forceRebindShizuku)
        _workProfileStatus.value = workProfile.getStatus()
        viewModelScope.launch {
            shizuku.refreshInstalledPackages()
            if (rescanTrackers) {
                scanTrackersInternal()
            }
        }
    }

    fun scanTrackers() {
        if (_isScanningTrackers.value) return
        viewModelScope.launch {
            scanTrackersInternal()
        }
    }

    private suspend fun scanTrackersInternal() {
        _isScanningTrackers.value = true
        _privacyReports.value = runCatching {
            AppTrackerScanner.scanInstalledApps(app)
        }.getOrDefault(emptyList())
        _isScanningTrackers.value = false
    }

    fun selectPreset(preset: DeGooglePreset) {
        _selectedPreset.value = preset
    }

    fun selectVpnMode(mode: VpnFirewallMode) {
        _vpnMode.value = mode
        prefs.edit().putString(KEY_VPN_MODE, mode.name).apply()
    }

    fun toggleFirewalledPackage(pkg: String) {
        val updated = _firewalledPackages.value.toMutableSet()
        if (!updated.add(pkg)) {
            updated.remove(pkg)
        }
        _firewalledPackages.value = updated
        prefs.edit().putStringSet(KEY_FIREWALLED_PACKAGES, updated).apply()
    }

    fun requestShizukuPermission() {
        shizuku.requestPermission()
    }

    fun togglePackage(pkg: InstalledGooglePackage) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyPackage.value = pkg.spec.packageName
            val ok = shizuku.setPackageEnabled(pkg.spec.packageName, enable = !pkg.isEnabled)
            if (!ok) {
                _bannerMessage.value = "Could not update ${pkg.spec.displayName}. Check Shizuku status."
            } else {
                scanTrackersInternal()
            }
            _busyPackage.value = null
            _isBusy.value = false
        }
    }

    fun setPackageEnabledByName(packageName: String, appName: String, enable: Boolean) {
        if (shizukuStatus.value != ShizukuStatus.READY) {
            _bannerMessage.value = "Start and authorize Shizuku first to manage $appName."
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyPackage.value = packageName
            val ok = shizuku.setPackageEnabled(packageName, enable = enable)
            if (ok) {
                _bannerMessage.value = if (enable) "Unfroze $appName." else "Temporarily froze $appName."
                scanTrackersInternal()
            } else {
                _bannerMessage.value = "Failed to update $appName via Shizuku."
            }
            _busyPackage.value = null
            _isBusy.value = false
        }
    }

    fun applySelectedPreset() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val count = shizuku.applyPreset(_selectedPreset.value)
            scanTrackersInternal()
            _bannerMessage.value = "Froze $count Google package(s) using ${_selectedPreset.value.label}."
            _isBusy.value = false
        }
    }

    fun restoreAllFrozenPackages() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val count = shizuku.restoreAllFrozen()
            scanTrackersInternal()
            _bannerMessage.value = "Restored $count previously frozen Google package(s)."
            _isBusy.value = false
        }
    }

    fun notifyActivateWithShizukuState(vpnStarted: Boolean) {
        when (shizukuStatus.value) {
            ShizukuStatus.READY -> applySelectedPreset()
            ShizukuStatus.BINDING -> _bannerMessage.value = if (vpnStarted) {
                "Starting firewall; Shizuku is still connecting."
            } else {
                "Shizuku is still connecting—try again in a moment."
            }
            ShizukuStatus.PERMISSION_REQUIRED -> _bannerMessage.value =
                "Grant Shizuku permission in the Shizuku tab to also freeze Google apps."
            ShizukuStatus.NOT_RUNNING -> _bannerMessage.value =
                "Start Shizuku via Wireless Debugging to also freeze Google packages."
        }
    }

    fun notifyRestoreWithShizukuState() {
        if (shizukuStatus.value == ShizukuStatus.READY) {
            restoreAllFrozenPackages()
        } else {
            _bannerMessage.value = "Restored normal mode (Shizuku not connected, no packages changed)."
        }
    }

    fun startVpnFirewall(): Boolean {
        val pkgs = _firewalledPackages.value
        if (_vpnMode.value == VpnFirewallMode.APP_SINKHOLE && pkgs.isEmpty()) {
            _bannerMessage.value = "Select at least one Google package in the Firewall tab."
            return false
        }
        if (_vpnMode.value == VpnFirewallMode.DNS_TELEMETRY_SINKHOLE) {
            warnIfPrivateDnsEnabled()
        }
        val intent = Intent(app, DeGoogleVpnService::class.java).apply {
            action = DeGoogleVpnService.ACTION_START
            putExtra(DeGoogleVpnService.EXTRA_MODE, _vpnMode.value.name)
            putStringArrayListExtra(DeGoogleVpnService.EXTRA_PACKAGES, ArrayList(pkgs))
        }
        ContextCompat.startForegroundService(app, intent)
        return true
    }

    private fun warnIfPrivateDnsEnabled() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val mode = runCatching {
            Settings.Global.getString(app.contentResolver, "private_dns_mode")
        }.getOrNull()
        if (mode == "hostname" || mode == "opportunistic") {
            _bannerMessage.value =
                "Android Private DNS ($mode) is enabled and may bypass the local DNS blocker."
        }
    }

    fun stopVpnFirewall() {
        val intent = Intent(app, DeGoogleVpnService::class.java).apply {
            action = DeGoogleVpnService.ACTION_STOP
        }
        runCatching { app.startService(intent) }
            .onFailure { ContextCompat.startForegroundService(app, intent) }
    }

    fun hideGoogleAppsInWorkProfile(hide: Boolean) {
        viewModelScope.launch {
            _isBusy.value = true
            val count = workProfile.setGoogleAppsHidden(hide)
            _workProfileStatus.value = workProfile.getStatus()
            _bannerMessage.value = if (hide) {
                "Hid $count Google app(s) inside Work Profile."
            } else {
                "Unhid $count Google app(s) inside Work Profile."
            }
            _isBusy.value = false
        }
    }

    fun setCrossProfileIsolation(isolated: Boolean) {
        val ok = workProfile.setCrossProfileIsolation(isolated)
        _workProfileStatus.value = workProfile.getStatus()
        if (!ok) {
            _bannerMessage.value = "Could not update cross-profile restriction."
        }
    }

    fun openInWorkProfile() {
        if (!workProfile.openInWorkProfile()) {
            _bannerMessage.value = "Could not launch Work Profile app. Open TempDeGoogle from your Work tab."
        }
    }

    fun setWorkProfilePaused(pause: Boolean) {
        val userId = _workProfileStatus.value.workProfileUserId
        if (userId == null) {
            _bannerMessage.value = "No secondary Work Profile found."
            return
        }
        if (shizukuStatus.value != ShizukuStatus.READY) {
            _bannerMessage.value = "Start and authorize Shizuku to pause/resume the Work Profile from here."
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val ok = shizuku.setWorkProfileRunning(userId, running = !pause)
            _workProfileStatus.value = workProfile.getStatus()
            _bannerMessage.value = when {
                ok && pause -> "Work Profile paused."
                ok && !pause -> "Work Profile resumed."
                else -> "Failed to update Work Profile state via Shizuku."
            }
            _isBusy.value = false
        }
    }

    fun wipeWorkProfile() {
        val status = workProfile.getStatus()
        if (status.isRunningInsideWorkProfile) {
            if (!workProfile.wipeWorkProfile()) {
                _bannerMessage.value = "Could not wipe Work Profile."
            }
            return
        }

        val userId = status.workProfileUserId
        if (shizukuStatus.value == ShizukuStatus.READY && userId != null) {
            if (_isBusy.value) return
            viewModelScope.launch {
                _isBusy.value = true
                val ok = shizuku.removeWorkProfile(userId)
                _workProfileStatus.value = workProfile.getStatus()
                _bannerMessage.value = if (ok) {
                    "Work Profile removed from device."
                } else {
                    "Failed to remove Work Profile via Shizuku."
                }
                _isBusy.value = false
            }
        } else if (!workProfile.openInWorkProfile()) {
            _bannerMessage.value = "Start Shizuku or open TempDeGoogle inside the Work Profile to remove it."
        }
    }

    fun createProvisionWorkProfileIntent(): Intent = workProfile.createProvisionIntent()

    fun showBanner(message: String) {
        _bannerMessage.value = message
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun cycleThemeMode() {
        val entries = ThemeMode.entries
        val next = entries[(_themeMode.value.ordinal + 1) % entries.size]
        _themeMode.value = next
        prefs.edit().putString(KEY_THEME_MODE, next.name).apply()
        _bannerMessage.value = "Theme: ${next.label}"
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    private fun loadVpnMode(): VpnFirewallMode {
        val raw = prefs.getString(KEY_VPN_MODE, VpnFirewallMode.APP_SINKHOLE.name)
        return runCatching { VpnFirewallMode.valueOf(raw ?: VpnFirewallMode.APP_SINKHOLE.name) }
            .getOrDefault(VpnFirewallMode.APP_SINKHOLE)
    }

    private fun loadFirewalledPackages(): Set<String> {
        return prefs.getStringSet(KEY_FIREWALLED_PACKAGES, null)?.toSet()
            ?: DeGoogleVpnService.DEFAULT_FIREWALLED_PACKAGES
    }

    companion object {
        private const val KEY_FIREWALLED_PACKAGES = "firewalled_packages"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_VPN_MODE = "vpn_mode"
    }
}
