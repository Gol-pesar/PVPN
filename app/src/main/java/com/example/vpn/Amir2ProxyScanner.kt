package com.example.vpn

import com.example.model.Amir2CountryGroup
import com.example.model.Amir2ProxyProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Kotlin port of the updated AMIR2 Proxy IP discovery, country grouping, and last-priority TCP ping ranker:
 * - Resolves IPv4 & IPv6 records via Cloudflare DoH + Google DoH + system DNS fallback
 * - Detects country per IP via https://api.ip.sb/geoip/{ip} in parallel and groups by country
 * - Benchmarks TCP:443 latency (1200ms timeout, TCP_NODELAY) as last priority after country selection
 */
object Amir2ProxyScanner {
    private const val GEOIP_URL = "https://api.ip.sb/geoip"
    private const val DOH_TIMEOUT_MS = 6_000
    private const val GEO_TIMEOUT_MS = 5_000
    internal const val TCP_PROBE_TIMEOUT_MS = AmirProtocol.AMIR2_TCP_PROBE_TIMEOUT_MS
    private const val TCP_PROBE_PORT = 443

    suspend fun fetchIpsFromDoh(domain: String): List<String> = withContext(Dispatchers.IO) {
        val cleanDomain = domain.trim()
        if (cleanDomain.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(cleanDomain, "UTF-8")
        val ips = LinkedHashSet<String>()

        val urls = listOf(
            "https://cloudflare-dns.com/dns-query?name=$encoded&type=A",
            "https://dns.google/resolve?name=$encoded&type=A"
        )

        for (url in urls) {
            runCatching {
                val body = httpGetJson(url, DOH_TIMEOUT_MS, accept = "application/dns-json")
                ips.addAll(parseDohIpAnswers(body))
            }
        }

        if (ips.isEmpty()) {
            runCatching {
                InetAddress.getAllByName(cleanDomain).forEach { addr ->
                    addr.hostAddress?.takeIf { it.isNotBlank() }?.let { ips.add(it) }
                }
            }
        }

        ips.toList()
    }

    suspend fun discoverCountryGroups(domain: String): List<Amir2CountryGroup> = coroutineScope {
        val ips = fetchIpsFromDoh(domain)
        if (ips.isEmpty()) return@coroutineScope emptyList()

        val resolved = ips.map { ip ->
            async(Dispatchers.IO) {
                lookupCountryIpSb(ip)
            }
        }.awaitAll()

        val grouped = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        for ((ip, code, countryEn) in resolved) {
            grouped.getOrPut(code) { mutableListOf() }.add(ip to countryEn)
        }

        grouped.entries.map { (code, list) ->
            val countryEn = list.first().second
            val countryFa = if (code.length == 2) {
                TunnelDiagnostics.persianCountryName(code, countryEn)
            } else {
                "نامشخص"
            }
            Amir2CountryGroup(
                countryCode = code,
                countryNameEn = countryEn,
                countryNameFa = countryFa,
                flagEmoji = TunnelDiagnostics.countryCodeToFlagEmoji(code),
                ips = list.map { it.first }
            )
        }.sortedByDescending { it.ips.size }
    }

    suspend fun rankIpsByTcpSpeed(ips: List<String>): List<Amir2ProxyProbe> = coroutineScope {
        if (ips.isEmpty()) return@coroutineScope emptyList()
        val results = ips.map { ip ->
            async(Dispatchers.IO) {
                probeTcpLatency(ip, TCP_PROBE_PORT, TCP_PROBE_TIMEOUT_MS)
            }
        }.awaitAll()

        results.sortedWith(
            compareBy<Amir2ProxyProbe> { it.latencyMs == null }
                .thenBy { it.latencyMs ?: Double.MAX_VALUE }
        )
    }

    private fun lookupCountryIpSb(ip: String): Triple<String, String, String> {
        return runCatching {
            val body = httpGetJson("$GEOIP_URL/$ip", GEO_TIMEOUT_MS, accept = "application/json")
            val code = extractJsonField(body, "country_code")
                .ifBlank { "UNKNOWN" }
                .uppercase(Locale.US)
            val country = extractJsonField(body, "country")
                .ifBlank { "Unknown" }
            Triple(ip, code, country)
        }.getOrDefault(Triple(ip, "UNKNOWN", "Unknown"))
    }

    private fun probeTcpLatency(ip: String, port: Int, timeoutMs: Int): Amir2ProxyProbe {
        val rawBytes = AmirProtocol.parseIpv4Literal(ip) ?: AmirProtocol.parseIpv6Literal(ip)
            ?: return Amir2ProxyProbe(ip, null)
        return runCatching {
            val addr = InetAddress.getByAddress(ip, rawBytes)
            val startNs = System.nanoTime()
            Socket().use { sock ->
                WorkerVpnService.protectSocket(sock)
                sock.connect(InetSocketAddress(addr, port), timeoutMs)
                runCatching { sock.tcpNoDelay = true }
            }
            val ms = (System.nanoTime() - startNs) / 1_000_000.0
            Amir2ProxyProbe(ip, ms)
        }.getOrDefault(Amir2ProxyProbe(ip, null))
    }

    private fun httpGetJson(url: String, timeoutMs: Int, accept: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "Mozilla/5.0")
            setRequestProperty("Accept", accept)
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseDohIpAnswers(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        val dataRegex = Regex("\"data\"\\s*:\\s*\"([^\"]+)\"")
        for (match in dataRegex.findAll(json)) {
            val candidate = match.groupValues[1].trim()
            if (AmirProtocol.parseIpv4Literal(candidate) != null || AmirProtocol.parseIpv6Literal(candidate) != null) {
                out.add(candidate)
            }
        }
        return out.toList()
    }

    internal fun parseDohIpv4Answers(json: String): List<String> = parseDohIpAnswers(json)

    private fun extractJsonField(json: String, field: String): String {
        val regex = Regex("\"$field\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }
}
