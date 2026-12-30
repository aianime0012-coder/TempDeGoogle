package com.tempdegoogle.app.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.tempdegoogle.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

enum class VpnFirewallMode(val displayName: String) {
    APP_SINKHOLE("App Firewall"),
    DNS_TELEMETRY_SINKHOLE("DNS Telemetry Blocker")
}

data class VpnFirewallState(
    val isRunning: Boolean = false,
    val mode: VpnFirewallMode = VpnFirewallMode.APP_SINKHOLE,
    val activePackages: Set<String> = emptySet(),
    val blockedPackets: Long = 0L,
    val blockedDnsQueries: Long = 0L,
    val lastBlockedTarget: String = "",
    val errorMessage: String? = null
)

/**
 * Tracks active VPN tunnel sessions so an asynchronous stop/onDestroy from an older
 * session cannot reset state belonging to a newer tunnel.
 */
internal class VpnSessionTracker {
    private val nextId = AtomicLong(1L)

    @Volatile
    var currentSessionId: Long = 0L
        private set

    fun startNewSession(): Long {
        val id = nextId.getAndIncrement()
        currentSessionId = id
        return id
    }

    fun isCurrent(sessionId: Long): Boolean = sessionId != 0L && currentSessionId == sessionId

    fun endSessionIfCurrent(sessionId: Long): Boolean {
        if (sessionId == 0L || currentSessionId != sessionId) return false
        currentSessionId = 0L
        return true
    }
}

/**
 * Local no-root VPN firewall:
 * - APP_SINKHOLE: routes only selected Google packages (IPv4 + IPv6) into TUN and drops their packets.
 * - DNS_TELEMETRY_SINKHOLE: routes virtual DNS (10.0.0.2/32 and fd00::2/128) for all apps, replies
 *   NXDOMAIN for Google telemetry/ads domains, and forwards other DNS queries concurrently to Quad9.
 */
class DeGoogleVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tunnelLock = Any()
    private var tunInterface: ParcelFileDescriptor? = null
    private var workerJob: Job? = null
    private var currentSessionId: Long = 0L
    private var lastStartId: Int = 0
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            stopFirewall()
            return START_NOT_STICKY
        }

        val modeName = intent?.getStringExtra(EXTRA_MODE) ?: VpnFirewallMode.APP_SINKHOLE.name
        val mode = runCatching { VpnFirewallMode.valueOf(modeName) }.getOrDefault(VpnFirewallMode.APP_SINKHOLE)
        val blockedPackages = intent?.getStringArrayListExtra(EXTRA_PACKAGES)?.toSet() ?: DEFAULT_FIREWALLED_PACKAGES

        startForegroundNotification(mode)
        val started = startTunnel(mode, blockedPackages)
        return if (started) START_REDELIVER_INTENT else START_NOT_STICKY
    }

    override fun onRevoke() {
        stopFirewall(errorMessage = "VPN disconnected by system or another VPN app.")
        super.onRevoke()
    }

    private fun startTunnel(mode: VpnFirewallMode, blockedPackages: Set<String>): Boolean {
        synchronized(tunnelLock) {
            workerJob?.cancel()
            workerJob = null
            closeTunLocked()

            val builder = Builder()
                .setSession("TempDeGoogle Firewall")
                .setMtu(1500)
                .addAddress("10.0.0.1", 32)

            val actuallyAddedPackages = LinkedHashSet<String>()
            when (mode) {
                VpnFirewallMode.APP_SINKHOLE -> {
                    builder.addRoute("0.0.0.0", 0)
                    runCatching {
                        builder.addAddress("fd00::1", 128)
                        builder.addRoute("::", 0)
                    }

                    for (pkg in blockedPackages) {
                        if (isPackageInstalled(pkg)) {
                            val ok = runCatching { builder.addAllowedApplication(pkg) }.isSuccess
                            if (ok) actuallyAddedPackages.add(pkg)
                        }
                    }
                    if (actuallyAddedPackages.isEmpty()) {
                        failStartLocked(
                            errorMessage = "None of the selected Google packages are installed on this device."
                        )
                        return false
                    }
                }

                VpnFirewallMode.DNS_TELEMETRY_SINKHOLE -> {
                    builder.addDnsServer("10.0.0.2")
                    builder.addRoute("10.0.0.2", 32)
                    runCatching {
                        builder.addAddress("fd00::1", 128)
                        builder.addDnsServer("fd00::2")
                        builder.addRoute("fd00::2", 128)
                    }
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }

            val pfd = runCatching { builder.establish() }.getOrElse { err ->
                failStartLocked(
                    errorMessage = "Failed to establish VPN tunnel: ${err.message ?: "Permission revoked"}"
                )
                return false
            }
            if (pfd == null) {
                failStartLocked(
                    errorMessage = "Could not start VPN. Check if another VPN or Always-On VPN is active."
                )
                return false
            }

            tunInterface = pfd
            val sessionId = sessionTracker.startNewSession()
            currentSessionId = sessionId
            _state.value = VpnFirewallState(
                isRunning = true,
                mode = mode,
                activePackages = actuallyAddedPackages,
                errorMessage = null
            )

            workerJob = scope.launch {
                if (mode == VpnFirewallMode.APP_SINKHOLE) {
                    runAppSinkholeLoop(pfd, sessionId)
                } else {
                    runDnsSinkholeLoop(pfd, sessionId)
                }
            }
            return true
        }
    }

    private suspend fun runAppSinkholeLoop(pfd: ParcelFileDescriptor, sessionId: Long) {
        val input = FileInputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32767)
        val pollFds = arrayOf(StructPollfd().apply {
            fd = pfd.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        })
        var pendingCount = 0L
        var lastEmitMs = System.currentTimeMillis()

        while (currentCoroutineContext().isActive && sessionTracker.isCurrent(sessionId)) {
            val ready = runCatching { Os.poll(pollFds, 250) }.getOrElse { -1 }
            if (ready < 0) break
            if (ready == 0) continue
            val read = runCatching { input.read(buffer) }.getOrElse { -1 }
            if (read < 0) break
            if (read > 0) {
                pendingCount++
                val now = System.currentTimeMillis()
                if (pendingCount >= 10 || now - lastEmitMs >= 300L) {
                    val delta = pendingCount
                    pendingCount = 0L
                    lastEmitMs = now
                    if (sessionTracker.isCurrent(sessionId)) {
                        _state.update { cur ->
                            cur.copy(
                                blockedPackets = cur.blockedPackets + delta,
                                lastBlockedTarget = "Google app packet ($read B)"
                            )
                        }
                    }
                }
            }
        }
        if (pendingCount > 0 && sessionTracker.isCurrent(sessionId)) {
            _state.update { cur -> cur.copy(blockedPackets = cur.blockedPackets + pendingCount) }
        }
    }

    private suspend fun runDnsSinkholeLoop(pfd: ParcelFileDescriptor, sessionId: Long) = coroutineScope {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32767)
        val dnsSemaphore = Semaphore(16)
        val upstreamIpv4 = runCatching { InetAddress.getByName(UPSTREAM_DNS) }.getOrNull()
        val upstreamIpv6 = runCatching { InetAddress.getByName(UPSTREAM_DNS_V6) }.getOrNull()

        val pollFds = arrayOf(StructPollfd().apply {
            fd = pfd.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        })

        while (isActive && sessionTracker.isCurrent(sessionId)) {
            val ready = runCatching { Os.poll(pollFds, 250) }.getOrElse { -1 }
            if (ready < 0) break
            if (ready == 0) continue
            val read = runCatching { input.read(buffer) }.getOrElse { -1 }
            if (read < 0) break
            if (read == 0) continue

            val parsed = DnsPacketParser.parseUdpDns(buffer, read) ?: continue
            if (GoogleBlocklist.isBlockedDomain(parsed.queryDomain)) {
                val nxResponse = DnsPacketParser.buildNxDomainResponse(parsed)
                if (sessionTracker.isCurrent(sessionId)) {
                    synchronized(writeLock) { runCatching { output.write(nxResponse) } }
                    _state.update { cur ->
                        cur.copy(
                            blockedDnsQueries = cur.blockedDnsQueries + 1,
                            lastBlockedTarget = parsed.queryDomain
                        )
                    }
                }
            } else {
                launch {
                    dnsSemaphore.withPermit {
                        if (!isActive || !sessionTracker.isCurrent(sessionId)) return@withPermit
                        val upstreamResp = forwardDnsQueryWithFallback(
                            dnsPayload = parsed.dnsPayload,
                            expectedTransactionId = parsed.transactionId,
                            primary = upstreamIpv4,
                            fallback = upstreamIpv6
                        )
                        if (upstreamResp != null && isActive && sessionTracker.isCurrent(sessionId)) {
                            val replyPacket = if (upstreamResp.size > MAX_DNS_PAYLOAD_FOR_TUN) {
                                DnsPacketParser.buildTruncatedResponse(parsed)
                            } else {
                                DnsPacketParser.buildUpstreamDnsResponse(parsed, upstreamResp)
                            }
                            synchronized(writeLock) {
                                if (sessionTracker.isCurrent(sessionId)) {
                                    runCatching { output.write(replyPacket) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun forwardDnsQueryWithFallback(
        dnsPayload: ByteArray,
        expectedTransactionId: Int,
        primary: InetAddress?,
        fallback: InetAddress?
    ): ByteArray? {
        if (primary != null) {
            val resp = forwardDnsQuery(dnsPayload, primary, expectedTransactionId)
            if (resp != null) return resp
        }
        if (fallback != null) {
            return forwardDnsQuery(dnsPayload, fallback, expectedTransactionId)
        }
        return null
    }

    private suspend fun forwardDnsQuery(
        dnsPayload: ByteArray,
        upstreamAddress: InetAddress,
        expectedTransactionId: Int
    ): ByteArray? = suspendCancellableCoroutine { cont ->
        val socket = runCatching { DatagramSocket() }.getOrNull()
        if (socket == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        cont.invokeOnCancellation { runCatching { socket.close() } }

        val result = runCatching {
            socket.use { s ->
                if (!protect(s)) return@runCatching null
                val deadlineMs = System.currentTimeMillis() + 2500L
                s.send(DatagramPacket(dnsPayload, dnsPayload.size, upstreamAddress, 53))
                val respBuf = ByteArray(4096)
                while (true) {
                    val remaining = (deadlineMs - System.currentTimeMillis()).toInt()
                    if (remaining <= 0) return@runCatching null
                    s.soTimeout = remaining
                    val respPacket = DatagramPacket(respBuf, respBuf.size)
                    s.receive(respPacket)
                    if (DnsPacketParser.isMatchingDnsResponse(respBuf, respPacket.length, expectedTransactionId)) {
                        return@runCatching respBuf.copyOf(respPacket.length)
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }
        }.getOrNull()

        if (cont.isActive) {
            cont.resume(result)
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean =
        try {
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    private fun startForegroundNotification(mode: VpnFirewallMode) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TempDeGoogle Firewall",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val desc = if (mode == VpnFirewallMode.APP_SINKHOLE) {
            "Blocking network access for selected Google apps"
        } else {
            "Blocking Google telemetry & analytics DNS queries"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("TempDeGoogle Firewall Active")
            .setContentText(desc)
            .setContentIntent(launchIntent)
            .setOngoing(true)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun closeTunLocked() {
        val pfd = tunInterface
        tunInterface = null
        if (pfd != null) {
            runCatching { pfd.close() }
        }
    }

    private fun stopFirewall(errorMessage: String? = null) {
        synchronized(tunnelLock) {
            stopFirewallLocked(errorMessage)
        }
    }

    private fun failStartLocked(errorMessage: String) {
        _state.update {
            it.copy(
                isRunning = false,
                activePackages = emptySet(),
                errorMessage = errorMessage
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (lastStartId > 0) {
            stopSelfResult(lastStartId)
        } else {
            stopSelf()
        }
    }

    private fun stopFirewallLocked(errorMessage: String? = null) {
        val sessionId = currentSessionId
        currentSessionId = 0L
        workerJob?.cancel()
        workerJob = null
        closeTunLocked()
        if (sessionTracker.endSessionIfCurrent(sessionId)) {
            _state.update {
                it.copy(
                    isRunning = false,
                    activePackages = emptySet(),
                    errorMessage = errorMessage
                )
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (lastStartId > 0) {
            stopSelfResult(lastStartId)
        } else {
            stopSelf()
        }
    }

    override fun onDestroy() {
        synchronized(tunnelLock) {
            val sessionId = currentSessionId
            currentSessionId = 0L
            workerJob?.cancel()
            workerJob = null
            closeTunLocked()
            scope.cancel()
            if (sessionTracker.endSessionIfCurrent(sessionId)) {
                _state.update { it.copy(isRunning = false, activePackages = emptySet()) }
            }
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.tempdegoogle.app.vpn.START"
        const val ACTION_STOP = "com.tempdegoogle.app.vpn.STOP"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_PACKAGES = "extra_packages"

        private const val CHANNEL_ID = "tempdegoogle_vpn"
        private const val NOTIFICATION_ID = 4201
        private const val UPSTREAM_DNS = "9.9.9.9"
        private const val UPSTREAM_DNS_V6 = "2620:fe::fe"
        private const val MAX_DNS_PAYLOAD_FOR_TUN = 1452

        val DEFAULT_FIREWALLED_PACKAGES = setOf(
            "com.google.android.googlequicksearchbox",
            "com.android.chrome",
            "com.google.android.youtube",
            "com.google.android.gms.location.history",
            "com.google.android.adservices.api",
            "com.google.android.feedback",
            "com.google.mainline.telemetry",
            "com.google.android.partnersetup",
            "com.google.android.apps.turbo",
            "com.google.android.as"
        )

        private val sessionTracker = VpnSessionTracker()
        private val _state = MutableStateFlow(VpnFirewallState())
        val state: StateFlow<VpnFirewallState> = _state.asStateFlow()

        fun clearError() {
            _state.update { it.copy(errorMessage = null) }
        }
    }
}
