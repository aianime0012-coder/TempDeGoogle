package com.tempdegoogle.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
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

    private val _vpnMode = MutableStateFlow(VpnFirewallMode.APP_SINKHOLE)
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
        refreshAll()
        scanTrackers()
    }

    fun refreshAll() {
        shizuku.refreshStatus()
        _workProfileStatus.value = workProfile.getStatus()
        viewModelScope.launch {
            shizuku.refreshInstalledPackages()
        }
    }

    fun scanTrackers() {
        if (_isScanningTrackers.value) return
        viewModelScope.launch {
            _isScanningTrackers.value = true
            _privacyReports.value = runCatching {
                AppTrackerScanner.scanInstalledApps(app)
            }.getOrDefault(emptyList())
            _isScanningTrackers.value = false
        }
    }

    fun selectPreset(preset: DeGooglePreset) {
        _selectedPreset.value = preset
    }

    fun selectVpnMode(mode: VpnFirewallMode) {
        _vpnMode.value = mode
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
            }
            _busyPackage.value = null
            _isBusy.value = false
        }
    }

    fun freezePackageByName(packageName: String, appName: String) {
        if (shizukuStatus.value != ShizukuStatus.READY) {
            _bannerMessage.value = "Start and authorize Shizuku first to freeze $appName."
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyPackage.value = packageName
            val ok = shizuku.setPackageEnabled(packageName, enable = false)
            if (ok) {
                _bannerMessage.value = "Temporarily froze $appName."
                scanTrackers()
            } else {
                _bannerMessage.value = "Failed to freeze $appName via Shizuku."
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
            _bannerMessage.value = "Froze $count Google package(s) using ${_selectedPreset.value.label}."
            _isBusy.value = false
        }
    }

    fun restoreAllFrozenPackages() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val count = shizuku.restoreAllFrozen()
            _bannerMessage.value = "Restored $count previously frozen Google package(s)."
            _isBusy.value = false
        }
    }

    fun notifyActivateWithShizukuState(vpnStarted: Boolean) {
        when (shizukuStatus.value) {
            ShizukuStatus.READY -> applySelectedPreset()
            ShizukuStatus.BINDING -> _bannerMessage.value = if (vpnStarted) {
                "Firewall started; Shizuku is still connecting."
            } else {
                "Shizuku is still connecting—try again in a moment."
            }
            ShizukuStatus.PERMISSION_REQUIRED -> _bannerMessage.value =
                "Firewall active, but Shizuku needs permission in the Shizuku tab to freeze apps."
            ShizukuStatus.NOT_RUNNING -> _bannerMessage.value =
                "Firewall active. Start Shizuku via Wireless Debugging to also freeze Google packages."
        }
    }

    fun notifyRestoreWithShizukuState() {
        if (shizukuStatus.value == ShizukuStatus.READY) {
            restoreAllFrozenPackages()
        } else {
            _bannerMessage.value = "Firewall stopped. Shizuku is not connected, so no packages were changed."
        }
    }

    fun startVpnFirewall() {
        val pkgs = _firewalledPackages.value
        if (_vpnMode.value == VpnFirewallMode.APP_SINKHOLE && pkgs.isEmpty()) {
            _bannerMessage.value = "Select at least one Google package in Firewall settings."
            return
        }
        val intent = Intent(app, DeGoogleVpnService::class.java).apply {
            action = DeGoogleVpnService.ACTION_START
            putExtra(DeGoogleVpnService.EXTRA_MODE, _vpnMode.value.name)
            putStringArrayListExtra(DeGoogleVpnService.EXTRA_PACKAGES, ArrayList(pkgs))
        }
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopVpnFirewall() {
        app.stopService(Intent(app, DeGoogleVpnService::class.java))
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
            _bannerMessage.value = "Could not update cross-profile restriction (requires Work Profile)."
        }
    }

    fun wipeWorkProfile() {
        val ok = workProfile.wipeWorkProfile()
        if (!ok) {
            _bannerMessage.value = "Open TempDeGoogle inside the Work Profile to wipe it."
        }
    }

    fun createProvisionWorkProfileIntent(): Intent = workProfile.createProvisionIntent()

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

    private fun loadFirewalledPackages(): Set<String> {
        return prefs.getStringSet(KEY_FIREWALLED_PACKAGES, null)?.toSet()
            ?: DeGoogleVpnService.DEFAULT_FIREWALLED_PACKAGES
    }

    companion object {
        private const val KEY_FIREWALLED_PACKAGES = "firewalled_packages"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
