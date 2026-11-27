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

enum class PerAppProxyMode(val id: String) {
    ALL("all"),
    BYPASS_SELECTED("bypass_selected"),
    ONLY_SELECTED("only_selected");

    companion object {
        fun fromId(id: String?): PerAppProxyMode =
            entries.firstOrNull { it.id == id } ?: ALL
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
        const val DEFAULT_SUBPROTO = "chat.v2"
        const val DEFAULT_SOCKS_PORT = 40446
        const val DEFAULT_DNS_SERVER = "8.8.8.8"
    }
}

data class AppUpdateInfo(
    val latestVersion: String,
    val tagName: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?
)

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
