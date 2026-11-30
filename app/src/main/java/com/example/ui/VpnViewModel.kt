package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StoredSettings
import com.example.data.VpnPrefsRepo
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AppColorTheme
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.ConfigLatencyState
import com.example.model.GeoCacheState
import com.example.model.GeoLocationInfo
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PerAppMode
import com.example.model.ThemePref
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.util.UpdateChecker
import com.example.vpn.TunnelDiagnostics
import kotlinx.coroutines.Dispatchers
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

    fun importFromText(text: String): Int {
        val parsed = AmirConfigCodec.decodeMany(text)
        if (parsed.isEmpty()) return 0
        viewModelScope.launch { repo.importProfiles(parsed) }
        return parsed.size
    }

    fun setTunnelMode(mode: TunnelMode) {
        viewModelScope.launch { repo.setTunnelMode(mode) }
    }

    fun setPerAppProxy(mode: PerAppMode, packages: Set<String>) {
        viewModelScope.launch { repo.setPerAppProxy(mode, packages) }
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
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                TunnelDiagnostics.measureRealDelay(
                    profile = profile,
                    connectedSocksPort = connectedSocksPort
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
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                TunnelDiagnostics.measureRealDelay(
                    profile = profile,
                    connectedSocksPort = connectedSocksPort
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

    fun testAllConfigsRealDelay() {
        val list = settings.value.profiles
        if (list.isEmpty() || _isTestingAllLatencies.value) return
        _isTestingAllLatencies.value = true
        _configLatencies.update { current ->
            current + list.associate { it.id to ConfigLatencyState.Testing }
        }
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            coroutineScope {
                list.map { profile ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val result = TunnelDiagnostics.measureRealDelay(
                                profile = profile,
                                connectedSocksPort = null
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
            _isTestingAllLatencies.value = false
        }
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
}
