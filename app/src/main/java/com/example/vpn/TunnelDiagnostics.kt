package com.example.vpn

import com.example.model.GeoCacheState
import com.example.model.GeoLocationInfo
import com.example.model.GeoLookupOutcome
import com.example.model.VpnProfile
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

/**
 * End-to-end tunnel geo-location diagnostics with IP-aware caching:
 * - Checks the lightweight exit IP first (~15 bytes via api.ipify.org / icanhazip.com).
 * - If the exit IP has not changed (exists in the GeoIP cache), returns the cached country
 *   immediately without making a redundant GeoIP country lookup.
 * - Routes through local SOCKS5 (127.0.0.1:<port>) using remote domain resolution (ATYP=0x03)
 *   when connected, or directly via AMIR tunnel when disconnected.
 */
object TunnelDiagnostics {
    private const val TIMEOUT_MS = 9_000
    private const val IP_CHECK_TIMEOUT_MS = 5_000

    private data class Endpoint(val host: String, val path: String)

    private val ipEndpoints = listOf(
        Endpoint("api.ipify.org", "/?format=text"),
        Endpoint("icanhazip.com", "/")
    )

    private val geoEndpoints = listOf(
        Endpoint("ip-api.com", "/json/?fields=status,country,countryCode,city,query"),
        Endpoint("ipwho.is", "/?fields=success,ip,country,country_code,city")
    )

    fun routeCacheKey(profile: VpnProfile?): String {
        if (profile == null) return "none"
        return "${profile.id}|${profile.protocol.id}|${profile.proxyIp.trim()}|${profile.workerHost.trim()}|${profile.useCleanIp}|${profile.cleanIp.trim()}"
    }

    fun resolveLocationWithCache(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?,
        cache: GeoCacheState,
        onCacheUpdated: (GeoCacheState) -> Unit
    ): Result<GeoLookupOutcome> {
        val routeKey = routeCacheKey(activeProfile)
        return resolveWithProviders(
            routeKey = routeKey,
            cache = cache,
            fetchExitIp = { fetchExitIp(activeProfile, connectedSocksPort) },
            fetchFullGeo = { fetchConnectionLocation(activeProfile, connectedSocksPort) },
            onCacheUpdated = onCacheUpdated
        )
    }

    internal fun resolveWithProviders(
        routeKey: String,
        cache: GeoCacheState,
        fetchExitIp: () -> Result<String>,
        fetchFullGeo: () -> Result<GeoLocationInfo>,
        onCacheUpdated: (GeoCacheState) -> Unit
    ): Result<GeoLookupOutcome> {
        val ipRes = fetchExitIp()
        val currentIp = ipRes.getOrNull()?.trim().orEmpty()

        // Fast path: if exit IP matches any cached IP entry, skip country GeoIP re-test!
        if (currentIp.isNotEmpty()) {
            val cachedByIp = cache.byIp[currentIp]
            if (cachedByIp != null) {
                val updated = cache.copy(
                    byRoute = cache.byRoute + (routeKey to cachedByIp),
                    lastExitIp = currentIp
                )
                if (updated != cache) {
                    onCacheUpdated(updated)
                }
                return Result.success(GeoLookupOutcome(info = cachedByIp, fromCache = true))
            }
        }

        // Exit IP changed or not in cache -> perform full GeoIP country lookup once and cache it
        val fullRes = fetchFullGeo()
        return fullRes.fold(
            onSuccess = { info ->
                val resolvedIp = info.ip.ifBlank { currentIp }
                val normalized = if (resolvedIp != info.ip) info.copy(ip = resolvedIp) else info
                val newByIp = if (resolvedIp.isNotBlank()) {
                    cache.byIp + (resolvedIp to normalized)
                } else {
                    cache.byIp
                }
                val updated = cache.copy(
                    byIp = newByIp,
                    byRoute = cache.byRoute + (routeKey to normalized),
                    lastExitIp = resolvedIp.ifBlank { cache.lastExitIp }
                )
                onCacheUpdated(updated)
                Result.success(GeoLookupOutcome(info = normalized, fromCache = false))
            },
            onFailure = { err ->
                // If network probe failed temporarily but we have a cached result for this route, keep it
                val routeCached = cache.byRoute[routeKey]
                if (routeCached != null && currentIp.isEmpty()) {
                    Result.success(GeoLookupOutcome(info = routeCached, fromCache = true))
                } else {
                    Result.failure(err)
                }
            }
        )
    }

    fun fetchExitIp(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?
    ): Result<String> {
        return runCatching {
            var lastError: Exception? = null
            for (ep in ipEndpoints) {
                try {
                    val raw = httpGet(
                        activeProfile = activeProfile,
                        connectedSocksPort = connectedSocksPort,
                        targetHost = ep.host,
                        path = ep.path,
                        timeoutMs = IP_CHECK_TIMEOUT_MS,
                        expectJson = false
                    )
                    val ip = extractPlainTextIp(raw)
                    if (ip != null) return@runCatching ip
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IOException("Unable to check exit IP")
        }
    }

    fun fetchConnectionLocation(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?
    ): Result<GeoLocationInfo> {
        return runCatching {
            var lastError: Exception? = null
            for (ep in geoEndpoints) {
                try {
                    val body = httpGet(
                        activeProfile = activeProfile,
                        connectedSocksPort = connectedSocksPort,
                        targetHost = ep.host,
                        path = ep.path,
                        timeoutMs = TIMEOUT_MS,
                        expectJson = true
                    )
                    val parsed = parseGeoJson(body)
                    if (parsed != null) return@runCatching parsed
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IOException("Unable to detect connection location")
        }
    }

    private fun httpGet(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?,
        targetHost: String,
        path: String,
        timeoutMs: Int,
        expectJson: Boolean
    ): String {
        return if (connectedSocksPort != null && connectedSocksPort in 1024..65535) {
            httpGetViaLocalSocks5(connectedSocksPort, targetHost, 80, path, timeoutMs, expectJson)
        } else if (activeProfile != null) {
            httpGetViaDirectAmir(activeProfile, targetHost, 80, path, timeoutMs, expectJson)
        } else {
            throw IOException("No active VPN connection or config")
        }
    }

    private fun httpGetViaLocalSocks5(
        socksPort: Int,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int,
        expectJson: Boolean
    ): String {
        val socket = Socket()
        return socket.use { s ->
            s.tcpNoDelay = true
            s.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            s.soTimeout = timeoutMs
            val out = s.getOutputStream()
            val input = DataInputStream(s.getInputStream())

            out.write(byteArrayOf(5, 1, 0))
            out.flush()
            val ver = input.readUnsignedByte()
            val method = input.readUnsignedByte()
            if (ver != 5 || method != 0) throw IOException("SOCKS5 auth handshake failed")

            val hostBytes = targetHost.toByteArray(Charsets.US_ASCII)
            val req = ByteArray(4 + 1 + hostBytes.size + 2)
            req[0] = 5
            req[1] = 1
            req[2] = 0
            req[3] = 3
            req[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
            req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
            req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            out.write(req)
            out.flush()

            val repVer = input.readUnsignedByte()
            val repCode = input.readUnsignedByte()
            input.readUnsignedByte()
            val atyp = input.readUnsignedByte()
            if (repVer != 5 || repCode != 0) throw IOException("SOCKS5 connect rejected ($repCode)")
            when (atyp) {
                1 -> input.readFully(ByteArray(4))
                3 -> {
                    val l = input.readUnsignedByte()
                    input.readFully(ByteArray(l))
                }
                4 -> input.readFully(ByteArray(16))
            }
            input.readUnsignedShort()

            val acceptHdr = if (expectJson) "application/json" else "text/plain"
            val httpReq = (
                "GET $path HTTP/1.1\r\n" +
                    "Host: $targetHost\r\n" +
                    "User-Agent: PalaNG/2.0\r\n" +
                    "Accept: $acceptHdr\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)
            out.write(httpReq)
            out.flush()

            val baos = ByteArrayOutputStream(2048)
            val buf = ByteArray(4096)
            while (baos.size() < 32_768) {
                val n = try {
                    input.read(buf)
                } catch (_: IOException) {
                    break
                }
                if (n <= 0) break
                baos.write(buf, 0, n)
            }
            val raw = baos.toString(Charsets.UTF_8.name())
            if (expectJson) extractHttpBody(raw) else extractRawHttpBody(raw)
        }
    }

    private fun httpGetViaDirectAmir(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int,
        expectJson: Boolean
    ): String {
        val dialer = DirectAmirDialer()
        val session = dialer.openTunnel(
            profile = profile,
            targetHost = targetHost,
            targetPort = targetPort,
            countAsActiveTunnel = false,
            usePool = false
        )
        return try {
            session.setReadTimeout(timeoutMs)
            val acceptHdr = if (expectJson) "application/json" else "text/plain"
            val httpReq = (
                "GET $path HTTP/1.1\r\n" +
                    "Host: $targetHost\r\n" +
                    "User-Agent: PalaNG/2.0\r\n" +
                    "Accept: $acceptHdr\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)
            if (!session.sendPlaintext(httpReq, 0, httpReq.size)) {
                throw IOException("Failed to write geo request")
            }
            val baos = ByteArrayOutputStream(2048)
            while (baos.size() < 32_768) {
                val chunk = try {
                    session.readPlaintext()
                } catch (_: IOException) {
                    break
                } ?: break
                if (chunk.isEmpty()) continue
                baos.write(chunk)
                val soFar = baos.toString(Charsets.UTF_8.name())
                if (expectJson) {
                    val body = extractHttpBody(soFar)
                    if (body.trim().startsWith("{") && body.trim().endsWith("}")) {
                        return body
                    }
                } else {
                    val body = extractRawHttpBody(soFar)
                    if (extractPlainTextIp(body) != null) {
                        return body
                    }
                }
            }
            val raw = baos.toString(Charsets.UTF_8.name())
            if (expectJson) extractHttpBody(raw) else extractRawHttpBody(raw)
        } finally {
            session.close()
        }
    }

    internal fun extractRawHttpBody(rawHttp: String): String {
        val sep = rawHttp.indexOf("\r\n\r\n")
        return if (sep >= 0) rawHttp.substring(sep + 4).trim() else rawHttp.trim()
    }

    internal fun extractPlainTextIp(rawBody: String): String? {
        val lines = rawBody.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            if (AmirProtocol.parseIpv4Literal(line) != null) return line
            if (line.contains(':') && line.length <= 45 &&
                line.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
            ) {
                return line
            }
        }
        return null
    }

    internal fun extractHttpBody(rawHttp: String): String {
        val rawBody = extractRawHttpBody(rawHttp)
        val startBrace = rawBody.indexOf('{')
        val endBrace = rawBody.lastIndexOf('}')
        return if (startBrace >= 0 && endBrace > startBrace) {
            rawBody.substring(startBrace, endBrace + 1)
        } else {
            rawBody.trim()
        }
    }

    internal fun parseGeoJson(jsonText: String): GeoLocationInfo? {
        if (jsonText.isBlank()) return null
        val fields = extractJsonStringFields(jsonText)
        val code = (fields["countryCode"] ?: fields["country_code"])
            .orEmpty()
            .trim()
            .uppercase(Locale.US)
        if (code.length != 2) return null

        val countryEn = fields["country"].orEmpty().trim()
            .ifBlank { Locale("", code).getDisplayCountry(Locale.ENGLISH) }
        val countryFa = persianCountryName(code, countryEn)
        val city = fields["city"].orEmpty().trim()
        val ip = (fields["query"] ?: fields["ip"]).orEmpty().trim()

        return GeoLocationInfo(
            countryCode = code,
            countryNameEn = countryEn,
            countryNameFa = countryFa,
            flagEmoji = countryCodeToFlagEmoji(code),
            city = city,
            ip = ip
        )
    }

    private fun extractJsonStringFields(json: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val regex = Regex("\"([A-Za-z0-9_]+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        for (match in regex.findAll(json)) {
            val key = match.groupValues[1]
            val rawVal = match.groupValues[2]
            result[key] = unescapeJsonString(rawVal)
        }
        return result
    }

    private fun unescapeJsonString(s: String): String {
        if (!s.contains('\\')) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val next = s[i + 1]) {
                    '"', '\\', '/' -> { sb.append(next); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < s.length) {
                            val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append(c)
                        i++
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    fun countryCodeToFlagEmoji(countryCode: String): String {
        val code = countryCode.trim().uppercase(Locale.US)
        if (code.length != 2 || code.any { it !in 'A'..'Z' }) return "🌐"
        val first = 0x1F1E6 + (code[0].code - 'A'.code)
        val second = 0x1F1E6 + (code[1].code - 'A'.code)
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    internal fun persianCountryName(code: String, fallbackEn: String): String {
        return PERSIAN_COUNTRIES[code]
            ?: Locale("", code).getDisplayCountry(Locale("fa")).takeIf { it.isNotBlank() && it != code }
            ?: fallbackEn
    }

    private val PERSIAN_COUNTRIES = mapOf(
        "DE" to "آلمان",
        "NL" to "هلند",
        "US" to "آمریکا",
        "GB" to "بریتانیا",
        "FR" to "فرانسه",
        "FI" to "فنلاند",
        "SE" to "سوئد",
        "NO" to "نروژ",
        "DK" to "دانمارک",
        "CH" to "سوئیس",
        "AT" to "اتریش",
        "BE" to "بلژیک",
        "IT" to "ایتالیا",
        "ES" to "اسپانیا",
        "PT" to "پرتغال",
        "PL" to "لهستان",
        "CZ" to "جمهوری چک",
        "IE" to "ایرلند",
        "LU" to "لوکزامبورگ",
        "RO" to "رومانی",
        "BG" to "بلغارستان",
        "HU" to "مجارستان",
        "GR" to "یونان",
        "TR" to "ترکیه",
        "AE" to "امارات",
        "QA" to "قطر",
        "BH" to "بحرین",
        "OM" to "عمان",
        "SA" to "عربستان",
        "IQ" to "عراق",
        "IR" to "ایران",
        "AM" to "ارمنستان",
        "GE" to "گرجستان",
        "AZ" to "آذربایجان",
        "RU" to "روسیه",
        "UA" to "اوکراین",
        "CA" to "کانادا",
        "AU" to "استرالیا",
        "NZ" to "نیوزیلند",
        "JP" to "ژاپن",
        "KR" to "کره جنوبی",
        "SG" to "سنگاپور",
        "HK" to "هنگ‌کنگ",
        "TW" to "تایوان",
        "IN" to "هند",
        "MY" to "مالزی",
        "ID" to "اندونزی",
        "TH" to "تایلند",
        "BR" to "برزیل",
        "MX" to "مکزیک",
        "ZA" to "آفریقای جنوبی",
        "CY" to "قبرس",
        "EE" to "استونی",
        "LV" to "لتونی",
        "LT" to "لیتوانی",
        "SK" to "اسلواکی",
        "SI" to "اسلوونی",
        "HR" to "کرواسی",
        "RS" to "صربستان",
        "MD" to "مولداوی",
        "AL" to "آلبانی",
        "IS" to "ایسلند",
        "IL" to "اسرائیل",
        "KZ" to "قزاقستان"
    )
}
