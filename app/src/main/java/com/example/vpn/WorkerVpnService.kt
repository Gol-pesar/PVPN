package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.StoredVpnSettings
import com.example.data.VpnPreferencesRepository
import com.example.data.VpnRuntimeStore
import com.example.model.LogLevel
import com.example.model.PerAppProxyMode
import com.example.model.TunnelMode
import com.example.model.VpnConnectionState
import com.example.model.VpnProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class WorkerVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"

        private const val EXTRA_MODE = "extra_mode"
        private const val NOTIFICATION_CHANNEL_ID = "png_amir_vpn_channel"
        private const val NOTIFICATION_ID = 40446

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

    private val vpnExecutor = Executors.newCachedThreadPool()
    private val vpnDispatcher = vpnExecutor.asCoroutineDispatcher()
    private val serviceScope = CoroutineScope(SupervisorJob() + vpnDispatcher)
    private lateinit var preferencesRepo: VpnPreferencesRepository

    private var tunnelClient: WorkerTunnelClient? = null
    private var socks5Server: Socks5Server? = null
    private var tunEngine: TunPacketEngine? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var telemetryJob: Job? = null
    private var startJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        preferencesRepo = VpnPreferencesRepository(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopVpnSession(logReason = "Disconnected by user")
                return START_NOT_STICKY
            }
            ACTION_CONNECT, null -> {
                val requestedMode = TunnelMode.fromId(intent?.getStringExtra(EXTRA_MODE))
                promoteToForeground(
                    title = getString(R.string.vpn_notification_title_connecting),
                    detail = "AMIR Tunnel"
                )
                startJob?.cancel()
                startJob = serviceScope.launch {
                    startVpnSession(requestedMode)
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopVpnSession(logReason = "VPN permission revoked by system")
        super.onRevoke()
    }

    override fun onDestroy() {
        teardownEngines()
        serviceScope.cancel()
        runCatching { vpnDispatcher.close() }
        runCatching { vpnExecutor.shutdown() }
        super.onDestroy()
    }

    private suspend fun startVpnSession(requestedMode: TunnelMode) {
        teardownEngines()

        val settings = preferencesRepo.getCurrentSettings()
        val profile = settings.activeProfile
        if (profile == null) {
            val reason = "No AMIR config selected. Please import or add a config first."
            VpnRuntimeStore.log(LogLevel.WARN, "VPN", reason)
            VpnRuntimeStore.setConnectionState(VpnConnectionState.Error(reason))
            stopForegroundCompat()
            stopSelf()
            return
        }
        val mode = requestedMode

        VpnRuntimeStore.setConnectionState(VpnConnectionState.Connecting(profile.name, mode))
        VpnRuntimeStore.log(
            LogLevel.INFO,
            "VPN",
            "Starting ${profile.name} (${mode.name}) -> ${profile.workerHost}"
        )

        val client = WorkerTunnelClient(socketProtector = { socket -> protect(socket) })
        tunnelClient = client

        // Step 1: Verify real Worker WebSocket + HMAC ACK + remote connect (8.8.8.8:443) BEFORE capturing device traffic
        val pingCheck = client.measureLatency(profile)
        val routeLabel = pingCheck.fold(
            onSuccess = { res ->
                VpnRuntimeStore.updatePing(res.latencyMs, res.endpoint)
                VpnRuntimeStore.log(
                    LogLevel.SUCCESS,
                    "HANDSHAKE",
                    "Worker ACK OK in ${res.latencyMs}ms via ${res.endpoint}"
                )
                res.endpoint
            },
            onFailure = { err ->
                val reason = err.message ?: "Worker handshake failed"
                VpnRuntimeStore.log(LogLevel.ERROR, "HANDSHAKE", "Handshake failed: $reason")
                teardownEngines()
                VpnRuntimeStore.setConnectionState(VpnConnectionState.Error(reason))
                stopForegroundCompat()
                stopSelf()
                return
            }
        )

        try {
            // Pre-warm Worker WebSocket pool in background so new flows connect in 1 RTT!
            client.attachPoolScope(serviceScope, profile)

            // Step 2: Start local SOCKS5 proxy first (also powers DoH-over-Worker DNS resolution)
            val socks = Socks5Server(profile, client, serviceScope)
            socks.start()
            socks5Server = socks

            // Step 3: Establish system-wide Android TUN interface if in VPN mode
            if (mode == TunnelMode.VPN_AND_SOCKS5) {
                val pfd = establishTunInterface(profile, settings)
                    ?: throw IllegalStateException("Android VpnService.Builder.establish() returned null")
                tunInterface = pfd
                val engine = TunPacketEngine(pfd, profile, client, serviceScope)
                engine.start()
                tunEngine = engine
            }

            VpnRuntimeStore.resetSessionCounters()
            VpnRuntimeStore.setConnectionState(
                VpnConnectionState.Connected(
                    profileName = profile.name,
                    mode = mode,
                    socksEndpoint = socks.listenEndpoint,
                    routeLabel = routeLabel
                )
            )
            promoteToForeground(
                title = getString(R.string.vpn_notification_title_connected),
                detail = "${profile.name} • $routeLabel"
            )
            startTelemetryLoop()
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to start VPN service"
            VpnRuntimeStore.log(LogLevel.ERROR, "VPN", msg)
            teardownEngines()
            VpnRuntimeStore.setConnectionState(VpnConnectionState.Error(msg))
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun establishTunInterface(
        profile: VpnProfile,
        settings: StoredVpnSettings
    ): ParcelFileDescriptor? {
        val rawDns = profile.dnsServer.trim()
        // Remap Cloudflare IPs to 8.8.8.8 since Cloudflare Workers connect() cannot dial 1.1.1.1
        val primaryDns = if (rawDns.isEmpty() || rawDns == "1.1.1.1" || rawDns == "1.0.0.1") {
            VpnProfile.DEFAULT_DNS_SERVER
        } else {
            rawDns
        }
        val builder = Builder()
            .setSession(getString(R.string.vpn_service_session_name))
            .setMtu(TunPacketEngine.TUN_MTU)
            .addAddress("10.8.0.2", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(primaryDns)
            .addDnsServer("8.8.4.4")
            .setBlocking(true)

        // Apply Per-App Proxy rules while ALWAYS guaranteeing PNG bypasses itself (zero routing loops!)
        when (settings.perAppMode) {
            PerAppProxyMode.ONLY_SELECTED -> {
                val allowedApps = settings.perAppPackages.filter { it.isNotBlank() && it != packageName }
                if (allowedApps.isNotEmpty()) {
                    var addedCount = 0
                    for (pkg in allowedApps) {
                        runCatching {
                            builder.addAllowedApplication(pkg)
                            addedCount++
                        }
                    }
                    if (addedCount == 0) {
                        runCatching { builder.addDisallowedApplication(packageName) }
                    }
                    VpnRuntimeStore.log(
                        LogLevel.INFO,
                        "PER-APP",
                        "Proxy ONLY $addedCount selected app(s) • Self-bypass active ($packageName)"
                    )
                } else {
                    runCatching { builder.addDisallowedApplication(packageName) }
                    VpnRuntimeStore.log(
                        LogLevel.INFO,
                        "PER-APP",
                        "No apps selected in Only-Selected mode; routing all apps • Self-bypass active ($packageName)"
                    )
                }
            }

            PerAppProxyMode.BYPASS_SELECTED -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                var bypassedCount = 0
                for (pkg in settings.perAppPackages) {
                    if (pkg.isNotBlank() && pkg != packageName) {
                        runCatching {
                            builder.addDisallowedApplication(pkg)
                            bypassedCount++
                        }
                    }
                }
                VpnRuntimeStore.log(
                    LogLevel.INFO,
                    "PER-APP",
                    "Bypassing $bypassedCount selected app(s) + self ($packageName)"
                )
            }

            PerAppProxyMode.ALL -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                VpnRuntimeStore.log(
                    LogLevel.INFO,
                    "PER-APP",
                    "Routing all apps • Self-bypass active ($packageName)"
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        return builder.establish()
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                VpnRuntimeStore.tickSpeedSample()
            }
        }
    }

    private fun stopVpnSession(logReason: String) {
        startJob?.cancel()
        teardownEngines()
        VpnRuntimeStore.clearSessionTiming()
        VpnRuntimeStore.setConnectionState(VpnConnectionState.Disconnected)
        VpnRuntimeStore.log(LogLevel.INFO, "VPN", logReason)
        stopForegroundCompat()
        stopSelf()
    }

    private fun teardownEngines() {
        telemetryJob?.cancel()
        telemetryJob = null

        tunEngine?.stop()
        tunEngine = null

        socks5Server?.stop()
        socks5Server = null

        runCatching { tunInterface?.close() }
        tunInterface = null

        tunnelClient?.shutdown()
        tunnelClient = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun promoteToForeground(title: String, detail: String) {
        val notification = buildNotification(title, detail)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(title: String, detail: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectPending = PendingIntent.getService(
            this,
            1,
            createDisconnectIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(
                0,
                getString(R.string.vpn_notification_action_disconnect),
                disconnectPending
            )
            .build()
    }
}
