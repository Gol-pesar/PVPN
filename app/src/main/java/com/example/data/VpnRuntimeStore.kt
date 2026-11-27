package com.example.data

import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.VpnConnectionState
import com.example.model.VpnStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object VpnRuntimeStore {
    private const val MAX_LOGS = 250

    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _stats = MutableStateFlow(VpnStats())
    val stats: StateFlow<VpnStats> = _stats.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val rxCounter = AtomicLong(0L)
    private val txCounter = AtomicLong(0L)
    private val activeTunnelsCounter = AtomicInteger(0)
    private val totalTunnelsCounter = AtomicInteger(0)
    private val logIdSeq = AtomicLong(1L)

    @Volatile
    private var prevRxBytes = 0L

    @Volatile
    private var prevTxBytes = 0L

    fun setConnectionState(state: VpnConnectionState) {
        _connectionState.value = state
    }

    fun resetSessionCounters() {
        rxCounter.set(0L)
        txCounter.set(0L)
        prevRxBytes = 0L
        prevTxBytes = 0L
        activeTunnelsCounter.set(0)
        totalTunnelsCounter.set(0)
        val now = System.currentTimeMillis()
        _stats.update { current ->
            VpnStats(
                connectedAtMillis = now,
                lastPingMs = current.lastPingMs
            )
        }
    }

    fun clearSessionTiming() {
        activeTunnelsCounter.set(0)
        _stats.update {
            it.copy(
                rxSpeedBps = 0L,
                txSpeedBps = 0L,
                activeTunnels = 0,
                connectedAtMillis = 0L
            )
        }
    }

    fun addRxBytes(bytes: Long) {
        if (bytes > 0L) {
            rxCounter.addAndGet(bytes)
        }
    }

    fun addTxBytes(bytes: Long) {
        if (bytes > 0L) {
            txCounter.addAndGet(bytes)
        }
    }

    fun onTunnelOpened(routeLabel: String) {
        val active = activeTunnelsCounter.incrementAndGet()
        val total = totalTunnelsCounter.incrementAndGet()
        _stats.update {
            it.copy(
                activeTunnels = active,
                totalTunnelsOpened = total,
                lastRouteUsed = routeLabel
            )
        }
    }

    fun onTunnelClosed() {
        val active = activeTunnelsCounter.decrementAndGet().coerceAtLeast(0)
        _stats.update { it.copy(activeTunnels = active) }
    }

    fun tickSpeedSample() {
        val currentRx = rxCounter.get()
        val currentTx = txCounter.get()
        val rxDelta = (currentRx - prevRxBytes).coerceAtLeast(0L)
        val txDelta = (currentTx - prevTxBytes).coerceAtLeast(0L)
        prevRxBytes = currentRx
        prevTxBytes = currentTx

        _stats.update {
            it.copy(
                rxBytes = currentRx,
                txBytes = currentTx,
                rxSpeedBps = rxDelta,
                txSpeedBps = txDelta,
                activeTunnels = activeTunnelsCounter.get().coerceAtLeast(0),
                totalTunnelsOpened = totalTunnelsCounter.get()
            )
        }
    }

    fun updatePing(latencyMs: Long?, routeLabel: String? = null) {
        _stats.update {
            it.copy(
                lastPingMs = latencyMs,
                lastRouteUsed = routeLabel ?: it.lastRouteUsed
            )
        }
    }

    fun log(level: LogLevel, tag: String, message: String) {
        val formatter = SimpleDateFormat("HH:mm:ss", Locale.US)
        val entry = LogEntry(
            id = logIdSeq.getAndIncrement(),
            timestamp = formatter.format(Date()),
            level = level,
            tag = tag,
            message = message
        )
        _logs.update { current ->
            val updated = current + entry
            if (updated.size > MAX_LOGS) updated.takeLast(MAX_LOGS) else updated
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
