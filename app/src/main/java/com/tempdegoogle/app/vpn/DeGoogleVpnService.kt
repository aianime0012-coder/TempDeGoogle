package com.tempdegoogle.app.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.tempdegoogle.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

enum class VpnFirewallMode(val displayName: String) {
    APP_SINKHOLE("App Firewall"),
    DNS_TELEMETRY_SINKHOLE("DNS Telemetry Blocker")
}

data class VpnFirewallState(
    val isRunning: Boolean = false,
    val mode: VpnFirewallMode = VpnFirewallMode.APP_SINKHOLE,
    val blockedPackets: Long = 0L,
    val blockedDnsQueries: Long = 0L,
    val lastBlockedTarget: String = ""
)

/**
 * Local no-root VPN firewall:
 * - APP_SINKHOLE: routes only selected Google packages (IPv4 + IPv6) into TUN and drops their packets.
 * - DNS_TELEMETRY_SINKHOLE: routes virtual DNS (10.0.0.2/32) for all apps, replies NXDOMAIN for Google
 *   telemetry/ads domains, and forwards other DNS queries concurrently to Quad9 (9.9.9.9).
 */
class DeGoogleVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var workerJob: Job? = null
    private val dnsSemaphore = Semaphore(16)
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopFirewall()
            return START_NOT_STICKY
        }

        val modeName = intent?.getStringExtra(EXTRA_MODE) ?: VpnFirewallMode.APP_SINKHOLE.name
        val mode = runCatching { VpnFirewallMode.valueOf(modeName) }.getOrDefault(VpnFirewallMode.APP_SINKHOLE)
        val blockedPackages = intent?.getStringArrayListExtra(EXTRA_PACKAGES)?.toSet() ?: DEFAULT_FIREWALLED_PACKAGES

        startForegroundNotification(mode)
        startTunnel(mode, blockedPackages)
        return START_REDELIVER_INTENT
    }

    private fun startTunnel(mode: VpnFirewallMode, blockedPackages: Set<String>) {
        workerJob?.cancel()
        runCatching { tunInterface?.close() }

        val builder = Builder()
            .setSession("TempDeGoogle Firewall")
            .setMtu(1500)
            .addAddress("10.0.0.1", 32)

        when (mode) {
            VpnFirewallMode.APP_SINKHOLE -> {
                builder.addRoute("0.0.0.0", 0)
                // Also capture IPv6 so dual-stack Google apps cannot leak over IPv6
                builder.addAddress("fd00::1", 128)
                builder.addRoute("::", 0)

                var addedAny = false
                for (pkg in blockedPackages) {
                    if (isPackageInstalled(pkg)) {
                        runCatching {
                            builder.addAllowedApplication(pkg)
                            addedAny = true
                        }
                    }
                }
                if (!addedAny) {
                    stopFirewall()
                    return
                }
            }

            VpnFirewallMode.DNS_TELEMETRY_SINKHOLE -> {
                builder.addDnsServer("10.0.0.2")
                builder.addRoute("10.0.0.2", 32)
                runCatching { builder.addDisallowedApplication(packageName) }
            }
        }

        val pfd = builder.establish() ?: run {
            stopFirewall()
            return
        }
        tunInterface = pfd
        _state.value = VpnFirewallState(isRunning = true, mode = mode)

        workerJob = scope.launch {
            if (mode == VpnFirewallMode.APP_SINKHOLE) {
                runAppSinkholeLoop(pfd)
            } else {
                runDnsSinkholeLoop(pfd)
            }
        }
    }

    private fun runAppSinkholeLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32767)
        var pendingCount = 0L
        var lastEmitMs = System.currentTimeMillis()

        while (scope.isActive) {
            val read = runCatching { input.read(buffer) }.getOrElse { -1 }
            if (read < 0) break
            if (read > 0) {
                pendingCount++
                val now = System.currentTimeMillis()
                if (pendingCount >= 10 || now - lastEmitMs >= 300L) {
                    val delta = pendingCount
                    pendingCount = 0L
                    lastEmitMs = now
                    _state.update { cur ->
                        cur.copy(
                            blockedPackets = cur.blockedPackets + delta,
                            lastBlockedTarget = "Google app packet ($read B)"
                        )
                    }
                }
            }
        }
        if (pendingCount > 0) {
            _state.update { cur -> cur.copy(blockedPackets = cur.blockedPackets + pendingCount) }
        }
    }

    private fun runDnsSinkholeLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32767)
        val upstreamAddress = InetAddress.getByName(UPSTREAM_DNS)

        while (scope.isActive) {
            val read = runCatching { input.read(buffer) }.getOrElse { -1 }
            if (read < 0) break
            if (read == 0) continue

            val parsed = DnsPacketParser.parseIpv4UdpDns(buffer, read) ?: continue
            if (GoogleBlocklist.isBlockedDomain(parsed.queryDomain)) {
                val nxResponse = DnsPacketParser.buildNxDomainResponse(parsed)
                synchronized(writeLock) { runCatching { output.write(nxResponse) } }
                _state.update { cur ->
                    cur.copy(
                        blockedDnsQueries = cur.blockedDnsQueries + 1,
                        lastBlockedTarget = parsed.queryDomain
                    )
                }
            } else {
                scope.launch {
                    dnsSemaphore.withPermit {
                        val upstreamResp = forwardDnsQuery(parsed.dnsPayload, upstreamAddress)
                        if (upstreamResp != null) {
                            val replyPacket = DnsPacketParser.buildUpstreamDnsResponse(parsed, upstreamResp)
                            synchronized(writeLock) { runCatching { output.write(replyPacket) } }
                        }
                    }
                }
            }
        }
    }

    private fun forwardDnsQuery(dnsPayload: ByteArray, upstreamAddress: InetAddress): ByteArray? {
        return runCatching {
            DatagramSocket().use { socket ->
                if (!protect(socket)) return null
                socket.soTimeout = 2500
                socket.send(DatagramPacket(dnsPayload, dnsPayload.size, upstreamAddress, 53))
                val respBuf = ByteArray(4096)
                val respPacket = DatagramPacket(respBuf, respBuf.size)
                socket.receive(respPacket)
                respBuf.copyOf(respPacket.length)
            }
        }.getOrNull()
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

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun stopFirewall() {
        workerJob?.cancel()
        runCatching { tunInterface?.close() }
        tunInterface = null
        _state.update { it.copy(isRunning = false) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        workerJob?.cancel()
        runCatching { tunInterface?.close() }
        scope.cancel()
        _state.update { it.copy(isRunning = false) }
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

        val DEFAULT_FIREWALLED_PACKAGES = setOf(
            "com.google.android.gms",
            "com.android.vending",
            "com.google.android.gsf",
            "com.google.android.googlequicksearchbox",
            "com.android.chrome",
            "com.google.android.youtube",
            "com.google.android.gms.location.history",
            "com.google.android.adservices.api",
            "com.google.android.feedback"
        )

        private val _state = MutableStateFlow(VpnFirewallState())
        val state: StateFlow<VpnFirewallState> = _state.asStateFlow()
    }
}
