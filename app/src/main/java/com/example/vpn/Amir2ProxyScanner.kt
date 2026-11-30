package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.Amir2CountryGroup
import com.example.model.Amir2ProxyProbe
import com.example.model.LogLevel
import com.example.model.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

/**
 * Multi-layer AMIR2 Proxy IP discovery, country grouping, and TCP:443 latency ranker.
 * Hardened for Samsung One UI (Private DNS / NAT64 / strict Conscrypt TLS) and censored networks:
 * 1. Routes DoH & DNS-over-TCP through the active VPN SOCKS5 tunnel first when connected.
 * 2. Races direct-IP DoH (1.1.1.1, 1.0.0.1, 8.8.8.8) + alternative uncensored DoH endpoints
 *    (AliDNS, DNSPod, Cloudflare, Google) in parallel without relying on system DNS.
 * 3. Falls back to raw RFC 1035 DNS-over-TCP (8.8.8.8:53, 8.8.4.4:53, 1.1.1.1:53, 9.9.9.9:53)
 *    which has zero TLS/SNI dependency.
 * 4. Filters out poisoned/private IPs (10.10.34.x, RFC 1918, NAT64 64:ff9b::) before GeoIP.
 * 5. Multi-provider GeoIP (ip-api.com via tunnel, ipwho.is, api.ip.sb, ipapi.co) with concurrency cap.
 */
object Amir2ProxyScanner {
    private const val DOH_TIMEOUT_MS = 4_500
    private const val DNS_TCP_TIMEOUT_MS = 4_000
    private const val GEO_TIMEOUT_MS = 4_500
    private const val GEO_CONCURRENCY = 6
    internal const val TCP_PROBE_TIMEOUT_MS = AmirProtocol.AMIR2_TCP_PROBE_TIMEOUT_MS
    private const val TCP_PROBE_PORT = 443

    private val DNS_TCP_SERVERS = listOf("8.8.8.8", "8.8.4.4", "1.1.1.1", "9.9.9.9")

    private fun activeSocksPort(): Int? {
        val connected = VpnStateStore.state.value as? VpnState.Connected ?: return null
        return connected.socksEndpoint.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1024..65535 }
    }

    internal fun sanitizeDomainInput(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        val schemeIdx = s.indexOf("://")
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3)
        }
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').trim()
        // Strip :port on non-IPv6 inputs
        if (!s.startsWith("[") && s.count { it == ':' } == 1) {
            s = s.substringBefore(':')
        }
        return s.trim().trimEnd('.').lowercase(Locale.US)
    }

    internal fun isUsablePublicIp(ip: String): Boolean {
        val trimmed = ip.trim()
        if (trimmed.isEmpty()) return false
        val v4 = AmirProtocol.parseIpv4Literal(trimmed)
        if (v4 != null) {
            val b0 = v4[0].toInt() and 0xFF
            val ipInt = ((v4[0].toInt() and 0xFF) shl 24) or
                ((v4[1].toInt() and 0xFF) shl 16) or
                ((v4[2].toInt() and 0xFF) shl 8) or
                (v4[3].toInt() and 0xFF)
            if (b0 == 0 || b0 >= 224) return false
            return !PacketCodec.isPrivateOrPoisonedIp(ipInt)
        }
        val v6 = AmirProtocol.parseIpv6Literal(trimmed)
        if (v6 != null) {
            val allZero = v6.all { it == 0.toByte() }
            if (allZero) return false
            // ::1 loopback
            val isLoopback = (0..14).all { v6[it] == 0.toByte() } && v6[15] == 1.toByte()
            if (isLoopback) return false
            val b0 = v6[0].toInt() and 0xFF
            val b1 = v6[1].toInt() and 0xFF
            // fc00::/7 ULA, fe80::/10 link-local, ff00::/8 multicast
            if ((b0 and 0xFE) == 0xFC) return false
            if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return false
            if (b0 == 0xFF) return false
            // 64:ff9b::/96 NAT64 synthesized addresses on Samsung cellular
            if (b0 == 0x00 && b1 == 0x64 &&
                (v6[2].toInt() and 0xFF) == 0xFF &&
                (v6[3].toInt() and 0xFF) == 0x9B
            ) {
                return false
            }
            return true
        }
        return false
    }

    suspend fun fetchIpsFromDoh(domain: String): List<String> = withContext(Dispatchers.IO) {
        val rawTrimmed = domain.trim()
        if (rawTrimmed.isEmpty()) return@withContext emptyList()

        // Allow direct single/comma-separated IP entry
        val directTokens = rawTrimmed.split(',', ';', ' ', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (directTokens.isNotEmpty() && directTokens.all { isUsablePublicIp(it) }) {
            return@withContext directTokens.distinct()
        }

        val cleanDomain = sanitizeDomainInput(rawTrimmed)
        if (cleanDomain.isEmpty()) return@withContext emptyList()

        val encoded = URLEncoder.encode(cleanDomain, "UTF-8")
        val ips = LinkedHashSet<String>()
        val socksPort = activeSocksPort()

        // Layer 1: When VPN is connected, query through the active encrypted SOCKS5 tunnel first
        if (socksPort != null) {
            val tunnelResults = coroutineScope {
                listOf(
                    async(Dispatchers.IO) {
                        runCatching {
                            val body = TunnelDiagnostics.httpsGetViaLocalSocks5(
                                socksPort = socksPort,
                                targetHost = "dns.google",
                                targetPort = 443,
                                path = "/resolve?name=$encoded&type=A",
                                timeoutMs = DOH_TIMEOUT_MS,
                                accept = "application/dns-json"
                            )
                            parseDohIpAnswers(body)
                        }.getOrDefault(emptyList())
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            val body = TunnelDiagnostics.httpsGetViaLocalSocks5(
                                socksPort = socksPort,
                                targetHost = "cloudflare-dns.com",
                                targetPort = 443,
                                path = "/dns-query?name=$encoded&type=A",
                                timeoutMs = DOH_TIMEOUT_MS,
                                accept = "application/dns-json"
                            )
                            parseDohIpAnswers(body)
                        }.getOrDefault(emptyList())
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            queryDnsATcpViaSocks5(socksPort, "8.8.8.8", cleanDomain, DNS_TCP_TIMEOUT_MS)
                        }.getOrDefault(emptyList())
                    }
                ).awaitAll()
            }
            tunnelResults.flatten().filter { isUsablePublicIp(it) }.forEach { ips.add(it) }
            if (ips.isNotEmpty()) {
                return@withContext ips.toList()
            }
        }

        // Layer 2: Parallel Direct-IP + Multi-Provider DoH (bypasses Samsung Private DNS / ISP DNS poisoning)
        val directDohUrls = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=A",
            "https://1.0.0.1/dns-query?name=$encoded&type=A",
            "https://8.8.8.8/resolve?name=$encoded&type=A",
            "https://223.5.5.5/resolve?name=$encoded&type=A",
            "https://dns.alidns.com/resolve?name=$encoded&type=A",
            "https://doh.pub/dns-query?name=$encoded&type=A",
            "https://cloudflare-dns.com/dns-query?name=$encoded&type=A",
            "https://dns.google/resolve?name=$encoded&type=A"
        )

        val dohResults = coroutineScope {
            directDohUrls.map { url ->
                async(Dispatchers.IO) {
                    runCatching {
                        val body = httpGetJson(url, DOH_TIMEOUT_MS, accept = "application/dns-json")
                        parseDohIpAnswers(body)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
        }
        dohResults.flatten().filter { isUsablePublicIp(it) }.forEach { ips.add(it) }

        // Layer 3: Raw RFC 1035 DNS-over-TCP (zero TLS/SNI/Conscrypt issues on Samsung phones)
        if (ips.isEmpty()) {
            val tcpResults = coroutineScope {
                DNS_TCP_SERVERS.map { dnsServer ->
                    async(Dispatchers.IO) {
                        runCatching {
                            queryDnsATcpDirect(dnsServer, cleanDomain, DNS_TCP_TIMEOUT_MS)
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
            tcpResults.flatten().filter { isUsablePublicIp(it) }.forEach { ips.add(it) }
        }

        // Layer 4: Filtered System DNS fallback (rejects ISP-poisoned 10.10.34.x & NAT64)
        if (ips.isEmpty()) {
            runCatching {
                InetAddress.getAllByName(cleanDomain).forEach { addr ->
                    val hostAddr = addr.hostAddress?.substringBefore('%')?.trim().orEmpty()
                    if (isUsablePublicIp(hostAddr)) {
                        ips.add(hostAddr)
                    }
                }
            }
        }

        ips.toList()
    }

    suspend fun discoverCountryGroups(domain: String): List<Amir2CountryGroup> = coroutineScope {
        val ips = fetchIpsFromDoh(domain)
        if (ips.isEmpty()) {
            VpnStateStore.log(LogLevel.WARN, "AMIR2", "No proxy IPs resolved for $domain")
            return@coroutineScope emptyList()
        }

        val socksPort = activeSocksPort()
        val limiter = Semaphore(GEO_CONCURRENCY)
        val resolved = ips.map { ip ->
            async(Dispatchers.IO) {
                limiter.withPermit {
                    lookupCountry(ip, socksPort)
                }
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

    private fun lookupCountry(ip: String, socksPort: Int?): Triple<String, String, String> {
        // 1. Prefer active VPN SOCKS5 tunnel when connected (uncensored & reliable on Samsung)
        if (socksPort != null) {
            runCatching {
                val body = TunnelDiagnostics.httpGetViaLocalSocks5(
                    socksPort = socksPort,
                    targetHost = "ip-api.com",
                    targetPort = 80,
                    path = "/json/$ip?fields=status,country,countryCode",
                    timeoutMs = GEO_TIMEOUT_MS,
                    expectJson = true
                )
                parseGeoTriple(ip, body)
            }.getOrNull()?.let { return it }

            runCatching {
                val body = TunnelDiagnostics.httpsGetViaLocalSocks5(
                    socksPort = socksPort,
                    targetHost = "ipwho.is",
                    targetPort = 443,
                    path = "/$ip?fields=success,country,country_code",
                    timeoutMs = GEO_TIMEOUT_MS,
                    accept = "application/json"
                )
                parseGeoTriple(ip, body)
            }.getOrNull()?.let { return it }

            runCatching {
                val body = TunnelDiagnostics.httpsGetViaLocalSocks5(
                    socksPort = socksPort,
                    targetHost = "api.ip.sb",
                    targetPort = 443,
                    path = "/geoip/$ip",
                    timeoutMs = GEO_TIMEOUT_MS,
                    accept = "application/json"
                )
                parseGeoTriple(ip, body)
            }.getOrNull()?.let { return it }
        }

        // 2. Direct HTTPS multi-provider fallback (when VPN is disconnected)
        val directGeoUrls = listOf(
            "https://ipwho.is/$ip?fields=success,country,country_code",
            "https://api.ip.sb/geoip/$ip",
            "https://ipapi.co/$ip/json/"
        )
        for (url in directGeoUrls) {
            val parsed = runCatching {
                val body = httpGetJson(url, GEO_TIMEOUT_MS, accept = "application/json")
                parseGeoTriple(ip, body)
            }.getOrNull()
            if (parsed != null) return parsed
        }

        return Triple(ip, "UNKNOWN", "Unknown")
    }

    private fun parseGeoTriple(ip: String, body: String): Triple<String, String, String>? {
        if (body.isBlank() || !body.contains('{')) return null
        val code = extractJsonField(body, "country_code")
            .ifBlank { extractJsonField(body, "countryCode") }
            .ifBlank { extractJsonField(body, "country") }
            .trim()
            .uppercase(Locale.US)
        if (code.length != 2 || !code.all { it in 'A'..'Z' }) return null
        val country = extractJsonField(body, "country_name")
            .ifBlank { extractJsonField(body, "country") }
            .ifBlank { code }
        return Triple(ip, code, country)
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

    internal fun buildDnsAQuery(domain: String): ByteArray {
        val baos = ByteArrayOutputStream(64)
        val txId = ThreadLocalRandom.current().nextInt(1, 0xFFFF)
        baos.write((txId ushr 8) and 0xFF)
        baos.write(txId and 0xFF)
        baos.write(0x01) // RD=1
        baos.write(0x00)
        baos.write(0x00); baos.write(0x01) // QDCOUNT=1
        baos.write(0x00); baos.write(0x00) // ANCOUNT=0
        baos.write(0x00); baos.write(0x00) // NSCOUNT=0
        baos.write(0x00); baos.write(0x00) // ARCOUNT=0
        for (label in domain.split('.')) {
            if (label.isEmpty() || label.length > 63) continue
            val bytes = label.toByteArray(Charsets.US_ASCII)
            baos.write(bytes.size)
            baos.write(bytes)
        }
        baos.write(0x00) // root terminator
        baos.write(0x00); baos.write(0x01) // QTYPE=A
        baos.write(0x00); baos.write(0x01) // QCLASS=IN
        return baos.toByteArray()
    }

    private fun exchangeDnsTcp(socket: Socket, domain: String, timeoutMs: Int): List<String> {
        socket.soTimeout = timeoutMs
        val query = buildDnsAQuery(domain)
        val frame = ByteArray(2 + query.size)
        frame[0] = ((query.size ushr 8) and 0xFF).toByte()
        frame[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, frame, 2, query.size)

        val out = socket.getOutputStream()
        out.write(frame)
        out.flush()

        val input = DataInputStream(socket.getInputStream())
        val respLen = input.readUnsignedShort()
        if (respLen <= 12 || respLen > 8192) return emptyList()
        val resp = ByteArray(respLen)
        input.readFully(resp)
        return PacketCodec.extractDnsARecords(resp).map { it.first }
    }

    private fun queryDnsATcpDirect(dnsServer: String, domain: String, timeoutMs: Int): List<String> {
        val rawBytes = AmirProtocol.parseIpv4Literal(dnsServer) ?: return emptyList()
        val addr = InetAddress.getByAddress(dnsServer, rawBytes)
        return Socket().use { sock ->
            WorkerVpnService.protectSocket(sock)
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(addr, 53), timeoutMs)
            exchangeDnsTcp(sock, domain, timeoutMs)
        }
    }

    private fun queryDnsATcpViaSocks5(
        socksPort: Int,
        dnsServer: String,
        domain: String,
        timeoutMs: Int
    ): List<String> {
        val sock = TunnelDiagnostics.openSocks5TunnelSocket(socksPort, dnsServer, 53, timeoutMs)
        return sock.use { s ->
            exchangeDnsTcp(s, domain, timeoutMs)
        }
    }

    private fun httpGetJson(url: String, timeoutMs: Int, accept: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", "PalaNG/2.0")
            setRequestProperty("Accept", accept)
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Connection", "close")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) return ""
            conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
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
            if (isUsablePublicIp(candidate)) {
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
