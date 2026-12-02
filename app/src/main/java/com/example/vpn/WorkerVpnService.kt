package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.net.InetAddress
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.StoredSettings
import com.example.data.VpnPrefsRepo
import com.example.data.VpnStateStore
import com.example.model.AmirProtocolType
import com.example.model.LogLevel
import com.example.model.PerAppMode
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import com.example.model.VpnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference

class WorkerVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        private const val EXTRA_MODE = "extra_mode"
        private const val CHANNEL_ID = "png_palang_vpn_channel"
        private const val NOTIFICATION_ID = 40446

        private val activeInstance = AtomicReference<WeakReference<WorkerVpnService>?>(null)

        /**
         * Protects an outbound socket when the VPN service is active so diagnostics
         * (real-delay probes, GeoIP, AMIR2 proxy scans) bypass the TUN and never loop.
         */
        fun protectSocket(socket: Socket): Boolean {
            val svc = activeInstance.get()?.get() ?: return true
            return runCatching { svc.protect(socket) }.getOrDefault(false)
        }

        fun createConnectIntent(context: Context, mode: TunnelMode): Intent =
            Intent(context, WorkerVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_MODE, mode.id)
            }

        fun createDisconnectIntent(context: Context): Intent =
            Intent(context, WorkerVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private lateinit var prefsRepo: VpnPrefsRepo

    private var activeDialer: DirectAmirDialer? = null
    private var socksServer: Socks5ProxyServer? = null
    private var httpServer: HttpProxyServer? = null
    private var tunBridge: TunBridge? = null
    private var tunPfd: ParcelFileDescriptor? = null
    private var rustEngineActive: Boolean = false
    private var telemetryJob: Job? = null
    private var startJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance.set(WeakReference(this))
        prefsRepo = VpnPrefsRepo(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopVpn("Disconnected by user")
                return START_NOT_STICKY
            }
            ACTION_CONNECT, null -> {
                val mode = TunnelMode.fromId(intent?.getStringExtra(EXTRA_MODE))
                promoteForeground(
                    title = getString(R.string.vpn_notification_title_connecting),
                    detail = "PalaNG • AMIR"
                )
                startJob?.cancel()
                startJob = serviceScope.launch {
                    lifecycleMutex.withLock {
                        startVpnLocked(mode)
                    }
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopVpn("VPN permission revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
        val current = activeInstance.get()?.get()
        if (current === this) {
            activeInstance.set(null)
        }
        teardown()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun startVpnLocked(mode: TunnelMode) {
        teardown()

        val settings = prefsRepo.getCurrentSettings()
        val profile = settings.activeProfile
        if (profile == null) {
            val msg = "No AMIR config found. Please add or import a config."
            VpnStateStore.log(LogLevel.WARN, "VPN", msg)
            VpnStateStore.setState(VpnState.Error(msg))
            stopForegroundCompat()
            stopSelf()
            return
        }

        VpnStateStore.setState(VpnState.Connecting(profile.name, mode))

        val upstream = settings.upstreamProxy
        val requiresKotlinUpstreamFeatures = upstream.isUsable &&
            (upstream.httpRelayMode || upstream.allowInsecureTls)
        if (RustCoreBridge.isAvailable && !requiresKotlinUpstreamFeatures) {
            startNativeRustVpn(profile, settings, mode)
            return
        }

        val protoTag = profile.protocol.displayName
        val upstreamNote = if (upstream.isUsable) " via Upstream ${upstream.endpointSummary}" else ""
        VpnStateStore.log(LogLevel.INFO, "VPN", "Connecting ${profile.name} ($protoTag) -> ${profile.workerHost}$upstreamNote")

        val dialer = DirectAmirDialer(
            socketProtector = { sock -> protect(sock) },
            upstreamProxy = upstream
        )
        activeDialer = dialer

        val ping = dialer.measureLatency(profile)
        val routeLabel = ping.fold(
            onSuccess = { res ->
                VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                VpnStateStore.log(LogLevel.SUCCESS, protoTag, "ACK OK in ${res.latencyMs}ms via ${res.endpoint}")
                res.endpoint
            },
            onFailure = { err ->
                val reason = err.message ?: "$protoTag handshake failed"
                VpnStateStore.log(LogLevel.ERROR, protoTag, reason)
                teardown()
                VpnStateStore.setState(VpnState.Error(reason))
                stopForegroundCompat()
                stopSelf()
                return
            }
        )

        try {
            dialer.startPool(profile)
            val socks = Socks5ProxyServer(profile, dialer, serviceScope, allowLan = settings.allowLan)
            socks.start()
            socksServer = socks

            val http = HttpProxyServer(
                listenPort = VpnProfile.DEFAULT_HTTP_PORT,
                allowLan = settings.allowLan,
                openChannel = { host, port ->
                    DirectAmirTunnelChannel(dialer.openTunnel(profile, host, port))
                }
            )
            http.start()
            httpServer = http

            if (mode == TunnelMode.VPN_AND_SOCKS5) {
                val pfd = establishTun(settings)
                    ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
                tunPfd = pfd
                val bridge = TunBridge(pfd, profile, dialer, udpProtector = { ds -> protect(ds) }, scope = serviceScope)
                bridge.start()
                tunBridge = bridge
            }

            VpnStateStore.resetSessionCounters()
            VpnStateStore.setState(
                VpnState.Connected(
                    profileName = profile.name,
                    mode = mode,
                    socksEndpoint = socks.listenEndpoint,
                    routeLabel = routeLabel
                )
            )
            promoteForeground(
                title = getString(R.string.vpn_notification_title_connected),
                detail = "${profile.name} • $routeLabel"
            )
            startTelemetry()
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to establish VPN"
            VpnStateStore.log(LogLevel.ERROR, "VPN", msg)
            teardown()
            VpnStateStore.setState(VpnState.Error(msg))
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun startNativeRustVpn(
        profile: VpnProfile,
        settings: StoredSettings,
        mode: TunnelMode
    ) {
        val isAmir2 = profile.protocol == AmirProtocolType.AMIR2
        val protoTag = profile.protocol.displayName
        val upstream = settings.upstreamProxy
        val upstreamNote = if (upstream.isUsable) " via Upstream ${upstream.endpointSummary}" else ""
        VpnStateStore.log(
            LogLevel.INFO,
            "RUST",
            "Starting Native Rust Core ($protoTag) -> ${profile.workerHost}$upstreamNote"
        )

        val cleanIps = profile.cleanIpList
        val baseRoute = if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            val ipSummary = if (cleanIps.size > 1) "${cleanIps.size} Clean IPs" else cleanIps.first()
            "$ipSummary (Rust)"
        } else {
            "${profile.workerHost} (Rust)"
        }
        val withAmir2Proxy = if (isAmir2 && profile.proxyIp.isNotBlank()) {
            "$baseRoute • Proxy ${profile.proxyIp.trim()}"
        } else {
            baseRoute
        }
        val routeLabel = if (upstream.isUsable) {
            "$withAmir2Proxy • ${upstream.type.displayName} Upstream"
        } else {
            withAmir2Proxy
        }

        val pingMs = try {
            RustCoreBridge.nativePing(
                vpnService = this,
                uuid = profile.uuid,
                workerHost = profile.workerHost,
                workerUrl = profile.workerUrl,
                cleanIp = profile.cleanIp,
                useCleanIp = profile.useCleanIp,
                subprotocol = profile.subprotocol,
                isAmir2 = isAmir2,
                proxyIp = profile.proxyIp.trim(),
                upstreamEnabled = upstream.isUsable,
                upstreamType = upstream.type.id,
                upstreamHost = upstream.host.trim(),
                upstreamPort = upstream.port,
                upstreamUser = upstream.username,
                upstreamPass = upstream.password
            )
        } catch (e: Throwable) {
            VpnStateStore.log(LogLevel.ERROR, "RUST", e.message ?: "Rust ping failed")
            -1L
        }

        if (pingMs < 0L) {
            val reason = "Rust $protoTag handshake failed"
            VpnStateStore.log(LogLevel.ERROR, "RUST", reason)
            teardown()
            VpnStateStore.setState(VpnState.Error(reason))
            stopForegroundCompat()
            stopSelf()
            return
        }

        VpnStateStore.updatePing(pingMs, routeLabel)
        VpnStateStore.log(LogLevel.SUCCESS, "RUST", "$protoTag ACK OK in ${pingMs}ms via $routeLabel")

        try {
            val tunFdForRust = if (mode == TunnelMode.VPN_AND_SOCKS5) {
                val pfd = establishTun(settings)
                    ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
                tunPfd = pfd
                pfd.dup().detachFd()
            } else {
                -1
            }

            val startResult = RustCoreBridge.nativeStart(
                vpnService = this,
                tunFd = tunFdForRust,
                uuid = profile.uuid,
                workerHost = profile.workerHost,
                workerUrl = profile.workerUrl,
                cleanIp = profile.cleanIp,
                useCleanIp = profile.useCleanIp,
                socksPort = profile.socksPort,
                subprotocol = profile.subprotocol,
                isAmir2 = isAmir2,
                proxyIp = profile.proxyIp.trim(),
                allowLan = settings.allowLan,
                upstreamEnabled = upstream.isUsable,
                upstreamType = upstream.type.id,
                upstreamHost = upstream.host.trim(),
                upstreamPort = upstream.port,
                upstreamUser = upstream.username,
                upstreamPass = upstream.password
            )
            if (startResult != "OK") {
                throw IllegalStateException("Rust core start failed: $startResult")
            }

            val http = HttpProxyServer(
                listenPort = VpnProfile.DEFAULT_HTTP_PORT,
                allowLan = settings.allowLan,
                openChannel = { host, port ->
                    LocalSocks5TunnelChannel.open(profile.socksPort, host, port)
                }
            )
            http.start()
            httpServer = http

            val bindHost = if (settings.allowLan) "0.0.0.0" else "127.0.0.1"
            rustEngineActive = true
            VpnStateStore.resetSessionCounters()
            VpnStateStore.setState(
                VpnState.Connected(
                    profileName = profile.name,
                    mode = mode,
                    socksEndpoint = "$bindHost:${profile.socksPort}",
                    routeLabel = routeLabel
                )
            )
            promoteForeground(
                title = getString(R.string.vpn_notification_title_connected),
                detail = "${profile.name} • $routeLabel"
            )
            VpnStateStore.log(
                LogLevel.SUCCESS,
                "RUST",
                "Rust SOCKS5 $bindHost:${profile.socksPort} + HTTP ${http.listenEndpoint}" +
                    if (mode == TunnelMode.VPN_AND_SOCKS5) " + Encrypted DNS TUN active" else " active"
            )
            startTelemetry()
        } catch (e: Throwable) {
            val msg = e.message ?: "Failed to start Rust VPN core"
            VpnStateStore.log(LogLevel.ERROR, "RUST", msg)
            teardown()
            VpnStateStore.setState(VpnState.Error(msg))
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun establishTun(settings: StoredSettings): ParcelFileDescriptor? {
        // Explicit public DNS routed through the encrypted AMIR/AMIR2 tunnel prevents
        // ISP DNS poisoning (10.10.34.x) and eliminates Chrome's Local Network Access prompt.
        val builder = Builder()
            .setSession(getString(R.string.vpn_service_session_name))
            .setMtu(TunBridge.TUN_MTU)
            .addAddress("10.8.0.2", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("8.8.4.4")
            .setBlocking(true)

        // Guarantee PNG always bypasses itself while applying Per-App Proxy rules
        when (settings.perAppMode) {
            PerAppMode.ONLY_SELECTED -> {
                val allowed = settings.perAppPackages.filter { it.isNotBlank() && it != packageName }
                var count = 0
                for (pkg in allowed) {
                    runCatching { builder.addAllowedApplication(pkg); count++ }
                }
                if (count == 0) {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
            PerAppMode.BYPASS_SELECTED -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                for (pkg in settings.perAppPackages) {
                    if (pkg.isNotBlank() && pkg != packageName) {
                        runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }
            }
            PerAppMode.ALL -> {
                runCatching { builder.addDisallowedApplication(packageName) }
            }
        }

        if (settings.allowLan && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { builder.excludeRoute(IpPrefix(InetAddress.getByName("192.168.0.0"), 16)) }
            runCatching { builder.excludeRoute(IpPrefix(InetAddress.getByName("172.16.0.0"), 12)) }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        return builder.establish()
    }

    private fun startTelemetry() {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                if (rustEngineActive) {
                    val nativeStats = runCatching { RustCoreBridge.nativeGetStats() }.getOrNull()
                    if (nativeStats != null && nativeStats.size >= 4) {
                        VpnStateStore.syncNativeStats(
                            rxBytes = nativeStats[0],
                            txBytes = nativeStats[1],
                            activeTunnelsCount = nativeStats[2].toInt(),
                            totalTunnelsCount = nativeStats[3]
                        )
                    }
                } else {
                    VpnStateStore.tickSpeedSample()
                }
            }
        }
    }

    private fun stopVpn(reason: String) {
        startJob?.cancel()
        teardown()
        VpnStateStore.setState(VpnState.Disconnected)
        VpnStateStore.log(LogLevel.INFO, "VPN", reason)
        stopForegroundCompat()
        stopSelf()
    }

    @Synchronized
    private fun teardown() {
        telemetryJob?.cancel()
        telemetryJob = null
        if (rustEngineActive) {
            runCatching { RustCoreBridge.nativeStop() }
            rustEngineActive = false
        }
        tunBridge?.stop()
        tunBridge = null
        httpServer?.stop()
        httpServer = null
        socksServer?.stop()
        socksServer = null
        activeDialer?.stopPool()
        activeDialer = null
        runCatching { tunPfd?.close() }
        tunPfd = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun promoteForeground(title: String, detail: String) {
        val notification = buildNotification(title, detail)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }.onFailure {
                runCatching { startForeground(NOTIFICATION_ID, notification) }
            }
        } else {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun buildNotification(title: String, detail: String): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            createDisconnectIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.vpn_notification_action_disconnect), stopPending)
            .build()
    }
}
