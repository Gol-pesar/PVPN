package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BackupRestoreSummary
import com.example.data.StoredSettings
import com.example.data.VpnPrefsRepo
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AppColorTheme
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.model.CleanIpScanState
import com.example.model.ConfigLatencyState
import com.example.model.GeoCacheState
import com.example.model.GeoLocationInfo
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PerAppMode
import com.example.model.SpeedTestStage
import com.example.model.SubscriptionGroup
import com.example.model.ThemePref
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentProbe
import com.example.model.TlsFragmentScanState
import com.example.model.TunnelMode
import com.example.model.TunnelSpeedTestState
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.model.WebCamouflageConfig
import com.example.util.UpdateChecker
import com.example.vpn.AntiDpiAutoDetector
import com.example.vpn.CleanIpScanner
import com.example.vpn.CloudflareDeployer
import com.example.vpn.DeployPreset
import com.example.vpn.DeployResult
import com.example.vpn.DeployStage
import com.example.vpn.TlsFragmentScanner
import com.example.vpn.TunnelDiagnostics
import com.example.vpn.TunnelSpeedTester
import com.example.vpn.VerifiedAccount
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class SignupUiState(
    val noticeAcknowledged: Boolean = false,
    val token: String = "",
    val verifiedAccount: VerifiedAccount? = null,
    val selectedAccountId: String = "",
    val preset: DeployPreset = DeployPreset.AMIR1,
    val workerName: String = CloudflareDeployer.DEFAULT_WORKER_NAME,
    val workerUrl: String = CloudflareDeployer.PRESET_URLS[DeployPreset.AMIR1].orEmpty(),
    val authValue: String = UUID.randomUUID().toString(),
    val proxyIp: String = CloudflareDeployer.DEFAULT_PROXY_IP,
    val nat64Prefix: String = VpnProfile.DEFAULT_NAT64_PREFIX,
    val azureRegion: String = CloudflareDeployer.DEFAULT_AZURE_REGION,
    val customAzureRegion: String = "",
    val isVerifying: Boolean = false,
    val isDeploying: Boolean = false,
    val deployStage: DeployStage? = null,
    val errorMessage: String? = null,
    val deployResult: DeployResult? = null,
    val savedSubscriptionId: String? = null,
    val savedSubscriptionName: String? = null
) {
    val effectiveAzureRegion: String
        get() = customAzureRegion.trim().ifEmpty { azureRegion }
}

class VpnViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = VpnPrefsRepo(application.applicationContext)

    val settings: StateFlow<StoredSettings> = repo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StoredSettings()
    )

    val vpnState: StateFlow<VpnState> = VpnStateStore.state
    val stats: StateFlow<VpnStats> = VpnStateStore.stats
    val logs: StateFlow<List<LogEntry>> = VpnStateStore.logs

    private val _isPinging = MutableStateFlow(false)
    val isPinging: StateFlow<Boolean> = _isPinging.asStateFlow()

    private val _realDelayError = MutableStateFlow<String?>(null)
    val realDelayError: StateFlow<String?> = _realDelayError.asStateFlow()

    private val connectivityManager =
        application.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val activePhysicalNetworks = HashSet<Network>()

    private val _isInternetAvailable = MutableStateFlow(checkPhysicalInternetAvailable())
    val isInternetAvailable: StateFlow<Boolean> = _isInternetAvailable.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _configLatencies = MutableStateFlow<Map<String, ConfigLatencyState>>(emptyMap())
    val configLatencies: StateFlow<Map<String, ConfigLatencyState>> = _configLatencies.asStateFlow()

    private val _isTestingAllLatencies = MutableStateFlow(false)
    val isTestingAllLatencies: StateFlow<Boolean> = _isTestingAllLatencies.asStateFlow()

    private val _isFindingFastest = MutableStateFlow(false)
    val isFindingFastest: StateFlow<Boolean> = _isFindingFastest.asStateFlow()

    private val _cleanIpScanState = MutableStateFlow(CleanIpScanState())
    val cleanIpScanState: StateFlow<CleanIpScanState> = _cleanIpScanState.asStateFlow()
    private var cleanIpScanJob: Job? = null

    private val _tlsFragmentScanState = MutableStateFlow(TlsFragmentScanState())
    val tlsFragmentScanState: StateFlow<TlsFragmentScanState> = _tlsFragmentScanState.asStateFlow()
    private var tlsFragmentScanJob: Job? = null

    private val _autoDetectScanState = MutableStateFlow(AutoDetectScanState())
    val autoDetectScanState: StateFlow<AutoDetectScanState> = _autoDetectScanState.asStateFlow()
    private var autoDetectJob: Job? = null

    private val _speedTestState = MutableStateFlow(TunnelSpeedTestState())
    val speedTestState: StateFlow<TunnelSpeedTestState> = _speedTestState.asStateFlow()
    private var speedTestJob: Job? = null

    private val _geoLocation = MutableStateFlow<GeoLocationInfo?>(null)
    val geoLocation: StateFlow<GeoLocationInfo?> = _geoLocation.asStateFlow()

    private val _isTestingGeo = MutableStateFlow(false)
    val isTestingGeo: StateFlow<Boolean> = _isTestingGeo.asStateFlow()

    private val _geoError = MutableStateFlow<String?>(null)
    val geoError: StateFlow<String?> = _geoError.asStateFlow()

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _updateStatusMsg = MutableStateFlow<String?>(null)
    val updateStatusMsg: StateFlow<String?> = _updateStatusMsg.asStateFlow()

    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed.asStateFlow()

    private val _signupState = MutableStateFlow(SignupUiState())
    val signupState: StateFlow<SignupUiState> = _signupState.asStateFlow()

    private val _updatingSubscriptionId = MutableStateFlow<String?>(null)
    val updatingSubscriptionId: StateFlow<String?> = _updatingSubscriptionId.asStateFlow()

    @Volatile
    private var geoCache: GeoCacheState = GeoCacheState()
    private var lastAutoGeoConnectedSince: Long? = null

    init {
        viewModelScope.launch {
            geoCache = repo.loadGeoCache()
            val active = repo.getCurrentSettings().activeProfile
            val routeKey = TunnelDiagnostics.routeCacheKey(active)
            geoCache.byRoute[routeKey]?.let { cached ->
                if (_geoLocation.value == null) {
                    _geoLocation.value = cached
                }
            }
        }
        checkForUpdates(silent = true)
        registerNetworkMonitor()
        observeConnectionForAutoDiagnostics()
    }

    private fun isPhysicalInternetCapabilities(caps: NetworkCapabilities?): Boolean {
        if (caps == null) return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)
    }

    @Suppress("DEPRECATION")
    private fun checkPhysicalInternetAvailable(exclude: Network? = null): Boolean {
        val cm = connectivityManager ?: return false
        return runCatching {
            val found = mutableListOf<Network>()
            for (net in cm.allNetworks) {
                if (net == exclude) continue
                val caps = cm.getNetworkCapabilities(net)
                if (isPhysicalInternetCapabilities(caps)) {
                    found.add(net)
                }
            }
            synchronized(activePhysicalNetworks) {
                activePhysicalNetworks.clear()
                activePhysicalNetworks.addAll(found)
                activePhysicalNetworks.isNotEmpty()
            }
        }.getOrDefault(false)
    }

    fun refreshInternetState() {
        _isInternetAvailable.value = checkPhysicalInternetAvailable()
    }

    private fun registerNetworkMonitor() {
        val cm = connectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps == null || isPhysicalInternetCapabilities(caps)) {
                    val online = synchronized(activePhysicalNetworks) {
                        activePhysicalNetworks.add(network)
                        activePhysicalNetworks.isNotEmpty()
                    }
                    _isInternetAvailable.value = online
                }
            }

            override fun onLost(network: Network) {
                synchronized(activePhysicalNetworks) {
                    activePhysicalNetworks.remove(network)
                }
                _isInternetAvailable.value = checkPhysicalInternetAvailable(exclude = network)
            }

            override fun onUnavailable() {
                synchronized(activePhysicalNetworks) {
                    activePhysicalNetworks.clear()
                }
                _isInternetAvailable.value = false
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val online = synchronized(activePhysicalNetworks) {
                    if (isPhysicalInternetCapabilities(networkCapabilities)) {
                        activePhysicalNetworks.add(network)
                    } else {
                        activePhysicalNetworks.remove(network)
                    }
                    activePhysicalNetworks.isNotEmpty()
                }
                _isInternetAvailable.value = online
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, cb)
            networkCallback = cb
        }
        refreshInternetState()
    }

    override fun onCleared() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        super.onCleared()
    }

    private fun observeConnectionForAutoDiagnostics() {
        viewModelScope.launch {
            VpnStateStore.state.collect { state ->
                when (state) {
                    is VpnState.Connected -> {
                        val connectedSince = VpnStateStore.stats.value.connectedSinceMs ?: System.currentTimeMillis()
                        if (lastAutoGeoConnectedSince != connectedSince) {
                            lastAutoGeoConnectedSince = connectedSince
                            _realDelayError.value = null
                            // Immediately show cached country for this route if available
                            val routeKey = TunnelDiagnostics.routeCacheKey(settings.value.activeProfile)
                            geoCache.byRoute[routeKey]?.let { cached ->
                                _geoLocation.value = cached
                            }
                            delay(400L)
                            if (VpnStateStore.state.value is VpnState.Connected) {
                                testActiveProfileLatency()
                                testConnectionLocation()
                            }
                        }
                    }
                    is VpnState.Disconnected -> {
                        lastAutoGeoConnectedSince = null
                        _geoError.value = null
                        _realDelayError.value = null
                    }
                    else -> Unit
                }
            }
        }
    }

    fun selectProfile(profileId: String) {
        viewModelScope.launch { repo.setActiveProfile(profileId) }
    }

    fun saveProfile(profile: VpnProfile) {
        viewModelScope.launch { repo.saveProfile(profile, setActive = true) }
    }

    fun deleteProfile(profileId: String) {
        _configLatencies.update { it - profileId }
        viewModelScope.launch { repo.deleteProfile(profileId) }
    }

    fun setActiveProfileUseCleanIp(useCleanIp: Boolean, onSaved: () -> Unit = {}) {
        val active = settings.value.activeProfile ?: return
        viewModelScope.launch {
            repo.setProfileUseCleanIp(active.id, useCleanIp)
            onSaved()
        }
    }

    fun setActiveProfileProxyIp(
        proxyIp: String,
        proxyDomain: String? = null,
        onSaved: () -> Unit = {}
    ) {
        val active = settings.value.activeProfile ?: return
        viewModelScope.launch {
            repo.setProfileProxyIp(active.id, proxyIp, proxyDomain)
            onSaved()
        }
    }

    fun setActiveProfileNat64Prefix(
        nat64Prefix: String,
        onSaved: () -> Unit = {}
    ) {
        val active = settings.value.activeProfile ?: return
        viewModelScope.launch {
            repo.setProfileNat64Prefix(active.id, nat64Prefix)
            onSaved()
        }
    }

    fun importFromText(text: String, subscriptionId: String = ""): Int {
        val parsed = AmirConfigCodec.decodeMany(text)
        if (parsed.isEmpty()) return 0
        viewModelScope.launch { repo.importProfiles(parsed, subscriptionId = subscriptionId) }
        return parsed.size
    }

    fun saveSubscription(subscription: SubscriptionGroup) {
        viewModelScope.launch { repo.saveSubscription(subscription) }
    }

    fun deleteSubscription(subscriptionId: String, deleteProfiles: Boolean) {
        viewModelScope.launch { repo.deleteSubscription(subscriptionId, deleteProfiles = deleteProfiles) }
    }

    fun refreshSubscription(
        subscription: SubscriptionGroup,
        onComplete: (Result<Int>) -> Unit = {}
    ) {
        if (subscription.url.isBlank() || _updatingSubscriptionId.value != null) return
        val isFa = settings.value.lang == AppLang.FA
        _updatingSubscriptionId.value = subscription.id
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val safeUrl = CloudflareDeployer.validateRemoteScriptUrl(subscription.url, isFa)
                    val conn = (URL(safeUrl).openConnection() as HttpURLConnection)
                    val body = try {
                        conn.requestMethod = "GET"
                        conn.connectTimeout = 15_000
                        conn.readTimeout = 20_000
                        conn.instanceFollowRedirects = true
                        conn.setRequestProperty("User-Agent", "PalaNG-Android/3.0")
                        if (conn.responseCode !in 200..299) {
                            throw IllegalStateException("HTTP ${conn.responseCode}")
                        }
                        conn.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > 2 * 1024 * 1024) throw IllegalStateException("Subscription too large")
                                out.write(buf, 0, n)
                            }
                            out.toByteArray().toString(Charsets.UTF_8)
                        }
                    } finally {
                        conn.disconnect()
                    }
                    val decodedDirect = AmirConfigCodec.decodeMany(body)
                    val profiles = if (decodedDirect.isNotEmpty()) {
                        decodedDirect
                    } else {
                        val b64 = runCatching {
                            String(android.util.Base64.decode(body.trim(), android.util.Base64.DEFAULT), Charsets.UTF_8)
                        }.getOrDefault("")
                        AmirConfigCodec.decodeMany(b64)
                    }
                    if (profiles.isEmpty()) {
                        throw IllegalStateException(
                            if (isFa) "هیچ کانفیگ معتبری در لینک اشتراک یافت نشد."
                            else "No valid AMIR/AMIR2 configs found in subscription."
                        )
                    }
                    repo.replaceSubscriptionProfiles(
                        subscription = subscription.copy(lastUpdatedMs = System.currentTimeMillis()),
                        profiles = profiles
                    )
                    profiles.size
                }
            }
            _updatingSubscriptionId.value = null
            result.fold(
                onSuccess = { count ->
                    VpnStateStore.log(LogLevel.SUCCESS, "SUB", "${subscription.name}: $count configs updated")
                },
                onFailure = { err ->
                    VpnStateStore.log(LogLevel.ERROR, "SUB", "${subscription.name}: ${err.message}")
                }
            )
            onComplete(result)
        }
    }

    fun setTunnelMode(mode: TunnelMode, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setTunnelMode(mode)
            onSaved()
        }
    }

    fun setLocalPorts(socksPort: Int, httpPort: Int, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setLocalPorts(socksPort, httpPort)
            onSaved()
        }
    }

    fun setAllowLan(allowLan: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setAllowLan(allowLan)
            onSaved()
        }
    }

    fun setBypassIran(bypassIran: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setBypassIran(bypassIran)
            onSaved()
        }
    }

    fun setAutoReconnect(autoReconnect: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setAutoReconnect(autoReconnect)
            onSaved()
        }
    }

    fun setAutoFailover(autoFailover: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setAutoFailover(autoFailover)
            onSaved()
        }
    }

    fun setUpstreamProxy(config: UpstreamProxyConfig, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setUpstreamProxy(config)
            onSaved()
        }
    }

    fun setUpstreamProxyEnabled(enabled: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setUpstreamProxyEnabled(enabled)
            onSaved()
        }
    }

    fun setTlsFragment(config: TlsFragmentConfig, onSaved: () -> Unit = {}) {
        val norm = config.normalized()
        viewModelScope.launch {
            repo.setTlsFragment(norm)
            VpnStateStore.log(
                LogLevel.INFO,
                "FRAGMENT",
                if (norm.enabled) "TLS Fragment enabled: ${norm.summaryText}" else "TLS Fragment disabled"
            )
            onSaved()
        }
    }

    fun setTlsFragmentEnabled(enabled: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setTlsFragmentEnabled(enabled)
            VpnStateStore.log(
                LogLevel.INFO,
                "FRAGMENT",
                if (enabled) "TLS Fragment enabled" else "TLS Fragment disabled"
            )
            onSaved()
        }
    }

    fun setWebCamouflage(config: WebCamouflageConfig, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            AntiDpiAutoDetector.clearCache()
            repo.setWebCamouflage(config)
            VpnStateStore.log(
                LogLevel.INFO,
                "WEBSIM",
                if (config.enabled) "Phantom Anti-DPI enabled: ${config.summaryBadgeText()}"
                else "Phantom Anti-DPI disabled"
            )
            onSaved()
        }
    }

    fun setWebCamouflageEnabled(enabled: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setWebCamouflageEnabled(enabled)
            VpnStateStore.log(
                LogLevel.INFO,
                "WEBSIM",
                if (enabled) "Phantom Anti-DPI enabled" else "Phantom Anti-DPI disabled"
            )
            onSaved()
        }
    }

    fun startAntiDpiAutoDetect(
        autoApply: Boolean = true,
        onApplied: (AutoDetectProbeResult) -> Unit = {}
    ) {
        if (_autoDetectScanState.value.isScanning) return
        val activeProfile = settings.value.activeProfile
        if (activeProfile == null) {
            _autoDetectScanState.value = AutoDetectScanState(
                isScanning = false,
                statusNote = "no_profile"
            )
            return
        }
        val upstream = settings.value.upstreamProxy
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        autoDetectJob?.cancel()
        autoDetectJob = viewModelScope.launch {
            try {
                val winner = withContext(Dispatchers.IO) {
                    AntiDpiAutoDetector.detectBestStrategy(
                        profile = activeProfile,
                        upstreamProxy = upstream,
                        isCancelled = { cancelled.get() },
                        onProgress = { progressState ->
                            _autoDetectScanState.value = progressState
                        }
                    )
                }
                if (autoApply && winner != null && !cancelled.get()) {
                    repo.setWebCamouflage(winner.webCamouflage)
                    repo.setTlsFragment(winner.tlsFragment)
                    AntiDpiAutoDetector.cacheWinner(activeProfile.id, winner)
                    VpnStateStore.setDetectedModeLabel("${winner.labelEn} (${winner.compactSummary()})")
                    _autoDetectScanState.update {
                        it.copy(
                            isScanning = false,
                            winner = winner,
                            statusNote = "auto_applied"
                        )
                    }
                    onApplied(winner)
                } else if (winner == null) {
                    _autoDetectScanState.update {
                        it.copy(
                            isScanning = false,
                            statusNote = "none_reachable"
                        )
                    }
                }
            } catch (_: CancellationException) {
                cancelled.set(true)
                _autoDetectScanState.update { it.copy(isScanning = false) }
            } catch (e: Exception) {
                _autoDetectScanState.update {
                    it.copy(isScanning = false, statusNote = e.message ?: "error")
                }
            }
        }
    }

    fun stopAntiDpiAutoDetect() {
        autoDetectJob?.cancel()
        autoDetectJob = null
        _autoDetectScanState.update { it.copy(isScanning = false) }
    }

    fun applyAutoDetectResult(
        result: AutoDetectProbeResult,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repo.setWebCamouflage(result.webCamouflage)
            repo.setTlsFragment(result.tlsFragment)
            settings.value.activeProfile?.id?.let { pid ->
                AntiDpiAutoDetector.cacheWinner(pid, result)
            }
            VpnStateStore.setDetectedModeLabel("${result.labelEn} (${result.compactSummary()})")
            VpnStateStore.log(
                LogLevel.SUCCESS,
                "AUTO",
                "Applied Speed Auto-Detect strategy: ${result.labelEn} (${result.compactSummary()})"
            )
            onSaved()
        }
    }

    fun runTunnelSpeedTest() {
        if (_speedTestState.value.isRunning) return
        val activeProfile = settings.value.activeProfile ?: return
        val connectedSocksPort = (vpnState.value as? VpnState.Connected)
            ?.socksEndpoint
            ?.substringAfterLast(':')
            ?.toIntOrNull()
        val upstream = settings.value.upstreamProxy
        val tlsFrag = settings.value.tlsFragment
        val webCamo = settings.value.webCamouflage
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)

        speedTestJob?.cancel()
        speedTestJob = viewModelScope.launch {
            _speedTestState.value = TunnelSpeedTestState(
                isRunning = true,
                stage = SpeedTestStage.PING,
                result = null,
                error = null
            )
            try {
                val res = withContext(Dispatchers.IO) {
                    TunnelSpeedTester.runSpeedTest(
                        profile = activeProfile,
                        connectedSocksPort = connectedSocksPort,
                        upstreamProxy = upstream,
                        tlsFragment = tlsFrag,
                        webCamouflage = webCamo,
                        isCancelled = { cancelled.get() },
                        onStage = { stage, partial ->
                            _speedTestState.update { current ->
                                current.copy(
                                    isRunning = stage != SpeedTestStage.DONE,
                                    stage = stage,
                                    result = partial ?: current.result
                                )
                            }
                        }
                    )
                }
                res.fold(
                    onSuccess = { finalRes ->
                        finalRes.pingMs?.let { p ->
                            VpnStateStore.updatePing(p, finalRes.routeLabel)
                        }
                        _speedTestState.value = TunnelSpeedTestState(
                            isRunning = false,
                            stage = SpeedTestStage.DONE,
                            result = finalRes,
                            error = null
                        )
                        VpnStateStore.log(
                            LogLevel.SUCCESS,
                            "SPEED",
                            "${activeProfile.name}: ${finalRes.pingMs ?: 0}ms • ↓${finalRes.formattedDownload()} • ↑${finalRes.formattedUpload()} (${finalRes.routeLabel})"
                        )
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Speed test failed"
                        _speedTestState.update {
                            it.copy(
                                isRunning = false,
                                stage = SpeedTestStage.IDLE,
                                error = msg
                            )
                        }
                        VpnStateStore.log(LogLevel.ERROR, "SPEED", "${activeProfile.name}: $msg")
                    }
                )
            } catch (_: CancellationException) {
                cancelled.set(true)
                _speedTestState.update { it.copy(isRunning = false, stage = SpeedTestStage.IDLE) }
            }
        }
    }

    fun stopTunnelSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = null
        _speedTestState.update { it.copy(isRunning = false, stage = SpeedTestStage.IDLE) }
    }

    fun startTlsFragmentScan(
        autoApplyFastest: Boolean = true,
        onAutoApplied: (TlsFragmentProbe) -> Unit = {}
    ) {
        if (_tlsFragmentScanState.value.isScanning) return
        val activeProfile = settings.value.activeProfile
        val upstream = settings.value.upstreamProxy
        val (dialHost, sniHost) = TlsFragmentScanner.resolveTarget(activeProfile)
        val targetDisplay = if (dialHost.equals(sniHost, ignoreCase = true)) {
            sniHost
        } else {
            "$dialHost ($sniHost)"
        }
        val total = TlsFragmentScanner.DEFAULT_CANDIDATES.size
        tlsFragmentScanJob?.cancel()
        tlsFragmentScanJob = viewModelScope.launch {
            _tlsFragmentScanState.value = TlsFragmentScanState(
                isScanning = true,
                testedCount = 0,
                totalTarget = total,
                targetHost = targetDisplay,
                results = emptyList(),
                autoApplied = null,
                error = null
            )
            try {
                val outcome = TlsFragmentScanner.scanFragmentsWithDiagnostics(
                    activeProfile = activeProfile,
                    upstreamProxy = upstream,
                    concurrency = 4,
                    timeoutMs = 5_500
                ) { tested, totalCount, found ->
                    _tlsFragmentScanState.value = TlsFragmentScanState(
                        isScanning = true,
                        testedCount = tested,
                        totalTarget = totalCount,
                        targetHost = targetDisplay,
                        results = found,
                        autoApplied = null,
                        error = null
                    )
                }
                val results = outcome.probes
                val fastest = results.firstOrNull()
                if (autoApplyFastest && fastest != null) {
                    val appliedConfig = fastest.config.copy(enabled = true).normalized()
                    repo.setTlsFragment(appliedConfig)
                    _tlsFragmentScanState.update {
                        it.copy(
                            isScanning = false,
                            results = results,
                            autoApplied = fastest,
                            error = null
                        )
                    }
                    VpnStateStore.log(
                        LogLevel.SUCCESS,
                        "FRAGMENT",
                        "Auto-applied fastest TLS Fragment: ${appliedConfig.summaryText} (${fastest.latencyMs}ms)"
                    )
                    onAutoApplied(fastest)
                } else {
                    _tlsFragmentScanState.update {
                        it.copy(
                            isScanning = false,
                            results = results,
                            error = outcome.lastError
                        )
                    }
                    if (results.isEmpty() && outcome.lastError != null) {
                        VpnStateStore.log(
                            LogLevel.WARN,
                            "FRAGMENT",
                            "TLS Fragment scan found 0 working presets (${outcome.lastError})"
                        )
                    } else {
                        VpnStateStore.log(
                            LogLevel.SUCCESS,
                            "FRAGMENT",
                            "TLS Fragment scan finished: ${results.size} working" +
                                (fastest?.let { " (best: ${it.label} @ ${it.latencyMs}ms)" }.orEmpty())
                        )
                    }
                }
            } catch (_: CancellationException) {
                _tlsFragmentScanState.update { it.copy(isScanning = false) }
            } catch (e: Exception) {
                _tlsFragmentScanState.update {
                    it.copy(isScanning = false, error = e.message ?: "Scan failed")
                }
            }
        }
    }

    fun stopTlsFragmentScan() {
        tlsFragmentScanJob?.cancel()
        tlsFragmentScanJob = null
        _tlsFragmentScanState.update { it.copy(isScanning = false) }
    }

    fun setPerAppProxy(mode: PerAppMode, packages: Set<String>, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setPerAppProxy(mode, packages)
            onSaved()
        }
    }

    fun exportBackupJson(onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { repo.exportBackupJson() }
            }
            onResult(res)
        }
    }

    fun importBackupJson(rawJson: String, onResult: (Result<BackupRestoreSummary>) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repo.importBackupJson(rawJson)
            }
            res.onSuccess { summary ->
                _configLatencies.value = emptyMap()
                VpnStateStore.log(
                    LogLevel.SUCCESS,
                    "BACKUP",
                    "Restored ${summary.profileCount} configs & ${summary.subscriptionCount} groups"
                )
            }
            onResult(res)
        }
    }

    fun startCleanIpScan() {
        if (_cleanIpScanState.value.isScanning) return
        val sni = settings.value.activeProfile?.workerHost?.takeIf { it.isNotBlank() } ?: "speed.cloudflare.com"
        cleanIpScanJob?.cancel()
        cleanIpScanJob = viewModelScope.launch {
            _cleanIpScanState.value = CleanIpScanState(
                isScanning = true,
                testedCount = 0,
                totalTarget = 36,
                results = emptyList(),
                error = null
            )
            try {
                val results = CleanIpScanner.scanCleanIps(
                    sniHost = sni,
                    totalCandidates = 36,
                    concurrency = 8,
                    timeoutMs = 2_000
                ) { tested, total, found ->
                    _cleanIpScanState.value = CleanIpScanState(
                        isScanning = true,
                        testedCount = tested,
                        totalTarget = total,
                        results = found,
                        error = null
                    )
                }
                _cleanIpScanState.update {
                    it.copy(
                        isScanning = false,
                        results = results
                    )
                }
                VpnStateStore.log(
                    LogLevel.SUCCESS,
                    "SCAN",
                    "Clean IP scan finished: ${results.size} reachable" +
                        (results.firstOrNull()?.let { " (best: ${it.ip} @ ${it.latencyMs}ms)" }.orEmpty())
                )
            } catch (_: CancellationException) {
                _cleanIpScanState.update { it.copy(isScanning = false) }
            } catch (e: Exception) {
                _cleanIpScanState.update {
                    it.copy(isScanning = false, error = e.message ?: "Scan failed")
                }
            }
        }
    }

    fun stopCleanIpScan() {
        cleanIpScanJob?.cancel()
        cleanIpScanJob = null
        _cleanIpScanState.update { it.copy(isScanning = false) }
    }

    fun applyCleanIpToActive(cleanIp: String, onSaved: () -> Unit = {}) {
        val active = settings.value.activeProfile ?: return
        viewModelScope.launch {
            repo.applyCleanIp(cleanIp, targetProfileIds = setOf(active.id))
            VpnStateStore.log(LogLevel.INFO, "CLEANIP", "Applied Clean IP $cleanIp to ${active.name}")
            onSaved()
        }
    }

    fun applyCleanIpToAll(cleanIp: String, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.applyCleanIp(cleanIp, targetProfileIds = null)
            VpnStateStore.log(LogLevel.INFO, "CLEANIP", "Applied Clean IP $cleanIp to all configs")
            onSaved()
        }
    }

    fun cycleTheme() {
        val next = when (settings.value.themePref) {
            ThemePref.SYSTEM -> ThemePref.DARK
            ThemePref.DARK -> ThemePref.LIGHT
            ThemePref.LIGHT -> ThemePref.SYSTEM
        }
        viewModelScope.launch { repo.setTheme(next) }
    }

    fun setThemePref(pref: ThemePref) {
        viewModelScope.launch { repo.setTheme(pref) }
    }

    fun setColorTheme(colorTheme: AppColorTheme) {
        viewModelScope.launch { repo.setColorTheme(colorTheme) }
    }

    fun toggleLang() {
        val next = if (settings.value.lang == AppLang.FA) AppLang.EN else AppLang.FA
        viewModelScope.launch { repo.setLang(next) }
    }

    fun testActiveProfileLatency() {
        val profile = settings.value.activeProfile ?: return
        if (_isPinging.value) return
        _isPinging.value = true
        _realDelayError.value = null
        _configLatencies.update { it + (profile.id to ConfigLatencyState.Testing) }
        val connectedSocksPort = (vpnState.value as? VpnState.Connected)
            ?.socksEndpoint
            ?.substringAfterLast(':')
            ?.toIntOrNull()
        val upstream = settings.value.upstreamProxy
        val tlsFrag = settings.value.tlsFragment
        val webCamo = settings.value.webCamouflage
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                TunnelDiagnostics.measureRealDelay(
                    profile = profile,
                    connectedSocksPort = connectedSocksPort,
                    upstreamProxy = upstream,
                    tlsFragment = tlsFrag,
                    webCamouflage = webCamo
                )
            }
            result.fold(
                onSuccess = { res ->
                    _realDelayError.value = null
                    VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                    _configLatencies.update { it + (profile.id to ConfigLatencyState.Success(res.latencyMs)) }
                    VpnStateStore.log(
                        LogLevel.SUCCESS,
                        "DELAY",
                        "${profile.name}: ${res.latencyMs}ms (${TunnelDiagnostics.REAL_DELAY_URL} via ${res.endpoint})"
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: "Real delay failed"
                    _realDelayError.value = msg
                    _configLatencies.update { it + (profile.id to ConfigLatencyState.Failed(msg)) }
                    VpnStateStore.log(LogLevel.ERROR, "DELAY", "${profile.name}: $msg")
                }
            )
            _isPinging.value = false
        }
    }

    fun testConfigRealDelay(profile: VpnProfile) {
        if (_configLatencies.value[profile.id] is ConfigLatencyState.Testing) return
        _configLatencies.update { it + (profile.id to ConfigLatencyState.Testing) }
        val connectedSocksPort = if (settings.value.activeProfile?.id == profile.id) {
            (vpnState.value as? VpnState.Connected)
                ?.socksEndpoint
                ?.substringAfterLast(':')
                ?.toIntOrNull()
        } else {
            null
        }
        val upstream = settings.value.upstreamProxy
        val tlsFrag = settings.value.tlsFragment
        val webCamo = settings.value.webCamouflage
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                TunnelDiagnostics.measureRealDelay(
                    profile = profile,
                    connectedSocksPort = connectedSocksPort,
                    upstreamProxy = upstream,
                    tlsFragment = tlsFrag,
                    webCamouflage = webCamo
                )
            }
            result.fold(
                onSuccess = { res ->
                    _configLatencies.update { it + (profile.id to ConfigLatencyState.Success(res.latencyMs)) }
                    if (settings.value.activeProfile?.id == profile.id) {
                        _realDelayError.value = null
                        VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                    }
                    VpnStateStore.log(
                        LogLevel.SUCCESS,
                        "DELAY",
                        "${profile.name}: ${res.latencyMs}ms (${TunnelDiagnostics.REAL_DELAY_URL} via ${res.endpoint})"
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: "Failed"
                    _configLatencies.update { it + (profile.id to ConfigLatencyState.Failed(msg)) }
                    VpnStateStore.log(LogLevel.ERROR, "DELAY", "${profile.name}: $msg")
                }
            )
        }
    }

    fun testAllConfigsRealDelay(
        targetProfiles: List<VpnProfile>? = null,
        onComplete: (sortedWorkingCount: Int) -> Unit = {}
    ) {
        val list = (targetProfiles ?: settings.value.profiles).ifEmpty { return }
        if (_isTestingAllLatencies.value) return
        _isTestingAllLatencies.value = true
        _configLatencies.update { current ->
            current + list.associate { it.id to ConfigLatencyState.Testing }
        }
        val upstream = settings.value.upstreamProxy
        val tlsFrag = settings.value.tlsFragment
        val webCamo = settings.value.webCamouflage
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            coroutineScope {
                list.map { profile ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val result = TunnelDiagnostics.measureRealDelay(
                                profile = profile,
                                connectedSocksPort = null,
                                upstreamProxy = upstream,
                                tlsFragment = tlsFrag,
                                webCamouflage = webCamo
                            )
                            result.fold(
                                onSuccess = { res ->
                                    _configLatencies.update {
                                        it + (profile.id to ConfigLatencyState.Success(res.latencyMs))
                                    }
                                    if (settings.value.activeProfile?.id == profile.id) {
                                        _realDelayError.value = null
                                        VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                                    }
                                    VpnStateStore.log(
                                        LogLevel.SUCCESS,
                                        "DELAY",
                                        "${profile.name}: ${res.latencyMs}ms (${res.endpoint})"
                                    )
                                },
                                onFailure = { err ->
                                    val msg = err.message ?: "Failed"
                                    _configLatencies.update {
                                        it + (profile.id to ConfigLatencyState.Failed(msg))
                                    }
                                    VpnStateStore.log(LogLevel.WARN, "DELAY", "${profile.name}: $msg")
                                }
                            )
                        }
                    }
                }.awaitAll()
            }
            val workingCount = sortProfilesByMeasuredLatency()
            _isTestingAllLatencies.value = false
            onComplete(workingCount)
        }
    }

    private suspend fun sortProfilesByMeasuredLatency(): Int {
        val currentProfiles = settings.value.profiles
        if (currentProfiles.isEmpty()) return 0
        val latencyMap = _configLatencies.value
        val sorted = sortProfilesByLatency(currentProfiles, latencyMap)
        repo.reorderProfiles(sorted.map { it.id })
        return sorted.count { latencyMap[it.id] is ConfigLatencyState.Success }
    }

    fun removeFailedConfigs(
        scopeProfileIds: Set<String>? = null,
        onRemoved: (Int) -> Unit = {}
    ) {
        val latencyMap = _configLatencies.value
        val failedIds = settings.value.profiles
            .asSequence()
            .filter { scopeProfileIds == null || it.id in scopeProfileIds }
            .filter { latencyMap[it.id] is ConfigLatencyState.Failed }
            .map { it.id }
            .toSet()
        if (failedIds.isEmpty()) {
            onRemoved(0)
            return
        }
        _configLatencies.update { current -> current - failedIds }
        viewModelScope.launch {
            repo.deleteProfiles(failedIds)
            VpnStateStore.log(LogLevel.INFO, "CONFIG", "Removed ${failedIds.size} failed config(s)")
            onRemoved(failedIds.size)
        }
    }

    fun findAndSelectFastestConfig(
        targetProfiles: List<VpnProfile>,
        onResult: (VpnProfile?) -> Unit
    ) {
        if (targetProfiles.isEmpty() || _isFindingFastest.value) return
        val cachedBest = targetProfiles
            .mapNotNull { p ->
                val state = _configLatencies.value[p.id] as? ConfigLatencyState.Success
                if (state != null) p to state.latencyMs else null
            }
            .minByOrNull { it.second }
            ?.first

        if (cachedBest != null) {
            viewModelScope.launch {
                repo.setActiveProfile(cachedBest.id)
                onResult(cachedBest)
            }
            return
        }

        _isFindingFastest.value = true
        _isTestingAllLatencies.value = true
        _configLatencies.update { current ->
            current + targetProfiles.associate { it.id to ConfigLatencyState.Testing }
        }
        val upstream = settings.value.upstreamProxy
        val tlsFrag = settings.value.tlsFragment
        val webCamo = settings.value.webCamouflage
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            coroutineScope {
                targetProfiles.map { profile ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val result = TunnelDiagnostics.measureRealDelay(
                                profile = profile,
                                connectedSocksPort = null,
                                upstreamProxy = upstream,
                                tlsFragment = tlsFrag,
                                webCamouflage = webCamo
                            )
                            result.fold(
                                onSuccess = { res ->
                                    _configLatencies.update {
                                        it + (profile.id to ConfigLatencyState.Success(res.latencyMs))
                                    }
                                },
                                onFailure = { err ->
                                    _configLatencies.update {
                                        it + (profile.id to ConfigLatencyState.Failed(err.message ?: "Failed"))
                                    }
                                }
                            )
                        }
                    }
                }.awaitAll()
            }
            sortProfilesByMeasuredLatency()
            val best = targetProfiles
                .mapNotNull { p ->
                    val state = _configLatencies.value[p.id] as? ConfigLatencyState.Success
                    if (state != null) p to state.latencyMs else null
                }
                .minByOrNull { it.second }
                ?.first
            if (best != null) {
                repo.setActiveProfile(best.id)
            }
            _isTestingAllLatencies.value = false
            _isFindingFastest.value = false
            onResult(best)
        }
    }

    companion object {
        fun sortProfilesByLatency(
            profiles: List<VpnProfile>,
            latencies: Map<String, ConfigLatencyState>
        ): List<VpnProfile> = profiles.sortedWith(
            compareBy<VpnProfile> { profile ->
                when (latencies[profile.id]) {
                    is ConfigLatencyState.Success -> 0
                    ConfigLatencyState.Testing -> 1
                    ConfigLatencyState.Idle, null -> 2
                    is ConfigLatencyState.Failed -> 3
                }
            }.thenBy { profile ->
                (latencies[profile.id] as? ConfigLatencyState.Success)?.latencyMs ?: Long.MAX_VALUE
            }
        )
    }

    fun testConnectionLocation() {
        if (_isTestingGeo.value) return
        val connectedState = vpnState.value as? VpnState.Connected
        val connectedSocksPort = connectedState?.socksEndpoint
            ?.substringAfterLast(':')
            ?.toIntOrNull()
        val activeProfile = settings.value.activeProfile
        if (connectedSocksPort == null && activeProfile == null) return

        _isTestingGeo.value = true
        _geoError.value = null
        viewModelScope.launch {
            if (geoCache.byIp.isEmpty() && geoCache.byRoute.isEmpty()) {
                geoCache = repo.loadGeoCache()
            }
            val currentCache = geoCache
            var updatedCache: GeoCacheState? = null
            val result = withContext(Dispatchers.IO) {
                TunnelDiagnostics.resolveLocationWithCache(
                    activeProfile = activeProfile,
                    connectedSocksPort = connectedSocksPort,
                    cache = currentCache,
                    onCacheUpdated = { next ->
                        geoCache = next
                        updatedCache = next
                    }
                )
            }
            updatedCache?.let { toSave ->
                repo.saveGeoCache(toSave)
            }
            result.fold(
                onSuccess = { outcome ->
                    val info = outcome.info
                    _geoLocation.value = info
                    _geoError.value = null
                    val cityPart = if (info.city.isNotBlank()) ", ${info.city}" else ""
                    val secondaryPart = info.secondary?.let { sec ->
                        val coloTag = if (sec.colo.isNotBlank()) " [${sec.colo}]" else ""
                        " -> ${sec.flagEmoji} ${sec.countryNameEn}$coloTag (${sec.ip})"
                    }.orEmpty()
                    val prefix = if (outcome.fromCache) "Cache hit (IP unchanged): " else ""
                    VpnStateStore.log(
                        LogLevel.SUCCESS,
                        "GEO",
                        "$prefix${info.flagEmoji} ${info.countryNameEn}$cityPart (${info.ip})$secondaryPart"
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: "GeoIP lookup failed"
                    _geoError.value = msg
                    VpnStateStore.log(LogLevel.WARN, "GEO", msg)
                }
            )
            _isTestingGeo.value = false
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_isCheckingUpdate.value) return
        _isCheckingUpdate.value = true
        if (!silent) {
            _updateStatusMsg.value = null
            _updateDismissed.value = false
        }
        viewModelScope.launch {
            val res = UpdateChecker.checkForUpdate()
            res.fold(
                onSuccess = { info ->
                    _availableUpdate.value = info
                    if (!silent && info == null) {
                        _updateStatusMsg.value = "up_to_date"
                    }
                },
                onFailure = { err ->
                    if (!silent) {
                        _updateStatusMsg.value = err.message ?: "Update check failed"
                    }
                }
            )
            _isCheckingUpdate.value = false
        }
    }

    fun dismissUpdateBanner() {
        _updateDismissed.value = true
    }

    fun clearLogs() {
        VpnStateStore.clearLogs()
    }

    fun acknowledgeSignupNotice() {
        _signupState.update { it.copy(noticeAcknowledged = true) }
    }

    fun updateSignupToken(token: String) {
        _signupState.update { current ->
            val changed = current.token.trim() != token.trim()
            current.copy(
                token = token,
                verifiedAccount = if (changed) null else current.verifiedAccount,
                selectedAccountId = if (changed) "" else current.selectedAccountId,
                errorMessage = null
            )
        }
    }

    fun selectSignupAccount(accountId: String) {
        _signupState.update { it.copy(selectedAccountId = accountId) }
    }

    fun selectSignupPreset(preset: DeployPreset) {
        _signupState.update { current ->
            val nextUrl = if (preset.usesBundledWorkerScript) {
                ""
            } else {
                CloudflareDeployer.PRESET_URLS[preset] ?: current.workerUrl
            }
            val curAuth = current.authValue.trim()
            val nextAuth = when (preset) {
                DeployPreset.AMIR2, DeployPreset.AMIR2_1, DeployPreset.AMIR4, DeployPreset.RFTP_V1 -> {
                    if (curAuth.isEmpty() || curAuth.contains('-')) CloudflareDeployer.DEFAULT_AMIR2_SECRET else curAuth
                }
                DeployPreset.AMIR1, DeployPreset.CUSTOM -> {
                    if (curAuth.isEmpty() || curAuth.all { it.isDigit() }) UUID.randomUUID().toString() else curAuth
                }
            }
            current.copy(
                preset = preset,
                workerUrl = nextUrl,
                authValue = nextAuth,
                errorMessage = null
            )
        }
    }

    fun updateSignupWorkerName(name: String) {
        _signupState.update { it.copy(workerName = name, errorMessage = null) }
    }

    fun updateSignupWorkerUrl(url: String) {
        _signupState.update { it.copy(workerUrl = url, errorMessage = null) }
    }

    fun updateSignupAuthValue(value: String) {
        _signupState.update { it.copy(authValue = value, errorMessage = null) }
    }

    fun generateSignupUuid() {
        _signupState.update { it.copy(authValue = UUID.randomUUID().toString(), errorMessage = null) }
    }

    fun updateSignupProxyIp(ip: String) {
        _signupState.update { it.copy(proxyIp = ip, errorMessage = null) }
    }

    fun updateSignupNat64Prefix(prefix: String) {
        _signupState.update { it.copy(nat64Prefix = prefix, errorMessage = null) }
    }

    fun selectSignupAzureRegion(code: String) {
        _signupState.update { it.copy(azureRegion = code, errorMessage = null) }
    }

    fun updateSignupCustomAzureRegion(code: String) {
        _signupState.update { it.copy(customAzureRegion = code, errorMessage = null) }
    }

    fun verifyCloudflareToken(overrideToken: String? = null) {
        if (_signupState.value.isVerifying || _signupState.value.isDeploying) return
        val tokenToUse = (overrideToken ?: _signupState.value.token).trim()
        val isFa = settings.value.lang == AppLang.FA
        _signupState.update {
            it.copy(
                token = if (overrideToken != null) overrideToken else it.token,
                isVerifying = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                CloudflareDeployer.verifyToken(tokenToUse, isFa)
            }
            res.fold(
                onSuccess = { acc ->
                    _signupState.update {
                        it.copy(
                            isVerifying = false,
                            verifiedAccount = acc,
                            selectedAccountId = acc.accountId,
                            errorMessage = null
                        )
                    }
                    VpnStateStore.log(LogLevel.SUCCESS, "DEPLOY", "Cloudflare account verified: ${acc.accountName}")
                },
                onFailure = { err ->
                    _signupState.update {
                        it.copy(
                            isVerifying = false,
                            verifiedAccount = null,
                            errorMessage = err.message ?: if (isFa) "خطا در تایید توکن" else "Token verification failed"
                        )
                    }
                }
            )
        }
    }

    fun deployCloudflareWorker() {
        val snap = _signupState.value
        if (snap.isDeploying || snap.isVerifying) return
        val isFa = settings.value.lang == AppLang.FA
        _signupState.update {
            it.copy(
                isDeploying = true,
                deployStage = DeployStage.VERIFYING_TOKEN,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                CloudflareDeployer.deployWorker(
                    token = snap.token,
                    preferredAccountId = snap.selectedAccountId,
                    preset = snap.preset,
                    workerName = snap.workerName,
                    workerUrl = snap.workerUrl,
                    authValue = snap.authValue,
                    proxyIp = snap.proxyIp,
                    azureRegion = snap.effectiveAzureRegion,
                    isFa = isFa,
                    nat64Prefix = if (snap.preset.supportsWorkerNat64) snap.nat64Prefix else "",
                    onStage = { stage ->
                        _signupState.update { it.copy(deployStage = stage) }
                    }
                )
            }
            res.fold(
                onSuccess = { deployRes ->
                    // Automatically add deployed config into a brand-new Subscription category and activate it
                    val newSubName = "Cloudflare • ${deployRes.workerName}"
                    val newSub = SubscriptionGroup(
                        id = UUID.randomUUID().toString(),
                        name = newSubName,
                        url = "",
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                    val decodedProfile = AmirConfigCodec.decode(deployRes.configKey).getOrNull()
                    if (decodedProfile != null) {
                        repo.createSubscriptionWithProfiles(
                            subscription = newSub,
                            profiles = listOf(decodedProfile),
                            setActive = true
                        )
                    }

                    _signupState.update { current ->
                        val verified = current.verifiedAccount ?: VerifiedAccount(
                            accountId = deployRes.accountId,
                            accountName = "Cloudflare",
                            tokenStatus = "active"
                        )
                        current.copy(
                            isDeploying = false,
                            deployStage = null,
                            verifiedAccount = verified,
                            selectedAccountId = deployRes.accountId,
                            workerName = deployRes.workerName,
                            authValue = deployRes.authValue,
                            errorMessage = null,
                            deployResult = deployRes,
                            savedSubscriptionId = if (decodedProfile != null) newSub.id else null,
                            savedSubscriptionName = if (decodedProfile != null) newSubName else null
                        )
                    }
                    VpnStateStore.log(
                        LogLevel.SUCCESS,
                        "DEPLOY",
                        "Worker '${deployRes.workerName}' deployed (${deployRes.preset.id}, ${deployRes.placement}) -> Subscription '$newSubName'"
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: if (isFa) "خطا در دیپلوی ورکر" else "Deploy failed"
                    _signupState.update {
                        it.copy(
                            isDeploying = false,
                            deployStage = null,
                            errorMessage = msg
                        )
                    }
                    VpnStateStore.log(LogLevel.ERROR, "DEPLOY", msg)
                }
            )
        }
    }
}
