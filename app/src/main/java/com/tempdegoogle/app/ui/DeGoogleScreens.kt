package com.tempdegoogle.app.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tempdegoogle.app.BuildConfig
import com.tempdegoogle.app.R
import com.tempdegoogle.app.privacy.AppPrivacyReport
import com.tempdegoogle.app.privacy.RiskLevel
import com.tempdegoogle.app.shizuku.DeGooglePreset
import com.tempdegoogle.app.shizuku.DeGoogleTier
import com.tempdegoogle.app.shizuku.GooglePackageCatalog
import com.tempdegoogle.app.shizuku.InstalledGooglePackage
import com.tempdegoogle.app.shizuku.ShizukuStatus
import com.tempdegoogle.app.vpn.VpnFirewallMode
import com.tempdegoogle.app.vpn.VpnFirewallState
import com.tempdegoogle.app.workprofile.WorkProfileStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempDeGoogleAppScreen(
    viewModel: DeGoogleViewModel,
    onRequestVpnAndStart: (Boolean) -> Boolean,
    onLaunchWorkProfileProvisioning: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val packages by viewModel.installedPackages.collectAsStateWithLifecycle()
    val shizukuLog by viewModel.shizukuLog.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val selectedPreset by viewModel.selectedPreset.collectAsStateWithLifecycle()
    val vpnMode by viewModel.vpnMode.collectAsStateWithLifecycle()
    val firewalledPackages by viewModel.firewalledPackages.collectAsStateWithLifecycle()
    val workProfileStatus by viewModel.workProfileStatus.collectAsStateWithLifecycle()
    val privacyReports by viewModel.privacyReports.collectAsStateWithLifecycle()
    val isScanningTrackers by viewModel.isScanningTrackers.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val busyPackage by viewModel.busyPackage.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val trackersQuery by viewModel.trackersQuery.collectAsStateWithLifecycle()
    val trackersFilterMode by viewModel.trackersFilterMode.collectAsStateWithLifecycle()
    val shizukuQuery by viewModel.shizukuQuery.collectAsStateWithLifecycle()
    val shizukuTier by viewModel.shizukuTier.collectAsStateWithLifecycle()
    val expandedTrackerPkg by viewModel.expandedTrackerPkg.collectAsStateWithLifecycle()

    var showStrictConfirm by remember { mutableStateOf(false) }
    var strictConfirmAlsoStartsVpn by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var showClearDeviceOwnerConfirm by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.bannerEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (showStrictConfirm) {
        AlertDialog(
            onDismissRequest = {
                showStrictConfirm = false
                strictConfirmAlsoStartsVpn = false
            },
            icon = { Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
            title = { Text("Freeze Core Google Services?") },
            text = {
                Text(
                    "Strict mode freezes Google Play Services, Play Store, and GSF. " +
                        "This is the closest to GrapheneOS, but push notifications, location, and banking/Play Integrity apps may pause until you tap Restore All."
                )
            },
            confirmButton = {
                Button(onClick = {
                    val startVpn = strictConfirmAlsoStartsVpn
                    showStrictConfirm = false
                    strictConfirmAlsoStartsVpn = false
                    if (startVpn && !vpnState.isRunning) {
                        if (onRequestVpnAndStart(true)) {
                            viewModel.applySelectedPreset()
                        }
                    } else {
                        viewModel.applySelectedPreset()
                    }
                }) { Text("Freeze Anyway") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showStrictConfirm = false
                    strictConfirmAlsoStartsVpn = false
                }) { Text("Cancel") }
            }
        )
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            icon = { Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Wipe & Remove Work Profile?") },
            text = {
                Text("This permanently deletes all apps, files, and data inside the De-Googled Space Work Profile. Your personal profile is unaffected.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        showWipeConfirm = false
                        viewModel.wipeWorkProfile()
                    }
                ) { Text("Wipe Profile") }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearDeviceOwnerConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDeviceOwnerConfirm = false },
            icon = { Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
            title = { Text("Clear Device Owner Status?") },
            text = {
                Text(
                    "This revokes TempDeGoogle's Device Owner and Device Admin privileges on this user so you can uninstall the app normally without a factory reset."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        showClearDeviceOwnerConfirm = false
                        viewModel.clearDeviceOwner()
                    }
                ) { Text("Clear Device Owner") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDeviceOwnerConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("About TempDeGoogle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Version ${BuildConfig.VERSION_NAME} • MIT License\n" +
                            "Open-source, no-root reversible privacy sandbox. External links open in your browser with zero tracking.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            showAboutDialog = false
                            onOpenUrl("https://github.com/aianime0012-coder/TempDeGoogle")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  GitHub (Source & Issues)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            showAboutDialog = false
                            onOpenUrl("https://buymeacoffee.com/aianimecoder")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LocalCafe, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Buy Me a Coffee", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("Close") }
            }
        )
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                    contentDescription = null,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Column {
                                Text(
                                    "TempDeGoogle",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "Reversible Privacy Sandbox",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showAboutDialog = true }) {
                            Icon(Icons.Default.Info, contentDescription = "About & Support")
                        }
                        IconButton(onClick = { viewModel.cycleThemeMode() }) {
                            Icon(
                                imageVector = when (themeMode) {
                                    ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                    ThemeMode.LIGHT -> Icons.Default.LightMode
                                    ThemeMode.DARK -> Icons.Default.DarkMode
                                },
                                contentDescription = "Theme: ${themeMode.label}"
                            )
                        }
                        IconButton(onClick = {
                            viewModel.refreshAll(rescanTrackers = (selectedTab == 0 || selectedTab == 1))
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                )
                if (isBusy || isScanningTrackers) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                    label = { Text("Mode", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.PrivacyTip, contentDescription = null) },
                    label = { Text("Trackers", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Apps, contentDescription = null) },
                    label = { Text("Shizuku", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Security, contentDescription = null) },
                    label = { Text("Firewall", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.WorkOutline, contentDescription = null) },
                    label = { Text("Profile", maxLines = 1) }
                )
            }
        }
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .imePadding()
            .padding(horizontal = 16.dp)

        when (selectedTab) {
            0 -> DashboardTab(
                modifier = modifier,
                shizukuStatus = shizukuStatus,
                packages = packages,
                vpnState = vpnState,
                workProfileStatus = workProfileStatus,
                privacyReports = privacyReports,
                selectedPreset = selectedPreset,
                isBusy = isBusy,
                onActivateDeGoogle = {
                    if (selectedPreset == DeGooglePreset.STRICT && shizukuStatus == ShizukuStatus.READY) {
                        strictConfirmAlsoStartsVpn = true
                        showStrictConfirm = true
                    } else {
                        val vpnStarted = if (!vpnState.isRunning) onRequestVpnAndStart(true) else true
                        viewModel.notifyActivateWithShizukuState(vpnStarted = vpnStarted)
                    }
                },
                onRestoreAll = {
                    if (vpnState.isRunning) viewModel.stopVpnFirewall()
                    viewModel.notifyRestoreWithShizukuState()
                },
                onNavigateTab = { selectedTab = it },
                onOpenUrl = onOpenUrl
            )

            1 -> TrackersTab(
                modifier = modifier,
                reports = privacyReports,
                isScanning = isScanningTrackers,
                shizukuReady = shizukuStatus == ShizukuStatus.READY,
                isBusy = isBusy,
                query = trackersQuery,
                filterMode = trackersFilterMode,
                expandedPkg = expandedTrackerPkg,
                onQueryChange = { viewModel.setTrackersQuery(it) },
                onFilterModeChange = { viewModel.setTrackersFilterMode(it) },
                onExpandedPkgChange = { viewModel.setExpandedTrackerPkg(it) },
                onRescan = { viewModel.scanTrackers() },
                onOpenAppSettings = onOpenAppSettings,
                onToggleFreezeApp = { pkg, name, currentlyEnabled ->
                    viewModel.setPackageEnabledByName(pkg, name, enable = !currentlyEnabled)
                }
            )

            2 -> ShizukuTab(
                modifier = modifier,
                shizukuStatus = shizukuStatus,
                packages = packages,
                selectedPreset = selectedPreset,
                log = shizukuLog,
                isBusy = isBusy,
                busyPackage = busyPackage,
                searchQuery = shizukuQuery,
                selectedTier = shizukuTier,
                onSearchQueryChange = { viewModel.setShizukuQuery(it) },
                onTierChange = { viewModel.setShizukuTier(it) },
                onRequestPermission = { viewModel.requestShizukuPermission() },
                onRetryStatus = { viewModel.refreshAll(forceRebindShizuku = true) },
                onSelectPreset = { viewModel.selectPreset(it) },
                onApplyPreset = {
                    if (selectedPreset == DeGooglePreset.STRICT) {
                        strictConfirmAlsoStartsVpn = false
                        showStrictConfirm = true
                    } else {
                        viewModel.applySelectedPreset()
                    }
                },
                onRestoreAll = { viewModel.restoreAllFrozenPackages() },
                onTogglePackage = { viewModel.togglePackage(it) }
            )

            3 -> FirewallTab(
                modifier = modifier,
                vpnState = vpnState,
                selectedMode = vpnMode,
                firewalledPackages = firewalledPackages,
                installedPackages = packages,
                onSelectMode = { viewModel.selectVpnMode(it) },
                onTogglePackage = { viewModel.toggleFirewalledPackage(it) },
                onStart = { onRequestVpnAndStart(false) },
                onStop = { viewModel.stopVpnFirewall() }
            )

            4 -> WorkProfileTab(
                modifier = modifier,
                status = workProfileStatus,
                shizukuReady = shizukuStatus == ShizukuStatus.READY,
                isBusy = isBusy,
                onProvision = onLaunchWorkProfileProvisioning,
                onOpenInWorkProfile = { viewModel.openInWorkProfile() },
                onTogglePauseWorkProfile = { pause -> viewModel.setWorkProfilePaused(pause) },
                onHideGoogle = { viewModel.hideGoogleAppsInWorkProfile(true) },
                onUnhideGoogle = { viewModel.hideGoogleAppsInWorkProfile(false) },
                onToggleIsolation = { viewModel.setCrossProfileIsolation(it) },
                onRequestWipe = {
                    if (workProfileStatus.isRunningInsideWorkProfile || shizukuStatus == ShizukuStatus.READY) {
                        showWipeConfirm = true
                    } else {
                        viewModel.openInWorkProfile()
                    }
                },
                onRequestClearDeviceOwner = { showClearDeviceOwnerConfirm = true }
            )
        }
    }
}

@Composable
private fun DashboardTab(
    modifier: Modifier,
    shizukuStatus: ShizukuStatus,
    packages: List<InstalledGooglePackage>,
    vpnState: VpnFirewallState,
    workProfileStatus: WorkProfileStatus,
    privacyReports: List<AppPrivacyReport>,
    selectedPreset: DeGooglePreset,
    isBusy: Boolean,
    onActivateDeGoogle: () -> Unit,
    onRestoreAll: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val frozenByUsCount = packages.count { !it.isEnabled && it.frozenByUs }
    val totalDisabledCount = packages.count { !it.isEnabled }
    val highRiskApps = privacyReports.count { it.riskLevel == RiskLevel.HIGH || it.riskLevel == RiskLevel.CRITICAL }
    val isFullActive = vpnState.isRunning && frozenByUsCount > 0
    val isPartialActive = vpnState.isRunning || frozenByUsCount > 0

    val heroColor by animateColorAsState(
        targetValue = when {
            isFullActive -> MaterialTheme.colorScheme.primaryContainer
            isPartialActive -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "heroColor"
    )

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = heroColor),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.04f), Color.Transparent)
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(
                                    Icons.Default.GppGood,
                                    contentDescription = null,
                                    tint = if (isPartialActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column {
                                    Text(
                                        text = when {
                                            isFullActive -> "De-Googled Mode"
                                            isPartialActive -> "Partial Protection"
                                            else -> "Standard Mode"
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Preset: ${selectedPreset.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            StatusPill(
                                text = when {
                                    isFullActive -> "PROTECTED"
                                    isPartialActive -> "PARTIAL"
                                    else -> "OFF"
                                },
                                color = when {
                                    isFullActive -> MaterialTheme.colorScheme.primary
                                    isPartialActive -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatTile(label = "Frozen", value = "$frozenByUsCount/${packages.size}", modifier = Modifier.weight(1f))
                            StatTile(
                                label = "Blocked",
                                value = "${vpnState.blockedPackets + vpnState.blockedDnsQueries}",
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(label = "High Risk", value = "$highRiskApps", modifier = Modifier.weight(1f))
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onActivateDeGoogle,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Activate Mode", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            OutlinedButton(
                                onClick = onRestoreAll,
                                enabled = !isBusy && isPartialActive,
                                modifier = Modifier.weight(1f)
                            ) { Text("Restore Normal", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }

        item {
            LayerCard(
                icon = Icons.Default.PrivacyTip,
                title = "App Tracker Inspector",
                subtitle = "${privacyReports.size} apps scanned • $highRiskApps high/critical data trackers",
                dotColor = if (highRiskApps > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                onClick = { onNavigateTab(1) }
            )
        }

        item {
            LayerCard(
                icon = Icons.Default.Apps,
                title = "Shizuku Package Freezer",
                subtitle = when (shizukuStatus) {
                    ShizukuStatus.READY -> if (totalDisabledCount > frozenByUsCount) {
                        "Connected • $frozenByUsCount frozen by app ($totalDisabledCount/${packages.size} disabled total)"
                    } else {
                        "Connected • $frozenByUsCount / ${packages.size} Google packages frozen"
                    }
                    ShizukuStatus.BINDING -> "Connecting to Shizuku shell service..."
                    ShizukuStatus.PERMISSION_REQUIRED -> "Shizuku running • Tap to grant permission"
                    ShizukuStatus.NOT_RUNNING -> "Not running • Start Shizuku via Wireless Debugging"
                },
                dotColor = when (shizukuStatus) {
                    ShizukuStatus.READY -> MaterialTheme.colorScheme.primary
                    ShizukuStatus.BINDING, ShizukuStatus.PERMISSION_REQUIRED -> MaterialTheme.colorScheme.tertiary
                    ShizukuStatus.NOT_RUNNING -> MaterialTheme.colorScheme.error
                },
                onClick = { onNavigateTab(2) }
            )
        }

        item {
            LayerCard(
                icon = Icons.Default.Security,
                title = "Local VPN Firewall",
                subtitle = if (vpnState.isRunning) {
                    "Active (${vpnState.mode.displayName}) • ${vpnState.blockedPackets} pkts / ${vpnState.blockedDnsQueries} DNS blocked"
                } else {
                    "Inactive • Tap to block Google app traffic or telemetry DNS"
                },
                dotColor = if (vpnState.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = { onNavigateTab(3) }
            )
        }

        item {
            LayerCard(
                icon = Icons.Default.WorkOutline,
                title = "Isolated Work Profile",
                subtitle = when {
                    workProfileStatus.isDeviceOwner ->
                        "Device Owner active • Tap to manage or clear for uninstall"
                    workProfileStatus.isRunningInsideWorkProfile ->
                        "Inside De-Googled Space • ${workProfileStatus.hiddenGoogleAppsCount} Google apps hidden"
                    workProfileStatus.hasSecondaryProfileOnDevice ->
                        "Work Profile detected • Open TempDeGoogle in your Work tab"
                    workProfileStatus.isProvisioningSupported ->
                        "Ready • Create a Google-free Work Profile"
                    else -> "Managed profiles not supported on this device"
                },
                dotColor = when {
                    workProfileStatus.isDeviceOwner -> MaterialTheme.colorScheme.tertiary
                    workProfileStatus.isRunningInsideWorkProfile -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.secondary
                },
                onClick = { onNavigateTab(4) }
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("About & Support", fontWeight = FontWeight.SemiBold)
                        Text(
                            "v${BuildConfig.VERSION_NAME} • MIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onOpenUrl("https://github.com/aianime0012-coder/TempDeGoogle") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" GitHub", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { onOpenUrl("https://buymeacoffee.com/aianimecoder") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.LocalCafe, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Buy Me a Coffee", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackersTab(
    modifier: Modifier,
    reports: List<AppPrivacyReport>,
    isScanning: Boolean,
    shizukuReady: Boolean,
    isBusy: Boolean,
    query: String,
    filterMode: Int,
    expandedPkg: String?,
    onQueryChange: (String) -> Unit,
    onFilterModeChange: (Int) -> Unit,
    onExpandedPkgChange: (String?) -> Unit,
    onRescan: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onToggleFreezeApp: (String, String, Boolean) -> Unit
) {

    val filtered = remember(reports, query, filterMode) {
        reports.filter { r ->
            val matchesFilter = when (filterMode) {
                1 -> !r.isSystemApp
                2 -> r.riskLevel == RiskLevel.HIGH || r.riskLevel == RiskLevel.CRITICAL
                else -> true
            }
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                r.appName.lowercase().contains(q) ||
                r.packageName.lowercase().contains(q) ||
                r.embeddedTrackers.any { it.lowercase().contains(q) } ||
                r.trackedData.any { it.category.lowercase().contains(q) }
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Who's Tracking What", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Inspects granted tracking permissions & embedded analytics/ad SDKs across installed apps.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onRescan, enabled = !isScanning) {
                            Text(if (isScanning) "Scanning" else "Rescan")
                        }
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = { Text("Search app, permission, or SDK (e.g. Location, Meta)") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { onQueryChange("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(selected = filterMode == 0, onClick = { onFilterModeChange(0) }, label = { Text("All (${reports.size})") })
                        FilterChip(
                            selected = filterMode == 1,
                            onClick = { onFilterModeChange(1) },
                            label = { Text("User Apps (${reports.count { !it.isSystemApp }})") }
                        )
                        FilterChip(
                            selected = filterMode == 2,
                            onClick = { onFilterModeChange(2) },
                            label = {
                                Text("High Risk (${reports.count { it.riskLevel == RiskLevel.HIGH || it.riskLevel == RiskLevel.CRITICAL }})")
                            }
                        )
                    }
                }
            }
        }

        if (isScanning && filtered.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Scanning installed apps for tracking permissions and embedded SDKs...",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No matching apps found.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(filtered, key = { it.packageName }) { report ->
            val isExpanded = expandedPkg == report.packageName
            val riskColor = when (report.riskLevel) {
                RiskLevel.CRITICAL -> MaterialTheme.colorScheme.error
                RiskLevel.HIGH -> MaterialTheme.colorScheme.tertiary
                RiskLevel.MODERATE -> MaterialTheme.colorScheme.secondary
                RiskLevel.LOW -> MaterialTheme.colorScheme.primary
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = if (isExpanded) "Expanded" else "Collapsed" }
                    .clickable { onExpandedPkgChange(if (isExpanded) null else report.packageName) }
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(report.appName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${report.trackedData.count { it.isGranted }} granted access • ${report.embeddedTrackers.size} SDK tracker(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(text = "${report.riskLevel.label.uppercase()} ${report.riskScore}", color = riskColor)
                            Icon(
                                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isExpanded) "Collapse details" else "Expand details",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                report.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (report.trackedData.isNotEmpty()) {
                                Text("Tracked Info & Permissions", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    report.trackedData.forEach { access ->
                                        StatusPill(
                                            text = if (access.isGranted) "${access.category} • Granted" else "${access.category} • Requested",
                                            color = if (access.isGranted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (report.embeddedTrackers.isNotEmpty()) {
                                Text("Embedded Tracker SDKs", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    report.embeddedTrackers.forEach { sdk ->
                                        StatusPill(text = sdk, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenAppSettings(report.packageName) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Revoke in Settings", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                Button(
                                    onClick = { onToggleFreezeApp(report.packageName, report.appName, report.isEnabled) },
                                    enabled = shizukuReady && !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (report.isEnabled) "Freeze App" else "Unfreeze",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (!shizukuReady) {
                                Text(
                                    "Start and authorize Shizuku to freeze or unfreeze apps directly.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShizukuTab(
    modifier: Modifier,
    shizukuStatus: ShizukuStatus,
    packages: List<InstalledGooglePackage>,
    selectedPreset: DeGooglePreset,
    log: String,
    isBusy: Boolean,
    busyPackage: String?,
    searchQuery: String,
    selectedTier: DeGoogleTier?,
    onSearchQueryChange: (String) -> Unit,
    onTierChange: (DeGoogleTier?) -> Unit,
    onRequestPermission: () -> Unit,
    onRetryStatus: () -> Unit,
    onSelectPreset: (DeGooglePreset) -> Unit,
    onApplyPreset: () -> Unit,
    onRestoreAll: () -> Unit,
    onTogglePackage: (InstalledGooglePackage) -> Unit
) {

    val filtered = remember(packages, searchQuery, selectedTier) {
        packages.filter { pkg ->
            val matchesTier = selectedTier == null || pkg.spec.tier == selectedTier
            val q = searchQuery.trim().lowercase()
            val matchesSearch = q.isEmpty() ||
                pkg.spec.displayName.lowercase().contains(q) ||
                pkg.spec.packageName.lowercase().contains(q)
            matchesTier && matchesSearch
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Shizuku Package Freezer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Temporarily freezes selected Google apps for your user without root. Tap Restore All anytime to bring everything back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    when (shizukuStatus) {
                        ShizukuStatus.PERMISSION_REQUIRED -> {
                            Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) {
                                Text("Grant Shizuku Permission")
                            }
                        }
                        ShizukuStatus.BINDING -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Connecting to Shizuku shell service...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                OutlinedButton(onClick = onRetryStatus) { Text("Retry") }
                            }
                        }
                        ShizukuStatus.NOT_RUNNING -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Start Shizuku via Wireless Debugging first.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                OutlinedButton(onClick = onRetryStatus) { Text("Retry") }
                            }
                        }
                        ShizukuStatus.READY -> Unit
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DeGooglePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = preset == selectedPreset,
                                onClick = { onSelectPreset(preset) },
                                label = { Text(preset.label) }
                            )
                        }
                    }

                    Text(selectedPreset.summary, style = MaterialTheme.typography.bodySmall)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onApplyPreset,
                            enabled = shizukuStatus == ShizukuStatus.READY && !isBusy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Freeze Preset") }
                        OutlinedButton(
                            onClick = onRestoreAll,
                            enabled = shizukuStatus == ShizukuStatus.READY && !isBusy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Restore All") }
                    }

                    if (log.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                log,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Filter Google packages...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(selected = selectedTier == null, onClick = { onTierChange(null) }, label = { Text("All") })
                    DeGoogleTier.entries.forEach { tier ->
                        FilterChip(
                            selected = selectedTier == tier,
                            onClick = { onTierChange(tier) },
                            label = { Text(tier.title) }
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No matching Google packages installed on this device.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(filtered, key = { it.spec.packageName }) { pkg ->
            val tierColor = when (pkg.spec.tier) {
                DeGoogleTier.TELEMETRY -> MaterialTheme.colorScheme.primary
                DeGoogleTier.USER_APPS -> MaterialTheme.colorScheme.secondary
                DeGoogleTier.CORE_SERVICES -> MaterialTheme.colorScheme.tertiary
            }
            val stateLabel = when {
                !pkg.isEnabled && pkg.frozenByUs -> "FROZEN BY APP"
                !pkg.isEnabled -> "DISABLED BY ROM"
                else -> "ACTIVE"
            }
            val stateColor = when {
                !pkg.isEnabled && pkg.frozenByUs -> MaterialTheme.colorScheme.primary
                !pkg.isEnabled -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(pkg.spec.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            StatusPill(text = stateLabel, color = stateColor)
                        }
                        Text(
                            pkg.spec.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusPill(text = pkg.spec.tier.title, color = tierColor)
                    }
                    Switch(
                        checked = !pkg.isEnabled,
                        enabled = shizukuStatus == ShizukuStatus.READY && !isBusy && busyPackage != pkg.spec.packageName,
                        onCheckedChange = { onTogglePackage(pkg) },
                        modifier = Modifier.semantics {
                            contentDescription = "Freeze ${pkg.spec.displayName}"
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirewallTab(
    modifier: Modifier,
    vpnState: VpnFirewallState,
    selectedMode: VpnFirewallMode,
    firewalledPackages: Set<String>,
    installedPackages: List<InstalledGooglePackage>,
    onSelectMode: (VpnFirewallMode) -> Unit,
    onTogglePackage: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val installedSet = remember(installedPackages) {
        installedPackages.map { it.spec.packageName }.toSet()
    }
    val modeChangedWhileRunning = vpnState.isRunning && vpnState.mode != selectedMode
    val packagesChangedWhileRunning = vpnState.isRunning &&
        vpnState.mode == VpnFirewallMode.APP_SINKHOLE &&
        vpnState.activePackages != firewalledPackages
    val needsRestart = modeChangedWhileRunning || packagesChangedWhileRunning

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Local VPN Firewall (No Root)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusPill(
                            text = if (vpnState.isRunning) "ACTIVE" else "INACTIVE",
                            color = if (vpnState.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        if (vpnState.isRunning) {
                            "Running ${vpnState.mode.displayName}. Tap Stop Firewall anytime to disconnect the local VPN."
                        } else {
                            "Blocks Google traffic locally on-device without root. Choose either per-app blocking or system-wide telemetry domain blocking:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedMode == VpnFirewallMode.APP_SINKHOLE,
                            onClick = { onSelectMode(VpnFirewallMode.APP_SINKHOLE) },
                            label = { Text("App Firewall") }
                        )
                        FilterChip(
                            selected = selectedMode == VpnFirewallMode.DNS_TELEMETRY_SINKHOLE,
                            onClick = { onSelectMode(VpnFirewallMode.DNS_TELEMETRY_SINKHOLE) },
                            label = { Text("DNS Telemetry Blocker") }
                        )
                    }
                    Text(
                        text = if (selectedMode == VpnFirewallMode.APP_SINKHOLE) {
                            "Drops all IPv4 & IPv6 network traffic for the Google apps selected below. Other apps bypass the VPN with zero slowdown."
                        } else {
                            "Blocks Google analytics, ads, and crash-reporting domains system-wide via local DNS, forwarding normal DNS to Quad9 (9.9.9.9)."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    val canStartOrRestart = (!vpnState.isRunning || needsRestart) &&
                        (selectedMode != VpnFirewallMode.APP_SINKHOLE || firewalledPackages.isNotEmpty())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStart,
                            enabled = canStartOrRestart,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (needsRestart) "Restart Firewall" else "Start Firewall",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onStop,
                            enabled = vpnState.isRunning,
                            modifier = Modifier.weight(1f)
                        ) { Text("Stop Firewall", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Live Firewall Counters", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatTile(label = "App Packets", value = "${vpnState.blockedPackets}", modifier = Modifier.weight(1f))
                        StatTile(label = "DNS Blocked", value = "${vpnState.blockedDnsQueries}", modifier = Modifier.weight(1f))
                    }
                    if (vpnState.lastBlockedTarget.isNotBlank()) {
                        Text(
                            "Last blocked: ${vpnState.lastBlockedTarget}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        if (selectedMode == VpnFirewallMode.APP_SINKHOLE) {
            if (firewalledPackages.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Select at least one installed Google package below before starting App Firewall.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            val coreGmsSelected = GooglePackageCatalog.packages.any {
                it.tier == DeGoogleTier.CORE_SERVICES && it.packageName in firewalledPackages
            }
            if (coreGmsSelected) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Core GMS (Play Services/Store/GSF) is selected. Blocking its network can break GPay, Play Store, and Google 2FA prompts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            item {
                Text(
                    "Firewalled Google Packages (${firewalledPackages.size} selected)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(GooglePackageCatalog.packages, key = { it.packageName }) { spec ->
                val isInstalled = spec.packageName in installedSet
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(spec.displayName, fontWeight = FontWeight.Medium)
                                if (!isInstalled) {
                                    StatusPill(text = "Not Installed", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(spec.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = spec.packageName in firewalledPackages,
                            onCheckedChange = { onTogglePackage(spec.packageName) },
                            modifier = Modifier.semantics {
                                contentDescription = "Firewall ${spec.displayName}"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkProfileTab(
    modifier: Modifier,
    status: WorkProfileStatus,
    shizukuReady: Boolean,
    isBusy: Boolean,
    onProvision: () -> Unit,
    onOpenInWorkProfile: () -> Unit,
    onTogglePauseWorkProfile: (Boolean) -> Unit,
    onHideGoogle: () -> Unit,
    onUnhideGoogle: () -> Unit,
    onToggleIsolation: (Boolean) -> Unit,
    onRequestWipe: () -> Unit,
    onRequestClearDeviceOwner: () -> Unit
) {
    val supportsIsolationRestriction = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Isolated De-Googled Work Profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Creates a separate Android Work Profile with no Google account, hides Google apps inside it, and blocks cross-profile data sharing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (status.isDeviceOwner) {
                        StatusPill(
                            text = "DEVICE OWNER ACTIVE",
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            "TempDeGoogle is currently set as Device Owner on this user, which blocks normal uninstallation in Android Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onRequestClearDeviceOwner,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Clear Device Owner (Allow Uninstall)", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }

                    if (!status.isRunningInsideWorkProfile) {
                        Button(
                            onClick = onProvision,
                            enabled = status.isProvisioningSupported &&
                                !status.hasSecondaryProfileOnDevice &&
                                !status.isDeviceOwner &&
                                !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Create De-Googled Work Profile") }

                        if (status.isDeviceOwner) {
                            Text(
                                "Clear Device Owner above before creating a separate Work Profile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (!status.isProvisioningSupported) {
                            Text(
                                "Managed Work Profiles are not supported on this device or ROM.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (status.hasSecondaryProfileOnDevice) {
                            StatusPill(
                                text = if (status.isWorkProfilePaused) "WORK PROFILE PAUSED" else "WORK PROFILE ACTIVE",
                                color = if (status.isWorkProfilePaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onTogglePauseWorkProfile(!status.isWorkProfilePaused) },
                                    enabled = shizukuReady && !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (status.isWorkProfilePaused) "Resume Profile" else "Pause Profile")
                                }
                                OutlinedButton(
                                    onClick = onOpenInWorkProfile,
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Open Profile")
                                }
                            }
                            Button(
                                onClick = onRequestWipe,
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (shizukuReady) "Wipe & Remove Work Profile" else "Open & Wipe Work Profile")
                            }
                            if (!shizukuReady) {
                                Text(
                                    "Tip: Enable Shizuku to pause, resume, or remove the Work Profile directly from here without opening it.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        StatusPill(
                            text = "INSIDE WORK PROFILE • ${status.hiddenGoogleAppsCount} GOOGLE APPS HIDDEN",
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onHideGoogle, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                                Text("Hide Google")
                            }
                            OutlinedButton(onClick = onUnhideGoogle, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                                Text("Unhide Apps")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Block cross-profile sharing", style = MaterialTheme.typography.bodyMedium)
                                if (!supportsIsolationRestriction) {
                                    Text(
                                        "Requires Android 9+",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = status.crossProfileIsolated,
                                enabled = !isBusy && supportsIsolationRestriction,
                                onCheckedChange = onToggleIsolation,
                                modifier = Modifier.semantics {
                                    contentDescription = "Block cross-profile sharing"
                                }
                            )
                        }
                        Button(
                            onClick = onRequestWipe,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Wipe & Remove Work Profile") }
                    }
                }
            }
        }
    }
}

@Composable
private fun LayerCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    dotColor: Color,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(dotColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = dotColor, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
