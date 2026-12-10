package com.tempdegoogle.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import com.tempdegoogle.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicBoolean

data class InstalledGooglePackage(
    val spec: GooglePackageSpec,
    val isEnabled: Boolean,
    val frozenByUs: Boolean
)

enum class ShizukuStatus {
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    BINDING,
    READY
}

/**
 * Manages temporary, reversible freezing of Google packages via Shizuku's ADB shell service.
 * Tracks every package frozen by TempDeGoogle so "Restore All" cleanly reverts only our changes.
 */
class ShizukuPackageManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("temp_degoogle_shizuku", Context.MODE_PRIVATE)
    private val prefsMutex = Mutex()
    private val isBinding = AtomicBoolean(false)

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val _packages = MutableStateFlow<List<InstalledGooglePackage>>(emptyList())
    val packages: StateFlow<List<InstalledGooglePackage>> = _packages.asStateFlow()

    private val _lastLog = MutableStateFlow("")
    val lastLog: StateFlow<String> = _lastLog.asStateFlow()

    @Volatile
    private var shellService: IShellUserService? = null

    private val currentUserId: Int
        get() = Process.myUid() / 100000

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShellUserService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("shell_service")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            shellService = IShellUserService.Stub.asInterface(binder)
            isBinding.set(false)
            _status.value = ShizukuStatus.READY
            _lastLog.value = "Shizuku shell service connected."
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            isBinding.set(false)
            refreshStatus()
        }

        override fun onBindingDied(name: ComponentName?) {
            shellService = null
            isBinding.set(false)
            _lastLog.value = "Shizuku shell service died; reconnecting..."
            refreshStatus()
        }

        override fun onNullBinding(name: ComponentName?) {
            shellService = null
            isBinding.set(false)
            _status.value = ShizukuStatus.NOT_RUNNING
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refreshStatus() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        isBinding.set(false)
        _status.value = ShizukuStatus.NOT_RUNNING
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            refreshStatus()
        } else {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
        }
    }

    private var listenersRegistered = false

    fun registerListeners() {
        if (listenersRegistered) return
        listenersRegistered = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshStatus()
    }

    fun refreshStatus(forceRebind: Boolean = false) {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            shellService = null
            isBinding.set(false)
            _status.value = ShizukuStatus.NOT_RUNNING
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        if (!granted) {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
            return
        }

        if (shellService != null) {
            _status.value = ShizukuStatus.READY
            return
        }

        if (forceRebind) {
            isBinding.set(false)
        }
        _status.value = ShizukuStatus.BINDING
        if (isBinding.compareAndSet(false, true)) {
            runCatching { Shizuku.bindUserService(userServiceArgs, serviceConnection) }
                .onFailure {
                    isBinding.set(false)
                    _lastLog.value = "Bind failed: ${it.message}"
                }
        }
    }

    fun requestPermission(requestCode: Int = 1001) {
        runCatching {
            if (Shizuku.pingBinder()) {
                Shizuku.requestPermission(requestCode)
            }
        }
    }

    suspend fun refreshInstalledPackages() = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val frozenSet = getFrozenByUsSet()
        val found = GooglePackageCatalog.packages.mapNotNull { spec ->
            try {
                val info = pm.getApplicationInfo(spec.packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
                InstalledGooglePackage(
                    spec = spec,
                    isEnabled = info.enabled,
                    frozenByUs = spec.packageName in frozenSet
                )
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        _packages.value = found
    }

    suspend fun setPackageEnabled(
        packageName: String,
        enable: Boolean,
        refreshAfter: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
            _lastLog.value = "Rejected invalid package name: $packageName"
            return@withContext false
        }
        val service = shellService ?: run {
            _lastLog.value = "Shizuku shell service is still binding."
            refreshStatus()
            return@withContext false
        }
        val action = if (enable) "pm enable" else "pm disable-user"
        val result = runCatching { service.setPackageEnabled(packageName, currentUserId, enable) }.getOrElse {
            shellService = null
            refreshStatus()
            "EXIT=-1\n${it.message}"
        }
        val success = result.startsWith("EXIT=0")
        if (success) {
            updateFrozenSet(packageName, frozen = !enable)
        }
        _lastLog.value = "$action --user $currentUserId $packageName -> ${result.lineSequence().drop(1).firstOrNull().orEmpty()}"
        if (refreshAfter) {
            refreshInstalledPackages()
        }
        success
    }

    suspend fun applyPreset(preset: DeGooglePreset): Int = withContext(Dispatchers.IO) {
        if (_packages.value.isEmpty()) {
            refreshInstalledPackages()
        }
        val targets = GooglePackageCatalog.packagesForPreset(preset).map { it.packageName }.toSet()
        var count = 0
        for (pkg in _packages.value) {
            if (pkg.spec.packageName in targets && pkg.isEnabled) {
                if (setPackageEnabled(pkg.spec.packageName, enable = false, refreshAfter = false)) {
                    count++
                }
            }
        }
        refreshInstalledPackages()
        count
    }

    suspend fun restoreAllFrozen(): Int = withContext(Dispatchers.IO) {
        val frozenSet = getFrozenByUsSet().toList()
        var count = 0
        for (pkgName in frozenSet) {
            if (setPackageEnabled(pkgName, enable = true, refreshAfter = false)) {
                count++
            }
        }
        refreshInstalledPackages()
        count
    }

    suspend fun setWorkProfileRunning(userId: Int, running: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (userId <= 0) return@withContext false
        val service = shellService ?: run {
            _lastLog.value = "Shizuku shell service is not ready."
            refreshStatus()
            return@withContext false
        }
        val result = runCatching { service.setWorkProfileRunning(userId, running) }.getOrElse {
            shellService = null
            refreshStatus()
            "EXIT=-1\n${it.message}"
        }
        val success = result.startsWith("EXIT=0")
        val action = if (running) "am start-user $userId" else "am stop-user -f $userId"
        _lastLog.value = "$action -> ${result.lineSequence().drop(1).firstOrNull().orEmpty()}"
        success
    }

    suspend fun removeWorkProfile(userId: Int): Boolean = withContext(Dispatchers.IO) {
        if (userId <= 0) return@withContext false
        val service = shellService ?: run {
            _lastLog.value = "Shizuku shell service is not ready."
            refreshStatus()
            return@withContext false
        }
        val result = runCatching { service.removeWorkProfile(userId) }.getOrElse {
            shellService = null
            refreshStatus()
            "EXIT=-1\n${it.message}"
        }
        val success = result.startsWith("EXIT=0")
        _lastLog.value = "pm remove-user --wait $userId -> ${result.lineSequence().drop(1).firstOrNull().orEmpty()}"
        success
    }

    private fun getFrozenByUsSet(): Set<String> =
        prefs.getStringSet(KEY_FROZEN_PACKAGES, emptySet())?.toSet() ?: emptySet()

    private suspend fun updateFrozenSet(packageName: String, frozen: Boolean) {
        prefsMutex.withLock {
            val updated = getFrozenByUsSet().toMutableSet()
            if (frozen) updated.add(packageName) else updated.remove(packageName)
            prefs.edit().putStringSet(KEY_FROZEN_PACKAGES, updated).commit()
        }
    }

    companion object {
        private const val KEY_FROZEN_PACKAGES = "frozen_packages"
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9_.]+$")
    }
}
