package com.example.model

import java.util.UUID

enum class AmirProtocolType(val id: String, val displayName: String) {
    AMIR("amir", "AMIR"),
    AMIR2("amir2", "AMIR2"),
    AMIR2_1("amir2.1", "AMIR2.1"),
    AMIR4("amir4", "AMIR4");

    val isV2Family: Boolean
        get() = this == AMIR2 || this == AMIR2_1 || this == AMIR4

    companion object {
        fun fromId(id: String?): AmirProtocolType {
            return when (id?.trim()?.lowercase().orEmpty()) {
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
    GOLD("gold"),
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

data class SniSpoofConfig(
    val enabled: Boolean = false,
    val sniHost: String = ""
) {
    val isUsable: Boolean
        get() = enabled && resolvedSniHost().isNotEmpty()

    fun resolvedSniHost(): String {
        val clean = normalizeHost(sniHost)
        return if (isValidHost(clean)) clean else DEFAULT_SNI
    }

    val summaryText: String
        get() = resolvedSniHost()

    companion object {
        const val DEFAULT_SNI = "www.speedtest.net"
        val PRESET_SNIS = listOf(
            "www.speedtest.net",
            "speed.cloudflare.com",
            "cdnjs.cloudflare.com",
            "chatgpt.com"
        )

        private val MULTI_TENANT_SUFFIXES = setOf(
            "workers.dev",
            "pages.dev",
            "cloudfront.net",
            "azurewebsites.net",
            "herokuapp.com",
            "vercel.app",
            "netlify.app",
            "onrender.com",
            "github.io"
        )

        fun normalizeHost(raw: String): String {
            return raw
                .trim()
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("wss://")
                .removePrefix("ws://")
                .substringBefore('/')
                .substringBefore(':')
                .trim()
                .trimEnd('.')
        }

        fun isValidHost(raw: String): Boolean {
            val clean = normalizeHost(raw)
            if (clean.isEmpty() || clean.length > 253) return false
            if (!clean.contains('.') || clean.startsWith('.') || clean.endsWith('.') || clean.contains("..")) return false
            if (clean.any { it.isWhitespace() || it == ':' }) return false
            // RFC 6066 forbids IPv4 literals in TLS SNI host_name
            if (clean.all { it.isDigit() || it == '.' }) return false
            return true
        }

        /**
         * Derives a sibling subdomain inside the same Cloudflare zone/wildcard certificate
         * (e.g., `dashboars.user.workers.dev` -> `www.user.workers.dev`, `ws.example.com` -> `www.example.com`).
         * Returns null for 2-label apex domains or direct 3-label multi-tenant hosts (`foo.workers.dev`)
         * where `www.<parent>` belongs to a different Cloudflare zone and would always trigger HTTP 421.
         */
        fun deriveSameZoneSpoofHost(workerHost: String): String? {
            val clean = normalizeHost(workerHost)
            if (!isValidHost(clean)) return null
            val labels = clean.split('.')
            if (labels.size < 3) return null
            val parent = labels.drop(1).joinToString(".")
            if (parent in MULTI_TENANT_SUFFIXES) return null
            val prefix = if (labels[0] == "www") "cdn" else "www"
            val candidate = "$prefix.$parent"
            return if (candidate == clean) null else candidate
        }

        /**
         * Produces an RFC 4343/6066-valid mixed-case variant of [host] (e.g., `DaShBoArS.eXaMpLe.CoM`).
         * Cloudflare routes case-insensitively with zero HTTP 421 risk while evading case-sensitive DPI rules.
         */
        fun mutateSniCase(host: String, random: kotlin.random.Random = kotlin.random.Random.Default): String {
            val clean = normalizeHost(host)
            val chars = clean.toCharArray()
            val letterIndices = ArrayList<Int>(chars.size)
            for (i in chars.indices) {
                if (chars[i] in 'a'..'z') {
                    letterIndices.add(i)
                    if (random.nextBoolean()) {
                        chars[i] = chars[i].uppercaseChar()
                    }
                }
            }
            if (letterIndices.size >= 2) {
                val hasUpper = letterIndices.any { chars[it] in 'A'..'Z' }
                val hasLower = letterIndices.any { chars[it] in 'a'..'z' }
                if (!hasUpper) {
                    val idx = letterIndices[0]
                    chars[idx] = chars[idx].uppercaseChar()
                }
                if (!hasLower) {
                    val idx = letterIndices[letterIndices.lastIndex]
                    chars[idx] = chars[idx].lowercaseChar()
                }
            }
            return String(chars)
        }
    }
}
