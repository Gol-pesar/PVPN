package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StoredSettings
import com.example.data.VpnPrefsRepo
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PerAppMode
import com.example.model.ThemePref
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.util.UpdateChecker
import com.example.vpn.AmirProtocol
import com.example.vpn.DirectAmirDialer
import com.example.vpn.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _updateStatusMsg = MutableStateFlow<String?>(null)
    val updateStatusMsg: StateFlow<String?> = _updateStatusMsg.asStateFlow()

    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed.asStateFlow()

    init {
        checkForUpdates(silent = true)
    }

    fun selectProfile(profileId: String) {
        viewModelScope.launch { repo.setActiveProfile(profileId) }
    }

    fun saveProfile(profile: VpnProfile) {
        viewModelScope.launch { repo.saveProfile(profile, setActive = true) }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch { repo.deleteProfile(profileId) }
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
            ThemePref.LIGHT -> ThemePref.DARK
            ThemePref.DARK -> ThemePref.LIGHT
            ThemePref.SYSTEM -> ThemePref.DARK
        }
        viewModelScope.launch { repo.setTheme(next) }
    }

    fun toggleLang() {
        val next = if (settings.value.lang == AppLang.FA) AppLang.EN else AppLang.FA
        viewModelScope.launch { repo.setLang(next) }
    }

    fun testActiveProfileLatency() {
        val profile = settings.value.activeProfile ?: return
        if (_isPinging.value) return
        _isPinging.value = true
        viewModelScope.launch {
            if (RustCoreBridge.isAvailable) {
                val cleanIps = profile.cleanIpList
                val routeLabel = if (profile.useCleanIp && cleanIps.isNotEmpty()) {
                    val ipSummary = if (cleanIps.size > 1) "${cleanIps.size} Clean IPs" else cleanIps.first()
                    "$ipSummary (Rust)"
                } else {
                    "${profile.workerHost} (Rust)"
                }
                val ms = withContext(Dispatchers.IO) {
                    runCatching {
                        RustCoreBridge.nativePing(
                            vpnService = null,
                            uuid = profile.uuid,
                            workerHost = profile.workerHost,
                            workerUrl = profile.workerUrl,
                            cleanIp = profile.cleanIp,
                            useCleanIp = profile.useCleanIp,
                            subprotocol = profile.subprotocol
                        )
                    }.getOrDefault(-1L)
                }
                if (ms >= 0L) {
                    VpnStateStore.updatePing(ms, routeLabel)
                    VpnStateStore.log(LogLevel.SUCCESS, "RUST", "Ping ${ms}ms via $routeLabel")
                } else {
                    VpnStateStore.log(LogLevel.ERROR, "RUST", "Rust AMIR ping failed")
                }
            } else {
                val result = withContext(Dispatchers.IO) {
                    DirectAmirDialer().measureLatency(profile)
                }
                result.fold(
                    onSuccess = { res ->
                        VpnStateStore.updatePing(res.latencyMs, res.endpoint)
                        VpnStateStore.log(LogLevel.SUCCESS, "PING", "${res.latencyMs}ms via ${res.endpoint}")
                    },
                    onFailure = { err ->
                        VpnStateStore.log(LogLevel.ERROR, "PING", err.message ?: "Ping failed")
                    }
                )
            }
            _isPinging.value = false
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
