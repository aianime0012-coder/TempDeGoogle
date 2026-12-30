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
import com.tempdegoogle.app.shizuku.DeGoogleTier
import com.tempdegoogle.app.shizuku.InstalledGooglePackage
import com.tempdegoogle.app.shizuku.ShizukuStatus
import com.tempdegoogle.app.vpn.DeGoogleVpnService
import com.tempdegoogle.app.vpn.VpnFirewallMode
import com.tempdegoogle.app.vpn.VpnFirewallState
import com.tempdegoogle.app.workprofile.WorkProfileStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DeGoogleViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TempDeGoogleApp
    private val shizuku = app.shizukuManager
    private val workProfile = app.workProfileManager
    private val prefs = app.getSharedPreferences("temp_degoogle_prefs", Context.MODE_PRIVATE)
    private val scanMutex = Mutex()

    val shizukuStatus: StateFlow<ShizukuStatus> = shizuku.status
    val installedPackages: StateFlow<List<InstalledGooglePackage>> = shizuku.packages
    val shizukuLog: StateFlow<String> = shizuku.lastLog

    val vpnState: StateFlow<VpnFirewallState> = DeGoogleVpnService.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VpnFirewallState())

    private val _selectedPreset = MutableStateFlow(loadSelectedPreset())
    val selectedPreset: StateFlow<DeGooglePreset> = _selectedPreset.asStateFlow()

    private val _vpnMode = MutableStateFlow(loadVpnMode())
    val vpnMode: StateFlow<VpnFirewallMode> = _vpnMode.asStateFlow()

    private val _firewalledPackages = MutableStateFlow(loadFirewalledPackages())
    val firewalledPackages: StateFlow<Set<String>> = _firewalledPackages.asStateFlow()

    private val _workProfileStatus = MutableStateFlow(
        WorkProfileStatus(
            isProvisioningSupported = false,
            isRunningInsideWorkProfile = false,
            hasSecondaryProfileOnDevice = false,
            hiddenGoogleAppsCount = 0,
            crossProfileIsolated = false
        )
    )
    val workProfileStatus: StateFlow<WorkProfileStatus> = _workProfileStatus.asStateFlow()

    private val _privacyReports = MutableStateFlow<List<AppPrivacyReport>>(emptyList())
    val privacyReports: StateFlow<List<AppPrivacyReport>> = _privacyReports.asStateFlow()

    private val _isScanningTrackers = MutableStateFlow(false)
    val isScanningTrackers: StateFlow<Boolean> = _isScanningTrackers.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyPackage = MutableStateFlow<String?>(null)
    val busyPackage: StateFlow<String?> = _busyPackage.asStateFlow()

    private val _bannerChannel = Channel<String>(Channel.BUFFERED)
    val bannerEvents: Flow<String> = _bannerChannel.receiveAsFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    // Preserved tab search/filter state
    private val _trackersQuery = MutableStateFlow("")
    val trackersQuery: StateFlow<String> = _trackersQuery.asStateFlow()

    private val _trackersFilterMode = MutableStateFlow(0)
    val trackersFilterMode: StateFlow<Int> = _trackersFilterMode.asStateFlow()

    private val _shizukuQuery = MutableStateFlow("")
    val shizukuQuery: StateFlow<String> = _shizukuQuery.asStateFlow()

    private val _shizukuTier = MutableStateFlow<DeGoogleTier?>(null)
    val shizukuTier: StateFlow<DeGoogleTier?> = _shizukuTier.asStateFlow()

    private val _expandedTrackerPkg = MutableStateFlow<String?>(null)
    val expandedTrackerPkg: StateFlow<String?> = _expandedTrackerPkg.asStateFlow()

    private var pendingShizukuAfterVpnGrant = false

    init {
        viewModelScope.launch {
            DeGoogleVpnService.state.collect { state ->
                state.errorMessage?.let { err ->
                    emitBanner(err)
                    DeGoogleVpnService.clearError()
                }
            }
        }
        scanTrackers()
    }

    fun setExpandedTrackerPkg(pkg: String?) {
        _expandedTrackerPkg.value = pkg
    }

    fun setTrackersQuery(query: String) {
        _trackersQuery.value = query
    }

    fun setTrackersFilterMode(mode: Int) {
        _trackersFilterMode.value = mode
    }

    fun setShizukuQuery(query: String) {
        _shizukuQuery.value = query
    }

    fun setShizukuTier(tier: DeGoogleTier?) {
        _shizukuTier.value = tier
    }

    fun setPendingShizukuAfterVpnGrant(pending: Boolean) {
        pendingShizukuAfterVpnGrant = pending
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val activateShizuku = pendingShizukuAfterVpnGrant
        pendingShizukuAfterVpnGrant = false
        if (granted) {
            val started = startVpnFirewall()
            if (activateShizuku && started) {
                notifyActivateWithShizukuState(vpnStarted = true)
            }
        } else {
            emitBanner("VPN permission denied or blocked by another Always-On VPN.")
        }
    }

    fun refreshAll(forceRebindShizuku: Boolean = false, rescanTrackers: Boolean = false) {
        shizuku.refreshStatus(forceRebind = forceRebindShizuku)
        viewModelScope.launch {
            _workProfileStatus.value = workProfile.getStatus()
            shizuku.refreshInstalledPackages()
            if (rescanTrackers) {
                scanTrackersInternal()
            }
        }
    }

    fun scanTrackers() {
        viewModelScope.launch {
            scanTrackersInternal()
        }
    }

    private suspend fun scanTrackersInternal() {
        if (!scanMutex.tryLock()) return
        try {
            _isScanningTrackers.value = true
            _privacyReports.value = runCatching {
                AppTrackerScanner.scanInstalledApps(app)
            }.getOrDefault(emptyList())
        } finally {
            _isScanningTrackers.value = false
            scanMutex.unlock()
        }
    }

    fun selectPreset(preset: DeGooglePreset) {
        _selectedPreset.value = preset
        prefs.edit().putString(KEY_SELECTED_PRESET, preset.name).apply()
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
            try {
                val ok = shizuku.setPackageEnabled(pkg.spec.packageName, enable = !pkg.isEnabled)
                if (!ok) {
                    emitBanner("Could not update ${pkg.spec.displayName}. Check Shizuku status.")
                } else {
                    scanTrackersInternal()
                }
            } finally {
                _busyPackage.value = null
                _isBusy.value = false
            }
        }
    }

    fun setPackageEnabledByName(packageName: String, appName: String, enable: Boolean) {
        if (shizukuStatus.value != ShizukuStatus.READY) {
            emitBanner("Start and authorize Shizuku first to manage $appName.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyPackage.value = packageName
            try {
                val ok = shizuku.setPackageEnabled(packageName, enable = enable)
                if (ok) {
                    emitBanner(if (enable) "Unfroze $appName." else "Temporarily froze $appName.")
                    scanTrackersInternal()
                } else {
                    emitBanner("Failed to update $appName via Shizuku.")
                }
            } finally {
                _busyPackage.value = null
                _isBusy.value = false
            }
        }
    }

    fun applySelectedPreset() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = shizuku.applyPreset(_selectedPreset.value)
                scanTrackersInternal()
                emitBanner("Froze $count Google package(s) using ${_selectedPreset.value.label}.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun restoreAllFrozenPackages() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = shizuku.restoreAllFrozen()
                scanTrackersInternal()
                emitBanner("Restored $count previously frozen Google package(s).")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun notifyActivateWithShizukuState(vpnStarted: Boolean) {
        when (shizukuStatus.value) {
            ShizukuStatus.READY -> applySelectedPreset()
            ShizukuStatus.BINDING -> emitBanner(
                if (vpnStarted) {
                    "Starting firewall; Shizuku is still connecting."
                } else {
                    "Shizuku is still connecting—try again in a moment."
                }
            )
            ShizukuStatus.PERMISSION_REQUIRED -> emitBanner(
                "Grant Shizuku permission in the Shizuku tab to also freeze Google apps."
            )
            ShizukuStatus.NOT_RUNNING -> emitBanner(
                "Start Shizuku via Wireless Debugging to also freeze Google packages."
            )
        }
    }

    fun notifyRestoreWithShizukuState() {
        if (shizukuStatus.value == ShizukuStatus.READY) {
            restoreAllFrozenPackages()
        } else {
            val hasFrozen = installedPackages.value.any { !it.isEnabled && it.frozenByUs }
            emitBanner(
                if (hasFrozen) {
                    "VPN stopped, but Shizuku is disconnected—frozen packages could not be restored."
                } else {
                    "Restored normal mode (Shizuku not connected, no packages changed)."
                }
            )
        }
    }

    fun startVpnFirewall(): Boolean {
        val pkgs = _firewalledPackages.value
        if (_vpnMode.value == VpnFirewallMode.APP_SINKHOLE && pkgs.isEmpty()) {
            emitBanner("Select at least one Google package in the Firewall tab.")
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
            emitBanner("Android Private DNS ($mode) is enabled and may bypass the local DNS blocker.")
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
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = workProfile.setGoogleAppsHidden(hide)
                _workProfileStatus.value = workProfile.getStatus()
                emitBanner(
                    if (hide) "Hid $count Google app(s) inside Work Profile."
                    else "Unhid $count Google app(s) inside Work Profile."
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setCrossProfileIsolation(isolated: Boolean) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = workProfile.setCrossProfileIsolation(isolated)
                _workProfileStatus.value = workProfile.getStatus()
                if (!ok) {
                    emitBanner("Could not update cross-profile restriction.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun openInWorkProfile() {
        if (!workProfile.openInWorkProfile()) {
            emitBanner("Could not launch Work Profile app. Open TempDeGoogle from your Work tab.")
        }
    }

    fun setWorkProfilePaused(pause: Boolean) {
        val userId = _workProfileStatus.value.workProfileUserId
        if (userId == null) {
            emitBanner("No secondary Work Profile found.")
            return
        }
        if (shizukuStatus.value != ShizukuStatus.READY) {
            emitBanner("Start and authorize Shizuku to pause/resume the Work Profile from here.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = shizuku.setWorkProfileRunning(userId, running = !pause)
                _workProfileStatus.value = workProfile.getStatus()
                emitBanner(
                    when {
                        ok && pause -> "Work Profile paused."
                        ok && !pause -> "Work Profile resumed."
                        else -> "Failed to update Work Profile state via Shizuku."
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun clearDeviceOwner() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val cleared = workProfile.clearDeviceOwner()
                _workProfileStatus.value = workProfile.getStatus()
                emitBanner(
                    if (cleared) {
                        "Device Owner cleared. You can now uninstall TempDeGoogle normally."
                    } else {
                        "TempDeGoogle is not Device Owner or could not clear Device Owner."
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun wipeWorkProfile() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val status = workProfile.getStatus()
                if (status.isRunningInsideWorkProfile) {
                    if (!workProfile.wipeWorkProfile()) {
                        emitBanner("Could not wipe Work Profile.")
                    }
                    return@launch
                }

                val userId = status.workProfileUserId
                if (shizukuStatus.value == ShizukuStatus.READY && userId != null) {
                    val ok = shizuku.removeWorkProfile(userId)
                    _workProfileStatus.value = workProfile.getStatus()
                    emitBanner(if (ok) "Work Profile removed from device." else "Failed to remove Work Profile via Shizuku.")
                } else if (!workProfile.openInWorkProfile()) {
                    emitBanner("Start Shizuku or open TempDeGoogle inside the Work Profile to remove it.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun createProvisionWorkProfileIntent(): Intent = workProfile.createProvisionIntent()

    fun showBanner(message: String) {
        emitBanner(message)
    }

    private fun emitBanner(message: String) {
        _bannerChannel.trySend(message)
    }

    fun cycleThemeMode() {
        val entries = ThemeMode.entries
        val next = entries[(_themeMode.value.ordinal + 1) % entries.size]
        _themeMode.value = next
        prefs.edit().putString(KEY_THEME_MODE, next.name).apply()
        emitBanner("Theme: ${next.label}")
    }

    private fun loadSelectedPreset(): DeGooglePreset {
        val raw = prefs.getString(KEY_SELECTED_PRESET, DeGooglePreset.BALANCED.name)
        return runCatching { DeGooglePreset.valueOf(raw ?: DeGooglePreset.BALANCED.name) }
            .getOrDefault(DeGooglePreset.BALANCED)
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
        private const val KEY_SELECTED_PRESET = "selected_preset"
    }
}
