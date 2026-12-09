package com.example.vpn

import com.example.model.TunnelMode
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Result of checking local SOCKS5 and HTTP proxy ports before binding.
 */
sealed interface PortCheckResult {
    data object Available : PortCheckResult

    data class Conflict(
        val busySocksPort: Int?,
        val busyHttpPort: Int?,
        val suggestedSocksPort: Int,
        val suggestedHttpPort: Int
    ) : PortCheckResult
}

/**
 * Pending user-confirmation prompt shown whenever the configured default/custom
 * SOCKS5 or HTTP port is currently occupied by another process.
 */
data class PortConflictPrompt(
    val busySocksPort: Int?,
    val busyHttpPort: Int?,
    val suggestedSocksPort: Int,
    val suggestedHttpPort: Int,
    val targetMode: TunnelMode?,
    val isRestart: Boolean,
    val connectAfterSave: Boolean
)

/**
 * Probes local TCP port availability safely before launching proxy listeners.
 * Never mutates user settings silently — callers use [PortCheckResult.Conflict]
 * to ask the user for explicit permission before switching ports.
 */
object LocalPortChecker {
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    fun isValidPort(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    /**
     * Checks whether [port] can be bound without conflicting with another process.
     * Always verifies loopback (`127.0.0.1`), and also checks wildcard (`0.0.0.0`) when [allowLan] is true.
     */
    fun isPortAvailable(port: Int, allowLan: Boolean): Boolean {
        if (!isValidPort(port)) return false
        if (!canBind("127.0.0.1", port)) return false
        if (allowLan && !canBind("0.0.0.0", port)) return false
        return true
    }

    private fun canBind(host: String, port: Int): Boolean {
        return try {
            ServerSocket().use { ss ->
                // Match Socks5ProxyServer/HttpProxyServer (SO_REUSEADDR=true) so closed TIME_WAIT
                // sockets left after VPN disconnect do NOT falsely report the port as busy, while
                // any actively LISTENING socket on Linux/Android still fails bind() reliably.
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(InetAddress.getByName(host), port), 1)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Finds the first available port starting near [preferredStart], avoiding any port in [exclude].
     */
    fun findAvailablePort(
        preferredStart: Int,
        allowLan: Boolean,
        exclude: Set<Int> = emptySet()
    ): Int {
        val base = preferredStart.coerceIn(MIN_PORT, MAX_PORT)
        for (offset in 0..200) {
            val candidate = base + offset
            if (candidate <= MAX_PORT && candidate !in exclude && isPortAvailable(candidate, allowLan)) {
                return candidate
            }
        }
        // Fallback: ask the OS for an ephemeral port and verify it is not excluded.
        repeat(8) {
            val ephemeral = runCatching {
                ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            }.getOrNull()
            if (ephemeral != null && ephemeral in MIN_PORT..MAX_PORT && ephemeral !in exclude) {
                return ephemeral
            }
        }
        return if (base + 2 <= MAX_PORT && (base + 2) !in exclude) base + 2 else (base - 2).coerceAtLeast(MIN_PORT)
    }

    /**
     * Checks both [socksPort] and [httpPort] while ignoring ports currently held by our own
     * active [WorkerVpnService] instance ([ownBoundPorts]).
     */
    fun checkPorts(
        socksPort: Int,
        httpPort: Int,
        allowLan: Boolean,
        ownBoundPorts: Set<Int> = emptySet()
    ): PortCheckResult {
        val socksBusy = socksPort !in ownBoundPorts && !isPortAvailable(socksPort, allowLan)
        val httpBusy = httpPort !in ownBoundPorts && !isPortAvailable(httpPort, allowLan)
        if (!socksBusy && !httpBusy) {
            return PortCheckResult.Available
        }

        val reserved = LinkedHashSet<Int>()
        if (!socksBusy) reserved.add(socksPort)
        if (!httpBusy) reserved.add(httpPort)

        val suggestedSocks = if (socksBusy) {
            findAvailablePort(
                preferredStart = if (socksPort + 2 <= MAX_PORT) socksPort + 2 else MIN_PORT,
                allowLan = allowLan,
                exclude = reserved + httpPort
            )
        } else {
            socksPort
        }
        reserved.add(suggestedSocks)

        val suggestedHttp = if (httpBusy) {
            findAvailablePort(
                preferredStart = if (httpPort + 2 <= MAX_PORT) httpPort + 2 else MIN_PORT,
                allowLan = allowLan,
                exclude = reserved + socksPort
            )
        } else {
            httpPort
        }

        return PortCheckResult.Conflict(
            busySocksPort = if (socksBusy) socksPort else null,
            busyHttpPort = if (httpBusy) httpPort else null,
            suggestedSocksPort = suggestedSocks,
            suggestedHttpPort = suggestedHttp
        )
    }
}
