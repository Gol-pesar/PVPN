package com.example.model

enum class TunnelMode(val id: String) {
    VPN_AND_SOCKS5("vpn_and_socks5"),
    SOCKS5_ONLY("socks5_only");

    companion object {
        fun fromId(id: String?): TunnelMode =
            entries.firstOrNull { it.id == id } ?: VPN_AND_SOCKS5
    }
}

enum class AppLanguage(val code: String) {
    PERSIAN("fa"),
    ENGLISH("en");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: PERSIAN
    }
}

enum class AppThemeMode(val id: String) {
    LIGHT("light"),
    DARK("dark"),
    SYSTEM("system");

    companion object {
        fun fromId(id: String?): AppThemeMode =
            entries.firstOrNull { it.id == id } ?: LIGHT
    }
}

data class VpnProfile(
    val id: String,
    val name: String,
    val uuid: String,
    val workerHost: String,
    val workerUrl: String,
    val cleanIp: String,
    val useCleanIp: Boolean = true,
    val subprotocol: String = DEFAULT_SUBPROTO,
    val socksPort: Int = DEFAULT_SOCKS_PORT,
    val dnsServer: String = DEFAULT_DNS_SERVER
) {
    companion object {
        const val PROTOCOL_NAME = "AMIR"
        const val DEFAULT_ID = "amir-default"
        const val DEFAULT_UUID = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        const val DEFAULT_WORKER_HOST = "twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev"
        const val DEFAULT_WORKER_URL = "wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/"
        const val DEFAULT_CLEAN_IP = "172.67.70.244"
        const val DEFAULT_SUBPROTO = "chat.v2"
        const val DEFAULT_SOCKS_PORT = 40446
        const val DEFAULT_DNS_SERVER = "8.8.8.8"

        val DEFAULT = VpnProfile(
            id = DEFAULT_ID,
            name = "AMIR Default",
            uuid = DEFAULT_UUID,
            workerHost = DEFAULT_WORKER_HOST,
            workerUrl = DEFAULT_WORKER_URL,
            cleanIp = DEFAULT_CLEAN_IP,
            useCleanIp = true,
            subprotocol = DEFAULT_SUBPROTO,
            socksPort = DEFAULT_SOCKS_PORT,
            dnsServer = DEFAULT_DNS_SERVER
        )
    }
}

sealed interface VpnConnectionState {
    data object Disconnected : VpnConnectionState
    data class Connecting(val profileName: String, val mode: TunnelMode) : VpnConnectionState
    data class Connected(
        val profileName: String,
        val mode: TunnelMode,
        val socksEndpoint: String,
        val routeLabel: String
    ) : VpnConnectionState
    data class Error(val message: String) : VpnConnectionState
}

data class VpnStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val rxSpeedBps: Long = 0L,
    val txSpeedBps: Long = 0L,
    val activeTunnels: Int = 0,
    val totalTunnelsOpened: Int = 0,
    val connectedAtMillis: Long = 0L,
    val lastRouteUsed: String = "",
    val lastPingMs: Long? = null
)

enum class LogLevel {
    INFO,
    SUCCESS,
    WARN,
    ERROR
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

data class PingResult(
    val latencyMs: Long,
    val viaCleanIp: Boolean,
    val endpoint: String
)
