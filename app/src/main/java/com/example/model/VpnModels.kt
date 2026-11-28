package com.example.model

import java.util.UUID

enum class TunnelMode(val id: String) {
    VPN_AND_SOCKS5("vpn_and_socks5"),
    SOCKS5_ONLY("socks5_only");

    companion object {
        fun fromId(id: String?): TunnelMode = entries.firstOrNull { it.id == id } ?: VPN_AND_SOCKS5
    }
}

enum class PerAppMode(val id: String) {
    ALL("all"),
    BYPASS_SELECTED("bypass_selected"),
    ONLY_SELECTED("only_selected");

    companion object {
        fun fromId(id: String?): PerAppMode = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class ThemePref(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromId(id: String?): ThemePref = entries.firstOrNull { it.id == id } ?: LIGHT
    }
}

enum class AppLang(val id: String) {
    FA("fa"),
    EN("en");

    companion object {
        fun fromId(id: String?): AppLang = entries.firstOrNull { it.id == id } ?: FA
    }
}

data class VpnProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val uuid: String,
    val workerHost: String,
    val workerUrl: String,
    val cleanIp: String,
    val useCleanIp: Boolean = true,
    val socksPort: Int = DEFAULT_SOCKS_PORT,
    val subprotocol: String = DEFAULT_SUBPROTO,
    val dnsServer: String = DEFAULT_DNS
) {
    val cleanIpList: List<String>
        get() = cleanIp.split(',', ';', '\n', '\r', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    val subprotocolList: List<String>
        get() = subprotocol.split(',', ';', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { DEFAULT_SUBPROTOS }

    companion object {
        const val DEFAULT_SOCKS_PORT = 40446
        val DEFAULT_CLEAN_IPS = listOf(
            "172.67.70.244",
            "104.16.132.229",
            "104.17.70.14",
            "188.114.96.1"
        )
        val DEFAULT_SUBPROTOS = listOf("chat.v2", "chat", "superchat", "echo")
        val DEFAULT_CLEAN_IP = DEFAULT_CLEAN_IPS.joinToString(", ")
        val DEFAULT_SUBPROTO = DEFAULT_SUBPROTOS.joinToString(", ")
        const val DEFAULT_DNS = "1.1.1.1"

        val DEFAULT_FROM_SPEC = VpnProfile(
            id = "palang-default-amir",
            name = "PalaNG Main",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev",
            workerUrl = "wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/",
            cleanIp = DEFAULT_CLEAN_IP,
            useCleanIp = true,
            socksPort = DEFAULT_SOCKS_PORT,
            subprotocol = DEFAULT_SUBPROTO,
            dnsServer = DEFAULT_DNS
        )
    }
}

sealed interface VpnState {
    data object Disconnected : VpnState
    data class Connecting(val profileName: String, val mode: TunnelMode) : VpnState
    data class Connected(
        val profileName: String,
        val mode: TunnelMode,
        val socksEndpoint: String,
        val routeLabel: String
    ) : VpnState
    data class Error(val message: String) : VpnState
}

enum class LogLevel { INFO, SUCCESS, WARN, ERROR }

data class LogEntry(
    val id: Long,
    val timeText: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

data class PingResult(
    val latencyMs: Long,
    val viaCleanIp: Boolean,
    val endpoint: String
)

data class VpnStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val rxBps: Long = 0L,
    val txBps: Long = 0L,
    val activeTunnels: Int = 0,
    val totalTunnels: Long = 0L,
    val connectedSinceMs: Long? = null,
    val lastPingMs: Long? = null,
    val activeRoute: String = ""
)

data class AppUpdateInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?
)
