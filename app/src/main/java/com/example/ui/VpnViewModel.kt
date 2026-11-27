package com.example.ui

import android.app.Application
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StoredVpnSettings
import com.example.data.VpnPreferencesRepository
import com.example.data.VpnRuntimeStore
import com.example.model.AmirConfigCodec
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.AppUpdateInfo
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PerAppProxyMode
import com.example.model.TunnelMode
import com.example.model.VpnConnectionState
import com.example.model.VpnProfile
import com.example.model.VpnStats
import com.example.util.UpdateChecker
import com.example.vpn.WorkerTunnelClient
import com.example.vpn.WorkerVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UpdateUiState(
    val availableUpdate: AppUpdateInfo? = null,
    val isChecking: Boolean = false,
    val bannerDismissed: Boolean = false
)

data class VpnUiState(
    val settings: StoredVpnSettings = StoredVpnSettings(),
    val connectionState: VpnConnectionState = VpnConnectionState.Disconnected,
    val stats: VpnStats = VpnStats(),
    val logs: List<LogEntry> = emptyList(),
    val isTestingPing: Boolean = false,
    val pingError: String? = null,
    val updateState: UpdateUiState = UpdateUiState()
) {
    val activeProfile: VpnProfile? get() = settings.activeProfile
    val isConnected: Boolean get() = connectionState is VpnConnectionState.Connected
    val isConnecting: Boolean get() = connectionState is VpnConnectionState.Connecting
}

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = VpnPreferencesRepository(application.applicationContext)
    private val pingClient = WorkerTunnelClient()

    private val _isTestingPing = MutableStateFlow(false)
    private val _pingError = MutableStateFlow<String?>(null)
    private val _updateState = MutableStateFlow(UpdateUiState())

    val uiState: StateFlow<VpnUiState> = combine(
        repository.settingsFlow,
        VpnRuntimeStore.connectionState,
        VpnRuntimeStore.stats,
        VpnRuntimeStore.logs,
        combine(_isTestingPing, _pingError, _updateState) { testing, err, upd -> Triple(testing, err, upd) }
    ) { settings, connState, stats, logs, aux ->
        VpnUiState(
            settings = settings,
            connectionState = connState,
            stats = stats,
            logs = logs,
            isTestingPing = aux.first,
            pingError = aux.second,
            updateState = aux.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VpnUiState()
    )

    init {
        checkForUpdates(onManualResult = null)
    }

    fun startVpnService(context: Context, mode: TunnelMode) {
        val intent = WorkerVpnService.createConnectIntent(context, mode)
        ContextCompat.startForegroundService(context, intent)
    }

    fun disconnectVpn(context: Context) {
        val intent = WorkerVpnService.createDisconnectIntent(context)
        context.startService(intent)
    }

    fun onVpnPermissionDenied(message: String) {
        VpnRuntimeStore.log(LogLevel.WARN, "PERM", message)
        VpnRuntimeStore.setConnectionState(VpnConnectionState.Error(message))
    }

    fun selectProfile(profileId: String) {
        viewModelScope.launch {
            repository.selectProfile(profileId)
        }
    }

    fun saveProfile(profile: VpnProfile) {
        viewModelScope.launch {
            repository.saveProfile(profile)
            VpnRuntimeStore.log(LogLevel.INFO, "AMIR", "Saved profile: ${profile.name}")
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            repository.deleteProfile(profileId)
        }
    }

    fun setTunnelMode(mode: TunnelMode) {
        viewModelScope.launch {
            repository.setTunnelMode(mode)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            repository.setLanguage(language)
        }
    }

    fun setThemeMode(themeMode: AppThemeMode) {
        viewModelScope.launch {
            repository.setThemeMode(themeMode)
        }
    }

    fun toggleLightDark(isCurrentlyDark: Boolean) {
        setThemeMode(if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
    }

    fun setPerAppProxy(mode: PerAppProxyMode, packages: Set<String>) {
        val selfPkg = getApplication<Application>().packageName
        val sanitized = packages.filter { it.isNotBlank() && it != selfPkg }.toSet()
        viewModelScope.launch {
            repository.setPerAppProxy(mode, sanitized)
            VpnRuntimeStore.log(
                LogLevel.INFO,
                "PER-APP",
                "Updated Per-App Proxy: ${mode.name} (${sanitized.size} app(s)) • Self-bypass always ON"
            )
        }
    }

    fun exportAmirConfig(profile: VpnProfile): String = AmirConfigCodec.encode(profile)

    fun importAmirConfigText(rawText: String): Int {
        val imported = AmirConfigCodec.decodeMany(rawText)
        if (imported.isEmpty()) return 0
        viewModelScope.launch {
            repository.addProfiles(imported)
            VpnRuntimeStore.log(
                LogLevel.SUCCESS,
                "AMIR",
                "Imported ${imported.size} AMIR config(s): ${imported.joinToString { it.name }}"
            )
        }
        return imported.size
    }

    fun dismissUpdateBanner() {
        _updateState.value = _updateState.value.copy(bannerDismissed = true)
    }

    /**
     * Checks https://github.com/Gol-pesar/PVPN/releases for newer versions.
     * Callback receives: Result<AppUpdateInfo?> (null inside success means already up to date).
     */
    fun checkForUpdates(onManualResult: ((Result<AppUpdateInfo?>) -> Unit)?) {
        if (_updateState.value.isChecking) return
        viewModelScope.launch(Dispatchers.IO) {
            _updateState.value = _updateState.value.copy(isChecking = true)
            val result = UpdateChecker.checkForUpdate()
            result.onSuccess { info ->
                if (info != null) {
                    _updateState.value = UpdateUiState(
                        availableUpdate = info,
                        isChecking = false,
                        bannerDismissed = false
                    )
                    VpnRuntimeStore.log(
                        LogLevel.INFO,
                        "UPDATE",
                        "New version available on GitHub: ${info.tagName}"
                    )
                } else {
                    _updateState.value = _updateState.value.copy(
                        availableUpdate = null,
                        isChecking = false
                    )
                }
            }.onFailure { err ->
                _updateState.value = _updateState.value.copy(isChecking = false)
                if (onManualResult != null) {
                    VpnRuntimeStore.log(LogLevel.WARN, "UPDATE", "Update check failed: ${err.message}")
                }
            }
            if (onManualResult != null) {
                launch(Dispatchers.Main) {
                    onManualResult(result)
                }
            }
        }
    }

    fun runLatencyTest() {
        if (_isTestingPing.value) return
        val profile = uiState.value.activeProfile ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _isTestingPing.value = true
            _pingError.value = null
            VpnRuntimeStore.log(
                LogLevel.INFO,
                "PING",
                "Testing AMIR handshake -> ${profile.workerHost} (Clean IP: ${if (profile.useCleanIp) profile.cleanIp else "off"})"
            )
            val result = pingClient.measureLatency(profile)
            result.fold(
                onSuccess = { res ->
                    VpnRuntimeStore.updatePing(res.latencyMs, res.endpoint)
                    VpnRuntimeStore.log(
                        LogLevel.SUCCESS,
                        "PING",
                        "AMIR ACK verified in ${res.latencyMs}ms via ${res.endpoint}"
                    )
                },
                onFailure = { err ->
                    val errMsg = err.message ?: "Ping failed"
                    _pingError.value = errMsg
                    VpnRuntimeStore.log(LogLevel.ERROR, "PING", errMsg)
                }
            )
            _isTestingPing.value = false
        }
    }

    fun clearLogs() {
        VpnRuntimeStore.clearLogs()
    }

    override fun onCleared() {
        super.onCleared()
        pingClient.shutdown()
    }
}
