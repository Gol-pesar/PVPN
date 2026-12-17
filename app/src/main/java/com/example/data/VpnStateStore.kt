package com.example.data

import com.example.model.AntiDpiStats
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.VpnState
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

object VpnStateStore {
    private const val MAX_LOGS = 200

    private val _state = MutableStateFlow<VpnState>(VpnState.Disconnected)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(VpnStats())
    val stats: StateFlow<VpnStats> = _stats.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val rxCounter = AtomicLong(0L)
    private val txCounter = AtomicLong(0L)
    private val prevRx = AtomicLong(0L)
    private val prevTx = AtomicLong(0L)
    private val activeTunnels = AtomicInteger(0)
    private val totalTunnels = AtomicLong(0L)
    private val hedgedWins = AtomicLong(0L)
    private val sniSplits = AtomicLong(0L)
    private val ipv6Escapes = AtomicLong(0L)
    private val quarantinedIps = AtomicLong(0L)
    private val coverSessions = AtomicLong(0L)
    @Volatile
    private var detectedModeLabel: String = ""
    private val logSeq = AtomicLong(1L)

    private fun currentAntiDpiSnapshot(): AntiDpiStats = AntiDpiStats(
        hedgedWins = hedgedWins.get(),
        sniSplits = sniSplits.get(),
        ipv6Escapes = ipv6Escapes.get(),
        quarantinedIps = quarantinedIps.get(),
        coverSessions = coverSessions.get(),
        detectedModeLabel = detectedModeLabel
    )

    fun setState(newState: VpnState) {
        _state.value = newState
        if (newState is VpnState.Connected) {
            val now = System.currentTimeMillis()
            _stats.update {
                it.copy(
                    connectedSinceMs = it.connectedSinceMs ?: now,
                    activeRoute = newState.routeLabel
                )
            }
        } else if (newState is VpnState.Disconnected) {
            _stats.update { it.copy(connectedSinceMs = null, rxBps = 0L, txBps = 0L, activeTunnels = 0) }
        }
    }

    fun resetSessionCounters() {
        rxCounter.set(0L)
        txCounter.set(0L)
        prevRx.set(0L)
        prevTx.set(0L)
        activeTunnels.set(0)
        totalTunnels.set(0L)
        hedgedWins.set(0L)
        sniSplits.set(0L)
        ipv6Escapes.set(0L)
        quarantinedIps.set(0L)
        coverSessions.set(0L)
        _stats.update {
            it.copy(
                rxBytes = 0L,
                txBytes = 0L,
                rxBps = 0L,
                txBps = 0L,
                activeTunnels = 0,
                totalTunnels = 0L,
                connectedSinceMs = System.currentTimeMillis(),
                antiDpi = currentAntiDpiSnapshot()
            )
        }
    }

    fun setDetectedModeLabel(label: String) {
        detectedModeLabel = label
        _stats.update { it.copy(antiDpi = currentAntiDpiSnapshot()) }
    }

    fun recordHedgedWin() {
        hedgedWins.incrementAndGet()
    }

    fun recordSniSplit() {
        sniSplits.incrementAndGet()
    }

    fun recordIpv6Escape() {
        ipv6Escapes.incrementAndGet()
    }

    fun recordIpQuarantine() {
        quarantinedIps.incrementAndGet()
        _stats.update { it.copy(antiDpi = currentAntiDpiSnapshot()) }
    }

    fun recordCoverSession() {
        coverSessions.incrementAndGet()
    }

    fun addRx(bytes: Long) {
        if (bytes > 0L) rxCounter.addAndGet(bytes)
    }

    fun addTx(bytes: Long) {
        if (bytes > 0L) txCounter.addAndGet(bytes)
    }

    fun onTunnelOpened(routeLabel: String) {
        val active = activeTunnels.incrementAndGet()
        val total = totalTunnels.incrementAndGet()
        _stats.update {
            it.copy(activeTunnels = active, totalTunnels = total, activeRoute = routeLabel)
        }
    }

    fun onTunnelClosed() {
        val active = activeTunnels.decrementAndGet().coerceAtLeast(0)
        _stats.update { it.copy(activeTunnels = active) }
    }

    fun updatePing(latencyMs: Long, routeLabel: String) {
        _stats.update { it.copy(lastPingMs = latencyMs, activeRoute = routeLabel) }
    }

    fun tickSpeedSample() {
        val rx = rxCounter.get()
        val tx = txCounter.get()
        val rxDelta = (rx - prevRx.getAndSet(rx)).coerceAtLeast(0L)
        val txDelta = (tx - prevTx.getAndSet(tx)).coerceAtLeast(0L)
        _stats.update {
            it.copy(
                rxBytes = rx,
                txBytes = tx,
                rxBps = rxDelta,
                txBps = txDelta,
                activeTunnels = activeTunnels.get().coerceAtLeast(0),
                totalTunnels = totalTunnels.get(),
                antiDpi = currentAntiDpiSnapshot()
            )
        }
    }

    fun syncNativeStats(
        rxBytes: Long,
        txBytes: Long,
        activeTunnelsCount: Int,
        totalTunnelsCount: Long
    ) {
        val safeRx = rxBytes.coerceAtLeast(0L)
        val safeTx = txBytes.coerceAtLeast(0L)
        val safeActive = activeTunnelsCount.coerceAtLeast(0)
        val safeTotal = totalTunnelsCount.coerceAtLeast(0L)
        rxCounter.set(safeRx)
        txCounter.set(safeTx)
        activeTunnels.set(safeActive)
        totalTunnels.set(safeTotal)
        val rxDelta = (safeRx - prevRx.getAndSet(safeRx)).coerceAtLeast(0L)
        val txDelta = (safeTx - prevTx.getAndSet(safeTx)).coerceAtLeast(0L)
        _stats.update {
            it.copy(
                rxBytes = safeRx,
                txBytes = safeTx,
                rxBps = rxDelta,
                txBps = txDelta,
                activeTunnels = safeActive,
                totalTunnels = safeTotal
            )
        }
    }

    fun log(level: LogLevel, tag: String, message: String) {
        val timeText = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = LogEntry(
            id = logSeq.getAndIncrement(),
            timeText = timeText,
            level = level,
            tag = tag,
            message = message
        )
        _logs.update { current ->
            val next = ArrayList<LogEntry>(minOf(current.size + 1, MAX_LOGS))
            next.add(entry)
            val copyCount = minOf(current.size, MAX_LOGS - 1)
            for (i in 0 until copyCount) {
                next.add(current[i])
            }
            next
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
