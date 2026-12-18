package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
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
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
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

class WorkerVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_RESTART = "com.example.vpn.ACTION_RESTART"
        private const val EXTRA_MODE = "extra_mode"
        private const val CHANNEL_ID = "png_palang_vpn_channel"
        private const val NOTIFICATION_ID = 40446

        private val activeInstance = AtomicReference<WeakReference<WorkerVpnService>?>(null)
        private val boundPortsRef = AtomicReference<Set<Int>>(emptySet())
        private val teardownInProgress = java.util.concurrent.atomic.AtomicBoolean(false)

        val activeBoundPorts: Set<Int>
            get() = boundPortsRef.get()

        /**
         * Immediately kills any active sockets/tunnels on the running VPN service instance
         * (even before Android delivers the async disconnect Intent) so local ports are freed right away.
         */
        fun forceStopActiveInstance() {
            val svc = activeInstance.get()?.get() ?: return
            svc.userRequestedDisconnect = true
            svc.startJob?.cancel()
            svc.teardown()
        }

        /**
         * Waits briefly if a teardown is currently closing sockets so a rapid Off -> On tap
         * never trips a false port-in-use conflict.
         */
        fun awaitTeardownIfBusy(maxWaitMs: Long = 500L) {
            val deadline = System.currentTimeMillis() + maxWaitMs
            while (teardownInProgress.get() && System.currentTimeMillis() < deadline) {
                runCatching { Thread.sleep(20L) }
            }
        }

        /**
         * Protects an outbound socket when the VPN service is active so diagnostics
         * (real-delay probes, GeoIP, AMIR2 proxy scans, Clean IP scans, bypassed domestic flows)
         * bypass the TUN and never loop.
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

        fun createRestartIntent(context: Context, mode: TunnelMode): Intent =
            Intent(context, WorkerVpnService::class.java).apply {
                action = ACTION_RESTART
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
    private var networkReconnectJob: Job? = null

    private var connectivityManager: ConnectivityManager? = null
    private var activeNetworkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var lastObservedPhysicalNet: Network? = null
    @Volatile private var currentMode: TunnelMode = TunnelMode.VPN_AND_SOCKS5
    @Volatile private var autoReconnectEnabled: Boolean = true
    @Volatile private var userRequestedDisconnect: Boolean = false

    override fun onCreate() {
        super.onCreate()
        activeInstance.set(WeakReference(this))
        prefsRepo = VpnPrefsRepo(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                userRequestedDisconnect = true
                stopVpn("Disconnected by user")
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                userRequestedDisconnect = false
                val mode = TunnelMode.fromId(intent.getStringExtra(EXTRA_MODE))
                currentMode = mode
                promoteForeground(
                    title = getString(R.string.vpn_notification_title_connecting),
                    detail = "PalaNG • Restarting..."
                )
                startJob?.cancel()
                startJob = serviceScope.launch {
                    lifecycleMutex.withLock {
                        teardown()
                        delay(180L)
                        startVpnLocked(mode, isRestart = true)
                    }
                }
                return START_STICKY
            }
            ACTION_CONNECT, null -> {
                userRequestedDisconnect = false
                val mode = TunnelMode.fromId(intent?.getStringExtra(EXTRA_MODE))
                currentMode = mode
                promoteForeground(
                    title = getString(R.string.vpn_notification_title_connecting),
                    detail = "PalaNG • AMIR"
                )
                startJob?.cancel()
                startJob = serviceScope.launch {
                    lifecycleMutex.withLock {
                        startVpnLocked(mode, isRestart = false)
                    }
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        userRequestedDisconnect = true
        stopVpn("VPN permission revoked")
        super.onRevoke()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (VpnStateStore.state.value is VpnState.Disconnected) {
            teardown()
            stopForegroundCompat()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        val current = activeInstance.get()?.get()
        if (current === this) {
            activeInstance.set(null)
        }
        unregisterNetworkMonitor()
        teardown()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun publishState(state: VpnState) {
        VpnStateStore.setState(state)
        PalangTileService.requestTileSync(applicationContext)
    }

    private suspend fun startVpnLocked(mode: TunnelMode, isRestart: Boolean) {
        teardown()

        val settings = prefsRepo.getCurrentSettings()
        autoReconnectEnabled = settings.autoReconnect
        val activeProfile = settings.activeProfile
        if (activeProfile == null) {
            val msg = "No AMIR config found. Please add or import a config."
            VpnStateStore.log(LogLevel.WARN, "VPN", msg)
            publishState(VpnState.Error(msg))
            stopForegroundCompat()
            stopSelf()
            return
        }

        val candidates: List<VpnProfile> = if (settings.autoFailover && settings.profiles.size > 1) {
            listOf(activeProfile) + settings.profiles.filter { it.id != activeProfile.id }
        } else {
            listOf(activeProfile)
        }

        if (!isRestart) {
            AntiDpiFlowGuard.clearTransientQuarantines()
            DirectAmirDialer.clearTransientPenalties()
        } else {
            VpnStateStore.log(LogLevel.INFO, "VPN", "Restarting tunnel with updated settings...")
        }

        var lastError = "Handshake failed"
        for ((idx, candidate) in candidates.withIndex()) {
            if (userRequestedDisconnect) return
            if (idx > 0) {
                VpnStateStore.log(
                    LogLevel.WARN,
                    "FAILOVER",
                    "Auto-failover trying next config: ${candidate.name} (${idx + 1}/${candidates.size})"
                )
            }
            publishState(VpnState.Connecting(candidate.name, mode))

            val rustReady = runCatching { RustCoreBridge.isAvailable }.getOrDefault(false)
            val useRust = rustReady &&
                !candidate.protocol.isRftpV1 &&
                !settings.bypassIran &&
                !settings.tlsFragment.isUsable &&
                !settings.webCamouflage.isActive
            val connected = if (useRust) {
                val rustAttempt = try {
                    tryStartNativeRustVpn(candidate, settings, mode)
                } catch (t: Throwable) {
                    Result.failure(IllegalStateException(t.message ?: "Rust core error"))
                }
                if (rustAttempt.isSuccess) {
                    rustAttempt
                } else {
                    VpnStateStore.log(
                        LogLevel.WARN,
                        "RUST",
                        "Rust core failed (${rustAttempt.exceptionOrNull()?.message}); falling back to Kotlin BoringSSL engine"
                    )
                    teardown()
                    delay(250L)
                    tryStartKotlinVpn(candidate, settings, mode)
                }
            } else {
                tryStartKotlinVpn(candidate, settings, mode)
            }

            if (connected.isSuccess) {
                if (candidate.id != activeProfile.id) {
                    runCatching { prefsRepo.setActiveProfile(candidate.id) }
                    VpnStateStore.log(LogLevel.SUCCESS, "FAILOVER", "Switched active config to ${candidate.name}")
                }
                if (settings.autoReconnect) {
                    registerNetworkMonitor()
                } else {
                    unregisterNetworkMonitor()
                }
                return
            } else {
                lastError = connected.exceptionOrNull()?.message ?: lastError
                teardown()
            }
        }

        VpnStateStore.log(LogLevel.ERROR, "VPN", lastError)
        publishState(VpnState.Error(lastError))
        unregisterNetworkMonitor()
        stopForegroundCompat()
        stopSelf()
    }

    private suspend fun tryStartKotlinVpn(
        profile: VpnProfile,
        settings: StoredSettings,
        mode: TunnelMode
    ): Result<Unit> {
        val protoTag = profile.protocol.displayName
        val upstream = settings.upstreamProxy
        var effectiveCamo = settings.webCamouflage
        var effectiveFrag = settings.tlsFragment

        if (!effectiveCamo.isActive) {
            VpnStateStore.setDetectedModeLabel("")
        } else if (effectiveCamo.effectiveAutoDetect && !effectiveFrag.isUsable) {
            val cached = AntiDpiAutoDetector.getCachedWinner(profile.id)
            val chosen = if (cached != null) {
                VpnStateStore.log(
                    LogLevel.INFO,
                    "AUTO",
                    "Using cached fastest mode: ${cached.labelEn} (${cached.compactSummary()})"
                )
                cached
            } else {
                VpnStateStore.log(
                    LogLevel.INFO,
                    "AUTO",
                    "Auto-Detect benchmarking Download + Upload + Ping across 6 strategies..."
                )
                AntiDpiAutoDetector.detectBestStrategy(
                    profile = profile,
                    upstreamProxy = upstream,
                    socketProtector = { sock -> protect(sock) },
                    isCancelled = { userRequestedDisconnect }
                )
            }
            if (userRequestedDisconnect) {
                teardown()
                return Result.failure(IllegalStateException("Disconnected by user"))
            }
            if (chosen != null) {
                effectiveCamo = chosen.webCamouflage
                effectiveFrag = chosen.tlsFragment
                VpnStateStore.setDetectedModeLabel("${chosen.labelEn} (${chosen.compactSummary()})")
            }
        }

        val upstreamNote = if (upstream.isUsable) " via Upstream ${upstream.endpointSummary}" else ""
        val bypassNote = if (settings.bypassIran) " [Bypass .ir]" else ""
        val fragNote = if (effectiveFrag.isUsable) " [TLS Fragment ${effectiveFrag.summaryText}]" else ""
        val camoNote = if (effectiveCamo.isActive) " [Phantom ${effectiveCamo.summaryBadgeText()}]" else ""
        VpnStateStore.log(LogLevel.INFO, "VPN", "Connecting ${profile.name} ($protoTag)$fragNote$camoNote -> ${profile.workerHost}$upstreamNote$bypassNote")

        var dialer = DirectAmirDialer(
            socketProtector = { sock -> protect(sock) },
            upstreamProxy = upstream,
            tlsFragment = effectiveFrag,
            webCamouflage = effectiveCamo
        )
        activeDialer = dialer

        var ping = dialer.measureLatency(profile)
        // If AUTO mode used a stale cached winner that stopped working on this network, re-probe live once!
        if (ping.isFailure && settings.webCamouflage.effectiveAutoDetect && !settings.tlsFragment.isUsable && !userRequestedDisconnect) {
            AntiDpiAutoDetector.invalidateWinner(profile.id)
            VpnStateStore.log(LogLevel.WARN, "AUTO", "Cached mode failed; re-running live Download/Upload Auto-Detect...")
            val fresh = AntiDpiAutoDetector.detectBestStrategy(
                profile = profile,
                upstreamProxy = upstream,
                socketProtector = { sock -> protect(sock) },
                isCancelled = { userRequestedDisconnect }
            )
            if (fresh != null) {
                effectiveCamo = fresh.webCamouflage
                effectiveFrag = fresh.tlsFragment
                VpnStateStore.setDetectedModeLabel("${fresh.labelEn} (${fresh.compactSummary()})")
                dialer = DirectAmirDialer(
                    socketProtector = { sock -> protect(sock) },
                    upstreamProxy = upstream,
                    tlsFragment = effectiveFrag,
                    webCamouflage = effectiveCamo
                )
                activeDialer = dialer
                ping = dialer.measureLatency(profile)
            }
        } else if (ping.isFailure && !settings.webCamouflage.isActive && effectiveFrag.isUsable && !userRequestedDisconnect) {
            // If Anti-DPI is OFF and a stale TLS Fragment preset failed, retry clean direct baseline once
            VpnStateStore.log(LogLevel.WARN, "VPN", "Direct connect with TLS Fragment failed; retrying pure baseline...")
            effectiveFrag = com.example.model.TlsFragmentConfig(enabled = false)
            dialer = DirectAmirDialer(
                socketProtector = { sock -> protect(sock) },
                upstreamProxy = upstream,
                tlsFragment = effectiveFrag,
                webCamouflage = com.example.model.WebCamouflageConfig(enabled = false)
            )
            activeDialer = dialer
            ping = dialer.measureLatency(profile)
        }

        val routeLabel = ping.fold(
            onSuccess = { res ->
                VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                VpnStateStore.log(LogLevel.SUCCESS, protoTag, "ACK OK in ${res.latencyMs}ms via ${res.endpoint}")
                res.endpoint
            },
            onFailure = { err ->
                val reason = err.message ?: "$protoTag handshake failed"
                VpnStateStore.log(LogLevel.ERROR, protoTag, reason)
                return Result.failure(IllegalStateException(reason))
            }
        )

        if (userRequestedDisconnect) {
            teardown()
            return Result.failure(IllegalStateException("Disconnected by user"))
        }

        return try {
            val socksPort = settings.localSocksPort
            val httpPort = settings.localHttpPort
            dialer.startPool(profile)
            val socks = Socks5ProxyServer(
                profile = profile,
                dialer = dialer,
                scope = serviceScope,
                listenPort = socksPort,
                allowLan = settings.allowLan,
                bypassIran = settings.bypassIran,
                socketProtector = { sock -> protect(sock) }
            )
            socks.start()
            socksServer = socks
            boundPortsRef.set(setOf(socksPort))

            val http = HttpProxyServer(
                listenPort = httpPort,
                allowLan = settings.allowLan,
                openChannel = { host, port ->
                    if (settings.bypassIran && IranBypassRules.shouldBypassHost(host)) {
                        DirectSocketTunnelChannel.open(host, port, socketProtector = { s -> protect(s) })
                    } else {
                        DirectAmirTunnelChannel(dialer.openTunnel(profile, host, port))
                    }
                }
            )
            http.start()
            httpServer = http
            boundPortsRef.set(setOf(socksPort, httpPort))

            if (mode == TunnelMode.VPN_AND_SOCKS5) {
                val pfd = establishTun(settings)
                    ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
                tunPfd = pfd
                val bridge = TunBridge(
                    tunFd = pfd,
                    profile = profile,
                    dialer = dialer,
                    udpProtector = { ds -> protect(ds) },
                    bypassIran = settings.bypassIran,
                    socketProtector = { sock -> protect(sock) },
                    scope = serviceScope
                )
                bridge.start()
                tunBridge = bridge
            }

            VpnStateStore.resetSessionCounters()
            publishState(
                VpnState.Connected(
                    profileName = profile.name,
                    mode = mode,
                    socksEndpoint = socks.listenEndpoint,
                    routeLabel = if (settings.bypassIran) "$routeLabel • IR Direct" else routeLabel
                )
            )
            promoteForeground(
                title = getString(R.string.vpn_notification_title_connected),
                detail = "${profile.name} • $routeLabel"
            )
            startTelemetry()
            Result.success(Unit)
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to establish VPN"
            VpnStateStore.log(LogLevel.ERROR, "VPN", msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    private fun tryStartNativeRustVpn(
        profile: VpnProfile,
        settings: StoredSettings,
        mode: TunnelMode
    ): Result<Unit> {
        val isAmir2 = profile.protocol.isV2Family
        val nat64Prefix = ""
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
                nat64Prefix = nat64Prefix,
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
            return Result.failure(IllegalStateException(reason))
        }

        VpnStateStore.updatePing(pingMs, routeLabel)
        VpnStateStore.log(LogLevel.SUCCESS, "RUST", "$protoTag ACK OK in ${pingMs}ms via $routeLabel")

        if (userRequestedDisconnect) {
            teardown()
            return Result.failure(IllegalStateException("Disconnected by user"))
        }

        return try {
            val tunFdForRust = if (mode == TunnelMode.VPN_AND_SOCKS5) {
                val pfd = establishTun(settings)
                    ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
                tunPfd = pfd
                pfd.dup().detachFd()
            } else {
                -1
            }

            val socksPort = settings.localSocksPort
            val httpPort = settings.localHttpPort
            val startResult = RustCoreBridge.nativeStart(
                vpnService = this,
                tunFd = tunFdForRust,
                uuid = profile.uuid,
                workerHost = profile.workerHost,
                workerUrl = profile.workerUrl,
                cleanIp = profile.cleanIp,
                useCleanIp = profile.useCleanIp,
                socksPort = socksPort,
                subprotocol = profile.subprotocol,
                isAmir2 = isAmir2,
                proxyIp = profile.proxyIp.trim(),
                nat64Prefix = nat64Prefix,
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
            rustEngineActive = true
            boundPortsRef.set(setOf(socksPort))

            val http = HttpProxyServer(
                listenPort = httpPort,
                allowLan = settings.allowLan,
                openChannel = { host, port ->
                    if (settings.bypassIran && IranBypassRules.shouldBypassHost(host)) {
                        DirectSocketTunnelChannel.open(host, port, socketProtector = { s -> protect(s) })
                    } else {
                        LocalSocks5TunnelChannel.open(socksPort, host, port)
                    }
                }
            )
            http.start()
            httpServer = http
            boundPortsRef.set(setOf(socksPort, httpPort))

            val bindHost = if (settings.allowLan) "0.0.0.0" else "127.0.0.1"
            VpnStateStore.resetSessionCounters()
            publishState(
                VpnState.Connected(
                    profileName = profile.name,
                    mode = mode,
                    socksEndpoint = "$bindHost:$socksPort",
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
                "Rust SOCKS5 $bindHost:$socksPort + HTTP ${http.listenEndpoint}" +
                    if (mode == TunnelMode.VPN_AND_SOCKS5) " + Encrypted DNS TUN active" else " active"
            )
            startTelemetry()
            Result.success(Unit)
        } catch (e: Throwable) {
            val msg = e.message ?: "Failed to start Rust VPN core"
            VpnStateStore.log(LogLevel.ERROR, "RUST", msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    private fun registerNetworkMonitor() {
        val cm = connectivityManager ?: return
        if (activeNetworkCallback != null) return

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                val previous = lastObservedPhysicalNet
                lastObservedPhysicalNet = network
                if (previous != null && previous != network && autoReconnectEnabled && !userRequestedDisconnect) {
                    scheduleAutoReconnect("Network switched (Wi-Fi/Cellular)")
                }
            }

            override fun onLost(network: Network) {
                if (lastObservedPhysicalNet == network) {
                    lastObservedPhysicalNet = null
                }
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, callback)
            activeNetworkCallback = callback
        }
    }

    private fun unregisterNetworkMonitor() {
        networkReconnectJob?.cancel()
        networkReconnectJob = null
        activeNetworkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        activeNetworkCallback = null
        lastObservedPhysicalNet = null
    }

    private fun scheduleAutoReconnect(reason: String) {
        networkReconnectJob?.cancel()
        networkReconnectJob = serviceScope.launch {
            delay(1_200L)
            if (userRequestedDisconnect || !autoReconnectEnabled) return@launch
            val state = VpnStateStore.state.value
            if (state !is VpnState.Connected && state !is VpnState.Error) return@launch
            VpnStateStore.log(LogLevel.INFO, "NET", "$reason -> Auto-reconnecting tunnel...")
            lifecycleMutex.withLock {
                if (!userRequestedDisconnect && autoReconnectEnabled) {
                    startVpnLocked(currentMode, isRestart = true)
                }
            }
        }
    }

    private fun establishTun(settings: StoredSettings): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(getString(R.string.vpn_service_session_name))
            .setMtu(TunBridge.TUN_MTU)
            .addAddress("10.8.0.2", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("8.8.4.4")
            .setBlocking(true)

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

        if ((settings.allowLan || settings.bypassIran) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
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
        userRequestedDisconnect = true
        startJob?.cancel()
        startJob = null
        unregisterNetworkMonitor()
        teardown()
        publishState(VpnState.Disconnected)
        VpnStateStore.log(LogLevel.INFO, "VPN", reason)
        stopForegroundCompat()
        stopSelf()
    }

    @Synchronized
    private fun teardown() {
        teardownInProgress.set(true)
        try {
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
            boundPortsRef.set(emptySet())
        } finally {
            teardownInProgress.set(false)
        }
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
