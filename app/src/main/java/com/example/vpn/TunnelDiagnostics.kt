package com.example.vpn

import android.os.Build
import com.example.model.GeoCacheState
import com.example.model.GeoLocationInfo
import com.example.model.GeoLookupOutcome
import com.example.model.TlsFragmentConfig
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * End-to-end dual tunnel geo-location diagnostics with IP-aware caching:
 * - Primary IP/Country: lightweight exit IP check + ip-api.com / ipwho.is with persistent cache.
 * - Secondary IP/Country: HTTPS probe to https://cloudflare.com/cdn-cgi/trace through the tunnel
 *   (extracts ip=, loc=, colo=).
 * - If the exit IP has not changed and both primary + Cloudflare Trace exist in cache, returns
 *   cached data immediately without redundant lookups.
 */
object TunnelDiagnostics {
    private const val TIMEOUT_MS = 9_000
    private const val IP_CHECK_TIMEOUT_MS = 5_000
    private const val CF_TRACE_HOST = "cloudflare.com"
    private const val CF_TRACE_PATH = "/cdn-cgi/trace"

    const val REAL_DELAY_HOST = "www.gstatic.com"
    const val REAL_DELAY_PORT = 443
    const val REAL_DELAY_PATH = "/generate_204"
    const val REAL_DELAY_URL = "https://www.gstatic.com/generate_204"

    private data class Endpoint(val host: String, val path: String)

    private val ipEndpoints = listOf(
        Endpoint("api.ipify.org", "/?format=text"),
        Endpoint("icanhazip.com", "/")
    )

    private val geoEndpoints = listOf(
        Endpoint("ip-api.com", "/json/?fields=status,country,countryCode,city,query"),
        Endpoint("ipwho.is", "/?fields=success,ip,country,country_code,city")
    )

    private val sslSocketFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, null, null)
        }.socketFactory
    }

    private val probeDialer: DirectAmirDialer by lazy { DirectAmirDialer() }

    fun routeCacheKey(profile: VpnProfile?): String {
        if (profile == null) return "none"
        return "${profile.id}|${profile.protocol.id}|${profile.proxyIp.trim()}|${profile.nat64Prefix.trim()}|${profile.workerHost.trim()}|${profile.useCleanIp}|${profile.cleanIp.trim()}"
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
            fetchSecondaryTrace = { fetchCloudflareTrace(activeProfile, connectedSocksPort) },
            onCacheUpdated = onCacheUpdated
        )
    }

    internal fun resolveWithProviders(
        routeKey: String,
        cache: GeoCacheState,
        fetchExitIp: () -> Result<String>,
        fetchFullGeo: () -> Result<GeoLocationInfo>,
        onCacheUpdated: (GeoCacheState) -> Unit,
        fetchSecondaryTrace: (() -> Result<GeoLocationInfo>)? = null
    ): Result<GeoLookupOutcome> {
        val ipRes = fetchExitIp()
        val currentIp = ipRes.getOrNull()?.trim().orEmpty()

        // Fast path: if exit IP matches a cached entry
        if (currentIp.isNotEmpty()) {
            val cachedByIp = cache.byIp[currentIp]
            if (cachedByIp != null) {
                if (cachedByIp.secondary != null || fetchSecondaryTrace == null) {
                    val updated = cache.copy(
                        byRoute = cache.byRoute + (routeKey to cachedByIp),
                        lastExitIp = currentIp
                    )
                    if (updated != cache) {
                        onCacheUpdated(updated)
                    }
                    return Result.success(GeoLookupOutcome(info = cachedByIp, fromCache = true))
                }
                // Cached entry predates dual-IP support -> enrich with Cloudflare Trace once & re-cache
                val trace = fetchSecondaryTrace().getOrNull()
                val enriched = if (trace != null) cachedByIp.copy(secondary = trace) else cachedByIp
                val updated = cache.copy(
                    byIp = cache.byIp + (currentIp to enriched),
                    byRoute = cache.byRoute + (routeKey to enriched),
                    lastExitIp = currentIp
                )
                if (updated != cache) {
                    onCacheUpdated(updated)
                }
                return Result.success(GeoLookupOutcome(info = enriched, fromCache = trace == null))
            }
        }

        // Launch Cloudflare Trace concurrently with Primary GeoIP lookup to keep detection snappy
        val traceRef = AtomicReference<Result<GeoLocationInfo>?>(null)
        val traceLatch = if (fetchSecondaryTrace != null) CountDownLatch(1) else null
        if (fetchSecondaryTrace != null && traceLatch != null) {
            Thread({
                try {
                    traceRef.set(fetchSecondaryTrace())
                } catch (e: Exception) {
                    traceRef.set(Result.failure(e))
                } finally {
                    traceLatch.countDown()
                }
            }, "palang-cf-trace").apply {
                isDaemon = true
                start()
            }
        }

        val fullRes = fetchFullGeo()
        traceLatch?.await(TIMEOUT_MS.toLong() + 1_500L, TimeUnit.MILLISECONDS)
        val traceInfo = traceRef.get()?.getOrNull()

        return fullRes.fold(
            onSuccess = { info ->
                val resolvedIp = info.ip.ifBlank { currentIp }
                val normalized = info.copy(
                    ip = resolvedIp,
                    secondary = traceInfo ?: info.secondary
                )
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
                if (traceInfo != null) {
                    val fallbackDual = traceInfo.copy(secondary = traceInfo)
                    val updated = cache.copy(
                        byRoute = cache.byRoute + (routeKey to fallbackDual)
                    )
                    onCacheUpdated(updated)
                    Result.success(GeoLookupOutcome(info = fallbackDual, fromCache = false))
                } else {
                    val routeCached = cache.byRoute[routeKey]
                    if (routeCached != null && currentIp.isEmpty()) {
                        Result.success(GeoLookupOutcome(info = routeCached, fromCache = true))
                    } else {
                        Result.failure(err)
                    }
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

    fun fetchCloudflareTrace(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?
    ): Result<GeoLocationInfo> {
        return runCatching {
            val rawBody = httpsGet(
                activeProfile = activeProfile,
                connectedSocksPort = connectedSocksPort,
                targetHost = CF_TRACE_HOST,
                path = CF_TRACE_PATH,
                timeoutMs = TIMEOUT_MS
            )
            parseCloudflareTrace(rawBody)
                ?: throw IOException("Unable to parse Cloudflare trace response")
        }
    }

    /**
     * Real Delay test via HTTPS GET https://www.gstatic.com/generate_204.
     * - Measures the exact 1-RTT HTTPS request -> HTTP 204 response latency over the established
     *   TLS tunnel (consistent across connected SOCKS5 and disconnected DirectAmir probes,
     *   without inflating the reading by cold TCP/SOCKS5/TLS setup handshakes).
     */
    fun measureRealDelay(
        profile: VpnProfile,
        connectedSocksPort: Int? = null,
        timeoutMs: Int = 8_000,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
        webCamouflage: WebCamouflageConfig = WebCamouflageConfig()
    ): Result<com.example.model.PingResult> {
        return runCatching {
            if (connectedSocksPort != null && connectedSocksPort in 1024..65535) {
                val socksSocket = openSocks5TunnelSocket(
                    socksPort = connectedSocksPort,
                    targetHost = REAL_DELAY_HOST,
                    targetPort = REAL_DELAY_PORT,
                    timeoutMs = timeoutMs
                )
                val rttMs = performHttps204Probe(
                    tunnelSocket = socksSocket,
                    targetHost = REAL_DELAY_HOST,
                    targetPort = REAL_DELAY_PORT,
                    path = REAL_DELAY_PATH,
                    timeoutMs = timeoutMs
                )
                val routeLabel = buildRouteLabel(profile)
                com.example.model.PingResult(
                    latencyMs = rttMs,
                    viaCleanIp = profile.useCleanIp && profile.cleanIpList.isNotEmpty(),
                    endpoint = routeLabel
                )
            } else {
                val dialer = if (upstreamProxy.isUsable || tlsFragment.isUsable || webCamouflage.isActive) {
                    DirectAmirDialer(
                        upstreamProxy = upstreamProxy,
                        tlsFragment = tlsFragment,
                        webCamouflage = webCamouflage
                    )
                } else {
                    probeDialer
                }
                val session = dialer.openTunnel(
                    profile = profile,
                    targetHost = REAL_DELAY_HOST,
                    targetPort = REAL_DELAY_PORT,
                    countAsActiveTunnel = false,
                    usePool = false
                )
                val viaClean = session.viaCleanIp
                val route = session.routeLabel
                val rttMs = measureHttps204OverSession(
                    session = session,
                    targetHost = REAL_DELAY_HOST,
                    targetPort = REAL_DELAY_PORT,
                    path = REAL_DELAY_PATH,
                    timeoutMs = timeoutMs
                )
                com.example.model.PingResult(
                    latencyMs = rttMs,
                    viaCleanIp = viaClean,
                    endpoint = route
                )
            }
        }
    }

    private fun buildRouteLabel(profile: VpnProfile): String {
        val cleanIps = profile.cleanIpList
        val base = if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            if (cleanIps.size > 1) "${cleanIps.size} Clean IPs" else "Clean IP (${cleanIps.first()})"
        } else {
            "Direct (${profile.workerHost.trim()})"
        }
        return if (profile.protocol.supportsProxyIp && profile.proxyIp.isNotBlank()) {
            "$base • Proxy ${profile.proxyIp.trim()}"
        } else {
            base
        }
    }

    private fun measureHttps204OverSession(
        session: DirectAmirSession,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int
    ): Long {
        val loopbackServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val localPort = loopbackServer.localPort
        loopbackServer.soTimeout = timeoutMs

        var acceptedSocket: Socket? = null
        val relayThread = Thread({
            var downThread: Thread? = null
            try {
                val peer = loopbackServer.accept()
                acceptedSocket = peer
                peer.tcpNoDelay = true
                peer.soTimeout = timeoutMs
                session.setReadTimeout(timeoutMs)

                downThread = Thread({
                    try {
                        val peerOut = peer.getOutputStream()
                        while (session.isOpen && !peer.isClosed) {
                            val chunk = session.readPlaintext() ?: break
                            if (chunk.isEmpty()) continue
                            peerOut.write(chunk)
                            peerOut.flush()
                        }
                    } catch (_: Exception) {
                    } finally {
                        runCatching { peer.shutdownOutput() }
                    }
                }, "palang-delay-relay-down").apply {
                    isDaemon = true
                    start()
                }

                val peerIn = peer.getInputStream()
                val buf = ByteArray(16_384)
                while (session.isOpen && !peer.isClosed) {
                    val n = try {
                        peerIn.read(buf)
                    } catch (_: IOException) {
                        break
                    }
                    if (n <= 0) break
                    if (!session.sendPlaintext(buf, 0, n)) break
                }
            } catch (_: Exception) {
            } finally {
                runCatching { acceptedSocket?.close() }
                session.close()
                runCatching { loopbackServer.close() }
                runCatching { downThread?.interrupt() }
            }
        }, "palang-delay-relay-up").apply {
            isDaemon = true
            start()
        }

        return try {
            val clientSocket = Socket()
            clientSocket.tcpNoDelay = true
            clientSocket.connect(InetSocketAddress("127.0.0.1", localPort), timeoutMs)
            clientSocket.soTimeout = timeoutMs
            performHttps204Probe(
                tunnelSocket = clientSocket,
                targetHost = targetHost,
                targetPort = targetPort,
                path = path,
                timeoutMs = timeoutMs
            )
        } finally {
            runCatching { acceptedSocket?.close() }
            session.close()
            runCatching { loopbackServer.close() }
            relayThread.interrupt()
        }
    }

    internal fun performHttps204Probe(
        tunnelSocket: Socket,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int
    ): Long {
        val cleanHost = targetHost.trim().trimEnd('.')
        val sslSocket = try {
            sslSocketFactory.createSocket(tunnelSocket, cleanHost, targetPort, true) as SSLSocket
        } catch (e: Exception) {
            runCatching { tunnelSocket.close() }
            throw e
        }
        return sslSocket.use { tls ->
            tls.tcpNoDelay = true
            tls.soTimeout = timeoutMs
            val params = tls.sslParameters
            if (cleanHost.isNotEmpty() &&
                AmirProtocol.parseIpv4Literal(cleanHost) == null &&
                AmirProtocol.parseIpv6Literal(cleanHost) == null
            ) {
                runCatching { params.serverNames = listOf(SNIHostName(cleanHost)) }
            }
            params.endpointIdentificationAlgorithm = "HTTPS"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                params.applicationProtocols = arrayOf("http/1.1")
            }
            tls.sslParameters = params
            tls.startHandshake()

            val httpReq = (
                "GET $path HTTP/1.1\r\n" +
                    "Host: $cleanHost\r\n" +
                    "User-Agent: Mozilla/5.0\r\n" +
                    "Accept: */*\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)
            val out = tls.getOutputStream()
            val input = tls.getInputStream()

            val rttStartNs = System.nanoTime()
            out.write(httpReq)
            out.flush()

            val statusLine = readFirstAsciiLine(input)
                ?: throw IOException("Empty response from https://$cleanHost$path")
            val rttMs = ((System.nanoTime() - rttStartNs) / 1_000_000L).coerceAtLeast(1L)

            val code = parseHttpStatusCode(statusLine)
                ?: throw IOException("Invalid HTTP status: ${statusLine.take(40)}")
            if (code != 204 && code != 200) {
                throw IOException("HTTP $code from https://$cleanHost$path")
            }
            rttMs
        }
    }

    private fun readFirstAsciiLine(input: java.io.InputStream): String? {
        val sb = StringBuilder(64)
        while (sb.length < 512) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                if (sb.isNotEmpty()) return sb.toString()
                continue
            }
            sb.append(b.toChar())
        }
        return sb.toString()
    }

    internal fun parseHttpStatusCode(statusLine: String): Int? {
        val trimmed = statusLine.trim()
        if (!trimmed.startsWith("HTTP/", ignoreCase = true)) return null
        val firstSpace = trimmed.indexOf(' ')
        if (firstSpace < 0) return null
        val rest = trimmed.substring(firstSpace + 1).trimStart()
        if (rest.length < 3) return null
        return rest.substring(0, 3).toIntOrNull()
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

    private fun httpsGet(
        activeProfile: VpnProfile?,
        connectedSocksPort: Int?,
        targetHost: String,
        path: String,
        timeoutMs: Int
    ): String {
        return if (connectedSocksPort != null && connectedSocksPort in 1024..65535) {
            httpsGetViaLocalSocks5(connectedSocksPort, targetHost, 443, path, timeoutMs)
        } else if (activeProfile != null) {
            httpsGetViaDirectAmir(activeProfile, targetHost, 443, path, timeoutMs)
        } else {
            throw IOException("No active VPN connection or config")
        }
    }

    internal fun openSocks5TunnelSocket(
        socksPort: Int,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int
    ): Socket {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val input = DataInputStream(socket.getInputStream())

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
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    internal fun performTlsHttpGet(
        tunnelSocket: Socket,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int,
        accept: String = "text/plain"
    ): String {
        val sslSocket = sslSocketFactory.createSocket(tunnelSocket, targetHost, targetPort, true) as SSLSocket
        return sslSocket.use { tls ->
            tls.tcpNoDelay = true
            tls.soTimeout = timeoutMs
            val params = tls.sslParameters
            val cleanHost = targetHost.trim().trimEnd('.')
            if (cleanHost.isNotEmpty() &&
                AmirProtocol.parseIpv4Literal(cleanHost) == null &&
                AmirProtocol.parseIpv6Literal(cleanHost) == null
            ) {
                runCatching { params.serverNames = listOf(SNIHostName(cleanHost)) }
            }
            params.endpointIdentificationAlgorithm = "HTTPS"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                params.applicationProtocols = arrayOf("http/1.1")
            }
            tls.sslParameters = params
            tls.startHandshake()

            val httpReq = (
                "GET $path HTTP/1.1\r\n" +
                    "Host: $cleanHost\r\n" +
                    "User-Agent: PalaNG/2.0\r\n" +
                    "Accept: $accept\r\n" +
                    "Accept-Encoding: identity\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)
            val out = tls.getOutputStream()
            out.write(httpReq)
            out.flush()

            val input = tls.getInputStream()
            val baos = ByteArrayOutputStream(2048)
            val buf = ByteArray(4096)
            while (baos.size() < 65_536) {
                val n = try {
                    input.read(buf)
                } catch (_: IOException) {
                    break
                }
                if (n <= 0) break
                baos.write(buf, 0, n)
            }
            extractDecodedHttpBody(baos.toString(Charsets.UTF_8.name()))
        }
    }

    internal fun httpsGetViaLocalSocks5(
        socksPort: Int,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int,
        accept: String = "text/plain"
    ): String {
        val rawSocket = openSocks5TunnelSocket(socksPort, targetHost, targetPort, timeoutMs)
        return performTlsHttpGet(rawSocket, targetHost, targetPort, path, timeoutMs, accept)
    }

    private fun httpsGetViaDirectAmir(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int
    ): String {
        val dialer = DirectAmirDialer()
        val session = dialer.openTunnel(
            profile = profile,
            targetHost = targetHost,
            targetPort = targetPort,
            countAsActiveTunnel = false,
            usePool = false
        )
        val loopbackServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val localPort = loopbackServer.localPort
        loopbackServer.soTimeout = timeoutMs

        var acceptedSocket: Socket? = null
        val relayThread = Thread({
            try {
                val peer = loopbackServer.accept()
                acceptedSocket = peer
                peer.tcpNoDelay = true
                peer.soTimeout = timeoutMs
                session.setReadTimeout(timeoutMs)

                val downThread = Thread({
                    try {
                        val peerOut = peer.getOutputStream()
                        while (session.isOpen && !peer.isClosed) {
                            val chunk = session.readPlaintext() ?: break
                            if (chunk.isNotEmpty()) {
                                peerOut.write(chunk)
                                peerOut.flush()
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        runCatching { peer.shutdownOutput() }
                    }
                }, "palang-tls-relay-down").apply {
                    isDaemon = true
                    start()
                }

                val peerIn = peer.getInputStream()
                val buf = ByteArray(16_384)
                while (session.isOpen && !peer.isClosed) {
                    val n = try {
                        peerIn.read(buf)
                    } catch (_: IOException) {
                        break
                    }
                    if (n <= 0) break
                    if (!session.sendPlaintext(buf, 0, n)) break
                }
                downThread.join(150L)
            } catch (_: Exception) {
            } finally {
                runCatching { acceptedSocket?.close() }
                session.close()
                runCatching { loopbackServer.close() }
            }
        }, "palang-tls-relay-up").apply {
            isDaemon = true
            start()
        }

        return try {
            val clientSocket = Socket()
            clientSocket.tcpNoDelay = true
            clientSocket.connect(InetSocketAddress("127.0.0.1", localPort), timeoutMs)
            clientSocket.soTimeout = timeoutMs
            performTlsHttpGet(clientSocket, targetHost, targetPort, path, timeoutMs)
        } finally {
            runCatching { acceptedSocket?.close() }
            session.close()
            runCatching { loopbackServer.close() }
            relayThread.interrupt()
        }
    }

    internal fun httpGetViaLocalSocks5(
        socksPort: Int,
        targetHost: String,
        targetPort: Int,
        path: String,
        timeoutMs: Int,
        expectJson: Boolean
    ): String {
        val socket = openSocks5TunnelSocket(socksPort, targetHost, targetPort, timeoutMs)
        return socket.use { s ->
            val out = s.getOutputStream()
            val input = s.getInputStream()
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
            if (expectJson) extractHttpBody(raw) else extractDecodedHttpBody(raw)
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
                    val body = extractDecodedHttpBody(soFar)
                    if (extractPlainTextIp(body) != null) {
                        return body
                    }
                }
            }
            val raw = baos.toString(Charsets.UTF_8.name())
            if (expectJson) extractHttpBody(raw) else extractDecodedHttpBody(raw)
        } finally {
            session.close()
        }
    }

    internal fun extractRawHttpBody(rawHttp: String): String {
        val sep = rawHttp.indexOf("\r\n\r\n")
        return if (sep >= 0) rawHttp.substring(sep + 4).trim() else rawHttp.trim()
    }

    internal fun extractDecodedHttpBody(rawHttp: String): String {
        val sep = rawHttp.indexOf("\r\n\r\n")
        if (sep < 0) return rawHttp.trim()
        val headers = rawHttp.substring(0, sep)
        val body = rawHttp.substring(sep + 4)
        val isChunked = headers.contains("transfer-encoding:", ignoreCase = true) &&
            headers.contains("chunked", ignoreCase = true)
        return if (isChunked) decodeChunkedBody(body).trim() else body.trim()
    }

    private fun decodeChunkedBody(chunked: String): String {
        val out = StringBuilder(chunked.length)
        var pos = 0
        while (pos < chunked.length) {
            val lineEnd = chunked.indexOf("\r\n", pos)
            if (lineEnd < 0) {
                out.append(chunked.substring(pos))
                break
            }
            val sizeToken = chunked.substring(pos, lineEnd).substringBefore(';').trim()
            val chunkSize = sizeToken.toIntOrNull(16) ?: break
            if (chunkSize <= 0) break
            val dataStart = lineEnd + 2
            val dataEnd = minOf(dataStart + chunkSize, chunked.length)
            out.append(chunked, dataStart, dataEnd)
            pos = dataEnd
            if (pos + 2 <= chunked.length && chunked[pos] == '\r' && chunked[pos + 1] == '\n') {
                pos += 2
            }
        }
        return if (out.isNotEmpty()) out.toString() else chunked
    }

    internal fun parseCloudflareTrace(rawBody: String): GeoLocationInfo? {
        if (rawBody.isBlank()) return null
        val fields = LinkedHashMap<String, String>()
        for (line in rawBody.lines()) {
            val eq = line.indexOf('=')
            if (eq > 0) {
                val key = line.substring(0, eq).trim().lowercase(Locale.US)
                val value = line.substring(eq + 1).trim()
                if (value.isNotEmpty()) fields[key] = value
            }
        }
        val ip = fields["ip"].orEmpty()
        val locRaw = fields["loc"].orEmpty().uppercase(Locale.US)
        val colo = fields["colo"].orEmpty().uppercase(Locale.US)
        if (ip.isBlank() && locRaw.length != 2) return null

        val validCode = locRaw.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } } ?: "XX"
        val countryEn = if (validCode == "XX") {
            "Unknown"
        } else {
            Locale("", validCode).getDisplayCountry(Locale.ENGLISH).ifBlank { validCode }
        }
        val countryFa = if (validCode == "XX") {
            "نامشخص"
        } else {
            persianCountryName(validCode, countryEn)
        }

        return GeoLocationInfo(
            countryCode = validCode,
            countryNameEn = countryEn,
            countryNameFa = countryFa,
            flagEmoji = if (validCode == "XX") "🌐" else countryCodeToFlagEmoji(validCode),
            city = "",
            ip = ip,
            colo = colo
        )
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
        val rawBody = extractDecodedHttpBody(rawHttp)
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
