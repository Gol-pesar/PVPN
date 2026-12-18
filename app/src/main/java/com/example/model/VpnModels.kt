package com.example.model

import java.util.UUID

enum class AmirProtocolType(val id: String, val displayName: String) {
    AMIR("amir", "AMIR"),
    AMIR2("amir2", "AMIR2"),
    AMIR2_1("amir2.1", "AMIR2.1"),
    AMIR4("amir4", "AMIR4"),
    RFTP_V1("rftp1", "RFTPv1");

    val isV2Family: Boolean
        get() = this == AMIR2 || this == AMIR2_1 || this == AMIR4

    val isRftpV1: Boolean
        get() = this == RFTP_V1

    val supportsProxyIp: Boolean
        get() = isV2Family || isRftpV1

    companion object {
        fun fromId(id: String?): AmirProtocolType {
            return when (id?.trim()?.lowercase().orEmpty()) {
                "rftp", "rftp1", "rftpv1", "rftp-v1", "rftp_v1" -> RFTP_V1
                "amir4", "amir-4", "amir_4" -> AMIR4
                "amir2.1", "amir21", "amir2_1", "amir2-1" -> AMIR2_1
                "amir2" -> AMIR2
                else -> AMIR
            }
        }
    }
}

data class Nat64Preset(
    val prefix: String,
    val labelEn: String,
    val labelFa: String,
    val shortLabelEn: String,
    val shortLabelFa: String,
    val flagEmoji: String
) {
    fun displayLabel(lang: AppLang): String = if (lang == AppLang.FA) labelFa else labelEn
    fun shortLabel(lang: AppLang): String = if (lang == AppLang.FA) shortLabelFa else shortLabelEn
}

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
        fun fromId(id: String?): ThemePref = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class AppColorTheme(val id: String) {
    PUMPKIN("pumpkin"),
    EMERALD("emerald"),
    COBALT("cobalt"),
    CRIMSON("crimson"),
    AMETHYST("amethyst");

    companion object {
        fun fromId(id: String?): AppColorTheme =
            entries.firstOrNull { it.id == id } ?: PUMPKIN
    }
}

enum class AppLang(val id: String) {
    FA("fa"),
    EN("en");

    companion object {
        fun fromId(id: String?): AppLang = entries.firstOrNull { it.id == id } ?: FA
    }
}

enum class UpstreamProxyType(val id: String, val displayName: String) {
    HTTP("http", "HTTP"),
    SOCKS5("socks5", "SOCKS5");

    companion object {
        fun fromId(id: String?): UpstreamProxyType =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: HTTP
    }
}

data class UpstreamProxyConfig(
    val enabled: Boolean = false,
    val type: UpstreamProxyType = UpstreamProxyType.HTTP,
    val host: String = "",
    val port: Int = DEFAULT_HTTP_UPSTREAM_PORT,
    val username: String = "",
    val password: String = ""
) {
    val isUsable: Boolean
        get() = enabled && host.trim().isNotEmpty() && port in 1..65535

    val endpointSummary: String
        get() = "${type.id}://${host.trim()}:$port"

    companion object {
        const val DEFAULT_HTTP_UPSTREAM_PORT = 8080
        const val DEFAULT_SOCKS_UPSTREAM_PORT = 1080
    }
}

data class SubscriptionGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String = "",
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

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
    val dnsServer: String = DEFAULT_DNS,
    val protocol: AmirProtocolType = AmirProtocolType.AMIR,
    val proxyIp: String = "",
    val proxyDomain: String = DEFAULT_PROXY_DOMAIN,
    val nat64Prefix: String = "",
    val subscriptionId: String = ""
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
        const val DEFAULT_HTTP_PORT = 40445
        const val DEFAULT_SOCKS_PORT = 40446
        const val DEFAULT_PROXY_DOMAIN = "Bpb.yousef.isegaro.com"
        const val DEFAULT_NAT64_PREFIX = "2a02:898:146:64::"
        val NAT64_PRESETS = listOf(
            Nat64Preset(
                prefix = "2a02:898:146:64::",
                labelEn = "Netherland NAT64 (/96)",
                labelFa = "هلند NAT64 (/96)",
                shortLabelEn = "NL NAT64",
                shortLabelFa = "هلند NAT64",
                flagEmoji = "🇳🇱"
            ),
            Nat64Preset(
                prefix = "2602:fc59:b0:64::",
                labelEn = "USA NAT64 #1 (/96)",
                labelFa = "آمریکا NAT64 #1 (/96)",
                shortLabelEn = "US #1",
                shortLabelFa = "آمریکا ۱",
                flagEmoji = "🇺🇸"
            ),
            Nat64Preset(
                prefix = "2602:fc59:11:64::",
                labelEn = "USA NAT64 #2 (/96)",
                labelFa = "آمریکا NAT64 #2 (/96)",
                shortLabelEn = "US #2",
                shortLabelFa = "آمریکا ۲",
                flagEmoji = "🇺🇸"
            )
        )

        fun findNat64Preset(prefix: String): Nat64Preset? {
            val norm = prefix.trim().removeSuffix("/96").removeSuffix("/96").trim()
            if (norm.isEmpty()) return null
            return NAT64_PRESETS.firstOrNull { it.prefix.equals(norm, ignoreCase = true) }
        }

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
        const val LEGACY_DEFAULT_ID = "palang-default-amir"
    }
}

data class Amir2CountryGroup(
    val countryCode: String,
    val countryNameEn: String,
    val countryNameFa: String,
    val flagEmoji: String,
    val ips: List<String>
) {
    fun displayCountry(lang: AppLang): String =
        if (lang == AppLang.FA) countryNameFa.ifBlank { countryNameEn } else countryNameEn.ifBlank { countryNameFa }
}

data class Amir2ProxyProbe(
    val ip: String,
    val latencyMs: Double?
)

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

sealed interface ConfigLatencyState {
    data object Idle : ConfigLatencyState
    data object Testing : ConfigLatencyState
    data class Success(val latencyMs: Long) : ConfigLatencyState
    data class Failed(val reason: String) : ConfigLatencyState
}

data class GeoLocationInfo(
    val countryCode: String,
    val countryNameEn: String,
    val countryNameFa: String,
    val flagEmoji: String,
    val city: String = "",
    val ip: String = "",
    val colo: String = "",
    val secondary: GeoLocationInfo? = null
) {
    fun displayCountry(lang: AppLang): String =
        if (lang == AppLang.FA) countryNameFa.ifBlank { countryNameEn } else countryNameEn.ifBlank { countryNameFa }
}

data class GeoCacheState(
    val byIp: Map<String, GeoLocationInfo> = emptyMap(),
    val byRoute: Map<String, GeoLocationInfo> = emptyMap(),
    val lastExitIp: String = ""
)

data class GeoLookupOutcome(
    val info: GeoLocationInfo,
    val fromCache: Boolean
)

data class AntiDpiStats(
    val hedgedWins: Long = 0L,
    val sniSplits: Long = 0L,
    val ipv6Escapes: Long = 0L,
    val quarantinedIps: Long = 0L,
    val coverSessions: Long = 0L,
    val detectedModeLabel: String = ""
) {
    val totalActions: Long
        get() = hedgedWins + sniSplits + ipv6Escapes + quarantinedIps + coverSessions +
            if (detectedModeLabel.isNotEmpty()) 1L else 0L
}

data class VpnStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val rxBps: Long = 0L,
    val txBps: Long = 0L,
    val activeTunnels: Int = 0,
    val totalTunnels: Long = 0L,
    val connectedSinceMs: Long? = null,
    val lastPingMs: Long? = null,
    val activeRoute: String = "",
    val antiDpi: AntiDpiStats = AntiDpiStats()
)

data class AppUpdateInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?
)

data class CleanIpProbe(
    val ip: String,
    val latencyMs: Long
)

data class CleanIpScanState(
    val isScanning: Boolean = false,
    val testedCount: Int = 0,
    val totalTarget: Int = 0,
    val results: List<CleanIpProbe> = emptyList(),
    val error: String? = null
)

enum class TlsFragmentMode(val id: String, val displayLabel: String) {
    TLS_HELLO("tlshello", "TLS Hello"),
    TCP_SEGMENT("1-3", "TCP 1-3");

    companion object {
        fun fromId(id: String?): TlsFragmentMode {
            val norm = id?.trim()?.lowercase().orEmpty()
            return when {
                norm == "1-3" || norm == "tcp" || norm == "tcp_segment" -> TCP_SEGMENT
                else -> TLS_HELLO
            }
        }
    }
}

data class TlsFragmentConfig(
    val enabled: Boolean = false,
    val mode: TlsFragmentMode = TlsFragmentMode.TLS_HELLO,
    val lengthMin: Int = DEFAULT_LENGTH_MIN,
    val lengthMax: Int = DEFAULT_LENGTH_MAX,
    val intervalMinMs: Int = DEFAULT_INTERVAL_MIN_MS,
    val intervalMaxMs: Int = DEFAULT_INTERVAL_MAX_MS
) {
    val isUsable: Boolean
        get() = enabled && lengthMin in 1..MAX_LENGTH && lengthMax in lengthMin..MAX_LENGTH

    val lengthRangeText: String
        get() = "$lengthMin-$lengthMax"

    val intervalRangeText: String
        get() = "$intervalMinMs-$intervalMaxMs"

    val summaryText: String
        get() = "${mode.id} • ${lengthMin}-${lengthMax}B • ${intervalMinMs}-${intervalMaxMs}ms"

    fun normalized(): TlsFragmentConfig {
        val loLen = lengthMin.coerceIn(MIN_LENGTH, MAX_LENGTH)
        val hiLen = lengthMax.coerceIn(loLen, MAX_LENGTH)
        val loInt = intervalMinMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)
        val hiInt = intervalMaxMs.coerceIn(loInt, MAX_INTERVAL_MS)
        return copy(
            lengthMin = loLen,
            lengthMax = hiLen,
            intervalMinMs = loInt,
            intervalMaxMs = hiInt
        )
    }

    companion object {
        const val DEFAULT_LENGTH_MIN = 10
        const val DEFAULT_LENGTH_MAX = 20
        const val DEFAULT_INTERVAL_MIN_MS = 10
        const val DEFAULT_INTERVAL_MAX_MS = 20
        const val MIN_LENGTH = 1
        const val MAX_LENGTH = 1024
        const val MIN_INTERVAL_MS = 0
        const val MAX_INTERVAL_MS = 500

        fun parseRange(raw: String, minBound: Int, maxBound: Int): Pair<Int, Int>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split('-', '–', '—', ',', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (parts.isEmpty() || parts.size > 2) return null
            val first = parts[0].toIntOrNull() ?: return null
            val second = if (parts.size == 2) (parts[1].toIntOrNull() ?: return null) else first
            if (first < minBound || second > maxBound || first > second) return null
            return first to second
        }
    }
}

data class TlsFragmentProbe(
    val config: TlsFragmentConfig,
    val label: String,
    val latencyMs: Long
)

data class TlsFragmentScanState(
    val isScanning: Boolean = false,
    val testedCount: Int = 0,
    val totalTarget: Int = 0,
    val targetHost: String = "",
    val results: List<TlsFragmentProbe> = emptyList(),
    val autoApplied: TlsFragmentProbe? = null,
    val error: String? = null
)

enum class WebCamouflageLevel(val id: String) {
    AUTO("auto"),
    LIGHT("light"),
    BALANCED("balanced"),
    STRICT("strict"),
    WARFARE("warfare");

    companion object {
        fun fromId(id: String?): WebCamouflageLevel =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: AUTO
    }
}

/**
 * Configures the zero-lag Phantom Anti-DPI Engine & Auto-Detect Mode:
 * - AUTO: Automatically probes Direct, Phantom Race, Surgical SNI-Split, TLS Fragment, and TCP Segment
 *   for real end-to-end ping and locks onto the fastest working transport automatically.
 * - Phantom Race: Staggered parallel racing across distinct Cloudflare /24 IPv4 subnets (+ IPv6 escape)
 *   to eliminate 6-second ISP hangs and packet-loss stalls.
 * - /24 Subnet Guard: Measures real sustained KB/s throughput & mid-stream blackholes per /24 block
 *   and automatically quarantines throttled IPv4 subnets.
 * - Auto-Sensing Surgical SNI Split: Runs native BoringSSL at full speed first, and automatically
 *   engages 2-record SNI splitting only if the ISP resets/blocks plain SNI (or when forced).
 * - Zero-Sleep Burst Framing: Non-blocking 16-48 KB randomized bursts with zero artificial sleeps.
 */
data class WebCamouflageConfig(
    val enabled: Boolean = false,
    val level: WebCamouflageLevel = WebCamouflageLevel.AUTO,
    val sendCoverTraffic: Boolean = false,
    val shapePackets: Boolean = true,
    val recycleIdlePool: Boolean = true,
    val customCoverPath: String = "",
    val sniSurgicalSplit: Boolean = true,
    val hedgedRace: Boolean = true,
    val subnetDiversity: Boolean = true,
    val ipv6Escape: Boolean = true,
    val adaptiveIpQuarantine: Boolean = true,
    val forceSniSplit: Boolean = false,
    val hydraEdgeStriping: Boolean = true,
    val mssUploadShield: Boolean = false,
    val sameSocketWebPrelude: Boolean = false,
    val ghostTlsMorphing: Boolean = true,
    val zapretByte1Split: Boolean = false,
    val cfMultiPortHop: Boolean = true,
    val novaHttp2Stream: Boolean = false,
    val hybridTcpDesync: Boolean = false,
    val speedtestTlsMimic: Boolean = true,
    val caseMutatedSni: Boolean = true,
    val enableDirectFronting: Boolean = false,
    val frontingSni: String = ""
) {
    val isActive: Boolean
        get() = enabled

    val effectiveAutoDetect: Boolean
        get() = enabled && level == WebCamouflageLevel.AUTO

    val effectiveHedgedRace: Boolean
        get() = enabled && hedgedRace

    val effectiveSubnetDiversity: Boolean
        get() = enabled && subnetDiversity && level != WebCamouflageLevel.LIGHT

    val effectiveHydraStriping: Boolean
        get() = enabled && hydraEdgeStriping && level != WebCamouflageLevel.LIGHT

    val effectiveMssUploadShield: Boolean
        get() = enabled && mssUploadShield

    val effectiveSameSocketWebPrelude: Boolean
        get() = enabled && sameSocketWebPrelude && level != WebCamouflageLevel.LIGHT

    val effectiveGhostTlsMorphing: Boolean
        get() = enabled && ghostTlsMorphing

    val effectiveZapretByte1Split: Boolean
        get() = enabled && (zapretByte1Split || hybridTcpDesync || level == WebCamouflageLevel.WARFARE)

    val effectiveCfMultiPortHop: Boolean
        get() = enabled && cfMultiPortHop && level != WebCamouflageLevel.LIGHT

    val effectiveNovaHttp2Stream: Boolean
        get() = enabled && novaHttp2Stream

    val effectiveHybridTcpDesync: Boolean
        get() = enabled && (hybridTcpDesync || level == WebCamouflageLevel.WARFARE)

    val effectiveSpeedtestTlsMimic: Boolean
        get() = enabled && speedtestTlsMimic

    val effectiveCaseMutatedSni: Boolean
        get() = enabled && caseMutatedSni

    val effectiveDirectFronting: Boolean
        get() = enabled && enableDirectFronting

    val effectiveIpv6Escape: Boolean
        get() = enabled && ipv6Escape

    val effectiveAutoSniSplit: Boolean
        get() = enabled && sniSurgicalSplit

    val effectiveForceSniSplit: Boolean
        get() = enabled && (zapretByte1Split || hybridTcpDesync || (sniSurgicalSplit && (forceSniSplit || level == WebCamouflageLevel.STRICT || level == WebCamouflageLevel.WARFARE)))

    val effectiveAdaptiveQuarantine: Boolean
        get() = enabled && adaptiveIpQuarantine

    val raceConcurrency: Int
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 2
            WebCamouflageLevel.BALANCED -> 2
            WebCamouflageLevel.AUTO -> 2
            WebCamouflageLevel.STRICT -> 3
            WebCamouflageLevel.WARFARE -> 3
        }

    val raceStaggerMs: Long
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 350L
            WebCamouflageLevel.BALANCED -> 280L
            WebCamouflageLevel.AUTO -> 260L
            WebCamouflageLevel.STRICT -> 220L
            WebCamouflageLevel.WARFARE -> 180L
        }

    val maxPoolAgeMs: Long
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 50_000L
            WebCamouflageLevel.BALANCED -> 42_000L
            WebCamouflageLevel.AUTO -> 42_000L
            WebCamouflageLevel.STRICT -> 35_000L
            WebCamouflageLevel.WARFARE -> 30_000L
        }

    val preferredPoolSize: Int
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 4
            WebCamouflageLevel.BALANCED -> 5
            WebCamouflageLevel.AUTO -> 5
            WebCamouflageLevel.STRICT -> 6
            WebCamouflageLevel.WARFARE -> 6
        }

    val minFrameBytes: Int
        get() = if (effectiveMssUploadShield) {
            1_320
        } else {
            when (level) {
                WebCamouflageLevel.LIGHT -> 20_480
                WebCamouflageLevel.BALANCED -> 16_384
                WebCamouflageLevel.AUTO -> 16_384
                WebCamouflageLevel.STRICT -> 14_336
                WebCamouflageLevel.WARFARE -> 12_288
            }
        }

    val maxFrameBytes: Int
        get() = if (effectiveMssUploadShield) {
            3_840
        } else {
            when (level) {
                WebCamouflageLevel.LIGHT -> 56_320
                WebCamouflageLevel.BALANCED -> 49_152
                WebCamouflageLevel.AUTO -> 49_152
                WebCamouflageLevel.STRICT -> 40_960
                WebCamouflageLevel.WARFARE -> 36_864
            }
        }

    val coverIntervalMinMs: Long
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 45_000L
            WebCamouflageLevel.BALANCED -> 35_000L
            WebCamouflageLevel.AUTO -> 35_000L
            WebCamouflageLevel.STRICT -> 28_000L
            WebCamouflageLevel.WARFARE -> 24_000L
        }

    val coverIntervalMaxMs: Long
        get() = when (level) {
            WebCamouflageLevel.LIGHT -> 70_000L
            WebCamouflageLevel.BALANCED -> 55_000L
            WebCamouflageLevel.AUTO -> 55_000L
            WebCamouflageLevel.STRICT -> 45_000L
            WebCamouflageLevel.WARFARE -> 40_000L
        }

    fun normalizedCoverPath(): String {
        val raw = customCoverPath.trim()
        if (raw.isEmpty()) return ""
        return if (raw.startsWith("/")) raw else "/$raw"
    }

    fun resolvedFrontingSni(): String {
        val raw = frontingSni
            .trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
            .trimEnd('.')
        return if (raw.isNotEmpty() && raw.contains('.') && !raw.any { it.isWhitespace() }) {
            raw
        } else {
            DEFAULT_DECOY_SNI
        }
    }

    fun summaryBadgeText(): String {
        val lvl = when (level) {
            WebCamouflageLevel.AUTO -> "AUTO"
            WebCamouflageLevel.LIGHT -> "Light"
            WebCamouflageLevel.BALANCED -> "Balanced"
            WebCamouflageLevel.STRICT -> "Strict"
            WebCamouflageLevel.WARFARE -> "NOVA"
        }
        val flags = buildList {
            if (speedtestTlsMimic) add("TLS1.3-Mimic")
            if (enableDirectFronting) add("Fronting")
            if (caseMutatedSni) add("SNI-Case")
            if (novaHttp2Stream) add("H2-XStream")
            if (cfMultiPortHop && level != WebCamouflageLevel.LIGHT) add("Port-Hop")
            if (sameSocketWebPrelude && level != WebCamouflageLevel.LIGHT) add("Trojan-Web")
            if (ghostTlsMorphing) add("Ghost")
            if (hybridTcpDesync || level == WebCamouflageLevel.WARFARE) {
                add("Hybrid-Desync")
            } else if (zapretByte1Split) {
                add("Zapret-1+SNI")
            } else if (sniSurgicalSplit) {
                add(if (effectiveForceSniSplit) "Chameleon-SNI" else "SNI-Auto")
            }
            if (hydraEdgeStriping && level != WebCamouflageLevel.LIGHT) add("Hydra")
            if (mssUploadShield) add("UL-Shield")
            if (ipv6Escape) add("IPv6")
            if (adaptiveIpQuarantine) add("Guard")
        }
        return if (flags.isEmpty()) "$lvl • Direct" else "$lvl • ${flags.joinToString(" · ")}"
    }

    companion object {
        const val DEFAULT_DECOY_SNI = "www.speedtest.net"
        val PRESET_DECOY_SNIS = listOf(
            "www.speedtest.net",
            "speed.cloudflare.com",
            "cdnjs.cloudflare.com"
        )
    }
}

enum class SpeedTestStage {
    IDLE, PING, DOWNLOAD, UPLOAD, DONE
}

data class TunnelSpeedTestResult(
    val pingMs: Long? = null,
    val downloadKbps: Long? = null,
    val uploadKbps: Long? = null,
    val downloadBytes: Long = 0L,
    val uploadBytes: Long = 0L,
    val routeLabel: String = "",
    val testedAtMs: Long = System.currentTimeMillis()
) {
    val isSuccessful: Boolean
        get() = (downloadKbps != null && downloadKbps > 0L) || (uploadKbps != null && uploadKbps > 0L)

    fun formattedDownload(): String = formatSpeed(downloadKbps)
    fun formattedUpload(): String = formatSpeed(uploadKbps)

    companion object {
        /**
         * Formats throughput stored in KB/s (kilobytes/sec) into clean Mbps or KB/s.
         */
        fun formatSpeed(kbps: Long?): String {
            if (kbps == null || kbps <= 0L) return "--"
            val mbps = (kbps * 8.0) / 1000.0
            return if (mbps >= 1.0) {
                String.format(java.util.Locale.US, "%.1f Mbps", mbps)
            } else {
                "$kbps KB/s"
            }
        }
    }
}

data class TunnelSpeedTestState(
    val isRunning: Boolean = false,
    val stage: SpeedTestStage = SpeedTestStage.IDLE,
    val result: TunnelSpeedTestResult? = null,
    val error: String? = null
)

data class AutoDetectProbeResult(
    val id: String,
    val labelEn: String,
    val labelFa: String,
    val webCamouflage: WebCamouflageConfig,
    val tlsFragment: TlsFragmentConfig,
    val latencyMs: Long?,
    val downloadKbps: Long? = null,
    val uploadKbps: Long? = null,
    val speedScore: Long = 0L,
    val routeLabel: String = "",
    val error: String? = null
) {
    val isReachable: Boolean get() = latencyMs != null && latencyMs > 0L
    val hasVerifiedThroughput: Boolean get() = (downloadKbps ?: 0L) > 0L || (uploadKbps ?: 0L) > 0L

    fun displayLabel(lang: AppLang): String = if (lang == AppLang.FA) labelFa else labelEn

    fun formattedDownload(): String = TunnelSpeedTestResult.formatSpeed(downloadKbps)
    fun formattedUpload(): String = TunnelSpeedTestResult.formatSpeed(uploadKbps)

    fun compactSummary(): String {
        val p = latencyMs?.let { "${it}ms" } ?: "--"
        val dl = formattedDownload()
        val ul = formattedUpload()
        return if (hasVerifiedThroughput) "$p • ↓$dl • ↑$ul" else p
    }
}

data class AutoDetectScanState(
    val isScanning: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val results: List<AutoDetectProbeResult> = emptyList(),
    val winner: AutoDetectProbeResult? = null,
    val statusNote: String = ""
)
