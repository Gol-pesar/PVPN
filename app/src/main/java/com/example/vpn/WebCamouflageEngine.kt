package com.example.vpn

import android.os.Build
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.LogLevel
import com.example.model.TlsFragmentConfig
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Web Browsing Simulation (anti-DPI / Cloudflare IPv4 throttling camouflage) engine:
 *
 * 1. Authentic Chrome-on-Android HTTP/1.1 WebSocket Upgrade headers & natural cache-buster query
 * 2. Variable browser-like WebSocket/TLS frame sizing (breaking flat 64 KB VPN packet signatures)
 * 3. Staggered browser-like connection pooling + proactive idle TTL recycling to prevent
 *    ISP per-flow IPv4 packet-loss / blackholing
 * 4. Genuine HTTPS cover browsing requests (document + subresource over HTTP/1.1 keep-alive)
 *    to the exact same Cloudflare Worker host / Clean IP so ISP flow tables see normal web surfing.
 */
object WebCamouflageEngine {

    data class BrowserPersona(
        val chromeMajor: Int,
        val userAgent: String,
        val secChUa: String,
        val acceptLanguage: String
    )

    val BROWSER_PERSONAS: List<BrowserPersona> = listOf(
        BrowserPersona(
            chromeMajor = 135,
            userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36",
            secChUa = "\"Google Chrome\";v=\"135\", \"Not-A.Brand\";v=\"8\", \"Chromium\";v=\"135\"",
            acceptLanguage = "en-US,en;q=0.9,fa;q=0.8"
        ),
        BrowserPersona(
            chromeMajor = 134,
            userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36",
            secChUa = "\"Chromium\";v=\"134\", \"Not:A-Brand\";v=\"24\", \"Google Chrome\";v=\"134\"",
            acceptLanguage = "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7"
        ),
        BrowserPersona(
            chromeMajor = 133,
            userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36",
            secChUa = "\"Not(A:Brand\";v=\"99\", \"Google Chrome\";v=\"133\", \"Chromium\";v=\"133\"",
            acceptLanguage = "en-US,en;q=0.9"
        ),
        BrowserPersona(
            chromeMajor = 132,
            userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Mobile Safari/537.36",
            secChUa = "\"Not A(Brand\";v=\"8\", \"Chromium\";v=\"132\", \"Google Chrome\";v=\"132\"",
            acceptLanguage = "en-GB,en-US;q=0.9,en;q=0.8,fa;q=0.7"
        )
    )

    private val DEFAULT_DOC_PATHS = listOf("/", "/index.html")
    private val DEFAULT_ASSET_PATHS = listOf("/favicon.ico", "/robots.txt", "/manifest.json", "/sitemap.xml")

    private const val COVER_CONNECT_TIMEOUT_MS = 4_500
    private const val COVER_READ_TIMEOUT_MS = 4_500
    private const val MAX_COVER_BODY_DRAIN_BYTES = 48 * 1024

    fun pickPersona(randomInt: Int = ThreadLocalRandom.current().nextInt(BROWSER_PERSONAS.size)): BrowserPersona {
        val idx = ((randomInt % BROWSER_PERSONAS.size) + BROWSER_PERSONAS.size) % BROWSER_PERSONAS.size
        return BROWSER_PERSONAS[idx]
    }

    /**
     * Appends a browser-like cache-busting query token to the WebSocket path when camouflage is active,
     * preserving the user's configured path and existing query parameters.
     */
    fun buildBrowserWsPath(
        basePathAndQuery: String,
        camouflage: WebCamouflageConfig,
        tokenInt: Int = ThreadLocalRandom.current().nextInt(0x10000, 0xFFFFF),
        versionHint: Int = ThreadLocalRandom.current().nextInt(1, 5)
    ): String {
        val cleanBase = basePathAndQuery.ifBlank { "/" }
        if (!camouflage.isActive) return cleanBase
        val sep = if (cleanBase.contains('?')) '&' else '?'
        val tokenHex = Integer.toHexString(tokenInt and 0xFFFFF)
        return "$cleanBase${sep}v=$versionHint&_cb=$tokenHex"
    }

    /**
     * Builds the HTTP/1.1 WebSocket Upgrade request.
     * When [camouflage] is active, emits authentic Chrome-on-Android headers in Chrome's native order.
     */
    fun buildWsUpgradeRequest(
        pathAndQuery: String,
        hostHeader: String,
        isTls: Boolean,
        wsKey: String,
        subprotocol: String,
        camouflage: WebCamouflageConfig,
        persona: BrowserPersona = pickPersona()
    ): String {
        if (!camouflage.isActive) {
            return buildString(256) {
                append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n")
                append("\r\n")
            }
        }

        val scheme = if (isTls) "https" else "http"
        val effectivePath = buildBrowserWsPath(pathAndQuery, camouflage)
        return buildString(512) {
            append("GET ").append(effectivePath).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("Connection: Upgrade\r\n")
            append("Pragma: no-cache\r\n")
            append("Cache-Control: no-cache\r\n")
            append("User-Agent: ").append(persona.userAgent).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Origin: ").append(scheme).append("://").append(hostHeader).append("\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("Accept-Encoding: gzip, deflate, br, zstd\r\n")
            append("Accept-Language: ").append(persona.acceptLanguage).append("\r\n")
            append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
            append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n")
            append("\r\n")
        }
    }

    /**
     * Builds an authentic Chrome Android HTTPS GET request for normal web browsing cover traffic.
     */
    fun buildBrowserCoverHttpRequest(
        hostHeader: String,
        path: String,
        isDocumentNavigation: Boolean,
        persona: BrowserPersona = pickPersona(),
        keepAlive: Boolean = true
    ): String {
        val safePath = if (path.startsWith("/")) path else "/$path"
        val accept = when {
            isDocumentNavigation ->
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8"
            safePath.endsWith(".ico", ignoreCase = true) || safePath.endsWith(".png", ignoreCase = true) ->
                "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
            safePath.endsWith(".json", ignoreCase = true) ->
                "application/manifest+json,application/json,*/*;q=0.8"
            else ->
                "text/plain,*/*;q=0.8"
        }
        return buildString(512) {
            append("GET ").append(safePath).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n")
            append("sec-ch-ua: ").append(persona.secChUa).append("\r\n")
            append("sec-ch-ua-mobile: ?1\r\n")
            append("sec-ch-ua-platform: \"Android\"\r\n")
            if (isDocumentNavigation) {
                append("Upgrade-Insecure-Requests: 1\r\n")
            }
            append("User-Agent: ").append(persona.userAgent).append("\r\n")
            append("Accept: ").append(accept).append("\r\n")
            if (isDocumentNavigation) {
                append("Sec-Fetch-Site: none\r\n")
                append("Sec-Fetch-Mode: navigate\r\n")
                append("Sec-Fetch-User: ?1\r\n")
                append("Sec-Fetch-Dest: document\r\n")
            } else {
                append("Sec-Fetch-Site: same-origin\r\n")
                append("Sec-Fetch-Mode: no-cors\r\n")
                append("Sec-Fetch-Dest: ").append(if (safePath.endsWith(".ico", ignoreCase = true)) "image" else "empty").append("\r\n")
                append("Referer: https://").append(hostHeader).append("/\r\n")
            }
            append("Accept-Encoding: identity\r\n")
            append("Accept-Language: ").append(persona.acceptLanguage).append("\r\n")
            append("\r\n")
        }
    }

    /**
     * Picks the outgoing WebSocket binary frame chunk size.
     * When packet shaping is enabled, produces browser-like variable TLS record sizes instead of
     * rigid 64 KB VPN walls that ISP QoS/DPI shapers throttle on Cloudflare IPv4.
     */
    fun pickFrameChunkSize(
        remainingBytes: Int,
        camouflage: WebCamouflageConfig,
        rng: kotlin.random.Random? = null
    ): Int {
        if (remainingBytes <= 0) return 0
        if (!camouflage.isActive || !camouflage.shapePackets) {
            return minOf(AmirProtocol.CHUNK_SIZE, remainingBytes)
        }
        val lo = camouflage.minFrameBytes.coerceAtLeast(512)
        val hi = camouflage.maxFrameBytes.coerceAtLeast(lo)
        val chosen = if (lo == hi) {
            lo
        } else if (rng != null) {
            rng.nextInt(lo, hi + 1)
        } else {
            ThreadLocalRandom.current().nextInt(lo, hi + 1)
        }
        return minOf(chosen, remainingBytes)
    }

    /**
     * Computes optional subtle micro-pacing (ms) between consecutive chunks of a large burst write.
     * Keeps interactive traffic at 0ms while smoothing huge upload bursts in Balanced/Strict modes.
     */
    fun pickInterFramePacingMs(
        chunkIndex: Int,
        camouflage: WebCamouflageConfig,
        rng: kotlin.random.Random? = null
    ): Long {
        if (!camouflage.isActive || !camouflage.shapePackets || chunkIndex <= 0) return 0L
        return when (camouflage.level) {
            WebCamouflageLevel.LIGHT -> 0L
            WebCamouflageLevel.BALANCED -> {
                // Only add 0-2ms smoothing after the first 2 chunks so normal requests have 0ms overhead.
                if (chunkIndex < 2) 0L
                else (rng?.nextInt(0, 3) ?: ThreadLocalRandom.current().nextInt(0, 3)).toLong()
            }
            WebCamouflageLevel.STRICT -> {
                (rng?.nextInt(1, 5) ?: ThreadLocalRandom.current().nextInt(1, 5)).toLong()
            }
        }
    }

    /**
     * Computes staggered startup delay for WebSocket pool worker index (1-based) so connection
     * establishment mirrors natural browser tab fetches instead of a robotic simultaneous burst.
     */
    fun poolStaggerDelayMs(workerIndex: Int, camouflage: WebCamouflageConfig): Long {
        if (!camouflage.isActive || workerIndex <= 1) return 0L
        val base = when (camouflage.level) {
            WebCamouflageLevel.LIGHT -> 50L
            WebCamouflageLevel.BALANCED -> 95L
            WebCamouflageLevel.STRICT -> 140L
        }
        val jitter = ThreadLocalRandom.current().nextLong(20L, 85L)
        return (workerIndex - 1) * base + jitter
    }

    /**
     * Executes a genuine Chrome-like HTTPS web browsing session against the profile's Cloudflare
     * Worker host (or Clean IP + Worker SNI): fetches a document page and, if keep-alive is open,
     * a realistic follow-up subresource (favicon/robots/manifest) on the same TLS socket.
     */
    fun performBrowserCoverSession(
        profile: VpnProfile,
        camouflage: WebCamouflageConfig,
        sslContext: SSLContext,
        tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) }
    ): Result<Int> = runCatching {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val urlHost = uri.host?.takeIf { it.isNotBlank() } ?: profile.workerHost.trim()
        val sniHost = profile.workerHost.trim().ifEmpty { urlHost }
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val cleanIps = profile.cleanIpList
        val dialHost = if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            cleanIps[ThreadLocalRandom.current().nextInt(cleanIps.size)]
        } else {
            urlHost
        }

        val raw = Socket()
        var activeSocket: Socket = raw
        try {
            socketProtector?.invoke(raw)
            raw.tcpNoDelay = true
            raw.soTimeout = COVER_READ_TIMEOUT_MS

            if (upstreamProxy.isUsable) {
                val proxyAddr = InetAddress.getByName(upstreamProxy.host.trim())
                raw.connect(InetSocketAddress(proxyAddr, upstreamProxy.port), COVER_CONNECT_TIMEOUT_MS)
                raw.soTimeout = COVER_READ_TIMEOUT_MS
                UpstreamProxyConnector.establishTunnel(
                    socket = raw,
                    upstream = upstreamProxy,
                    targetHost = dialHost,
                    targetPort = port
                )
            } else {
                val addr = InetAddress.getByName(dialHost)
                raw.connect(InetSocketAddress(addr, port), COVER_CONNECT_TIMEOUT_MS)
                raw.soTimeout = COVER_READ_TIMEOUT_MS
            }

            if (isTls) {
                val cleanSni = sniHost.trim().trimEnd('.')
                if (tlsFragment.isUsable) {
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = raw,
                        sslContext = sslContext,
                        sniHost = cleanSni,
                        port = port,
                        fragmentConfig = tlsFragment
                    )
                    activeSocket = fragTls
                    fragTls.tcpNoDelay = true
                    fragTls.soTimeout = COVER_READ_TIMEOUT_MS
                    fragTls.startHandshake()
                } else {
                    val sslSocket = sslContext.socketFactory.createSocket(raw, cleanSni, port, true) as SSLSocket
                    activeSocket = sslSocket
                    sslSocket.tcpNoDelay = true
                    sslSocket.soTimeout = COVER_READ_TIMEOUT_MS
                    val params = sslSocket.sslParameters
                    if (cleanSni.isNotEmpty() &&
                        AmirProtocol.parseIpv4Literal(cleanSni) == null &&
                        AmirProtocol.parseIpv6Literal(cleanSni) == null
                    ) {
                        runCatching { params.serverNames = listOf(SNIHostName(cleanSni)) }
                    }
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        params.applicationProtocols = arrayOf("http/1.1")
                    }
                    sslSocket.sslParameters = params
                    sslSocket.startHandshake()
                }
            }

            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) sniHost else "$sniHost:$port"
            val persona = pickPersona()
            val customPath = camouflage.normalizedCoverPath()
            val docPath = customPath.ifEmpty {
                DEFAULT_DOC_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_DOC_PATHS.size)]
            }
            val wantFollowUp = camouflage.level != WebCamouflageLevel.LIGHT

            val input = BufferedInputStream(activeSocket.getInputStream(), 8_192)
            val out = activeSocket.getOutputStream()

            // Request 1: Normal document navigation (just like opening the website in Chrome)
            val docReq = buildBrowserCoverHttpRequest(
                hostHeader = hostHeader,
                path = docPath,
                isDocumentNavigation = true,
                persona = persona,
                keepAlive = wantFollowUp
            )
            out.write(docReq.toByteArray(Charsets.US_ASCII))
            out.flush()

            val firstResp = drainHttpResponse(input)
            if (firstResp.statusCode <= 0) {
                throw IOException("Invalid HTTP cover response")
            }

            // Request 2 (Keep-Alive subresource): mimics Chrome immediately requesting favicon/robots
            if (wantFollowUp && !firstResp.connectionClose && firstResp.drainedCleanly) {
                val parsePauseMs = ThreadLocalRandom.current().nextLong(70L, 190L)
                Thread.sleep(parsePauseMs)
                val assetPath = DEFAULT_ASSET_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_ASSET_PATHS.size)]
                val assetReq = buildBrowserCoverHttpRequest(
                    hostHeader = hostHeader,
                    path = assetPath,
                    isDocumentNavigation = false,
                    persona = persona,
                    keepAlive = false
                )
                runCatching {
                    out.write(assetReq.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    drainHttpResponse(input)
                }
            }

            firstResp.statusCode
        } finally {
            runCatching { activeSocket.close() }
            runCatching { raw.close() }
        }
    }

    private data class CoverHttpMeta(
        val statusCode: Int,
        val connectionClose: Boolean,
        val drainedCleanly: Boolean
    )

    private fun drainHttpResponse(input: BufferedInputStream): CoverHttpMeta {
        val statusLine = readAsciiLine(input) ?: return CoverHttpMeta(0, true, false)
        val statusCode = TunnelDiagnostics.parseHttpStatusCode(statusLine) ?: 0
        var contentLength = -1L
        var isChunked = false
        var connectionClose = false

        while (true) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val name = line.substring(0, colon).trim().lowercase(Locale.US)
                val value = line.substring(colon + 1).trim()
                when (name) {
                    "content-length" -> contentLength = value.toLongOrNull() ?: -1L
                    "transfer-encoding" -> if (value.contains("chunked", ignoreCase = true)) isChunked = true
                    "connection" -> if (value.contains("close", ignoreCase = true)) connectionClose = true
                }
            }
        }

        if (statusCode == 204 || statusCode == 304) {
            return CoverHttpMeta(statusCode, connectionClose, true)
        }

        val buf = ByteArray(4096)
        return when {
            contentLength >= 0L -> {
                val target = minOf(contentLength, MAX_COVER_BODY_DRAIN_BYTES.toLong())
                var remaining = target
                while (remaining > 0L) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    remaining -= n
                }
                val clean = remaining == 0L && contentLength <= MAX_COVER_BODY_DRAIN_BYTES.toLong()
                CoverHttpMeta(statusCode, connectionClose || !clean, clean)
            }
            isChunked -> {
                var drained = 0
                var clean = false
                while (drained < MAX_COVER_BODY_DRAIN_BYTES) {
                    val sizeLine = readAsciiLine(input) ?: break
                    val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                    if (chunkSize == 0) {
                        // Consume trailing CRLF after terminating 0-size chunk
                        readAsciiLine(input)
                        clean = true
                        break
                    }
                    var rem = chunkSize
                    while (rem > 0 && drained < MAX_COVER_BODY_DRAIN_BYTES) {
                        val n = input.read(buf, 0, minOf(buf.size, rem))
                        if (n <= 0) break
                        rem -= n
                        drained += n
                    }
                    if (rem > 0) break
                    readAsciiLine(input)
                }
                CoverHttpMeta(statusCode, connectionClose || !clean, clean)
            }
            else -> {
                // Unknown length: read briefly up to cap and mark connection non-reusable
                var drained = 0
                while (drained < 8_192) {
                    val n = runCatching { input.read(buf, 0, minOf(buf.size, 8_192 - drained)) }.getOrDefault(-1)
                    if (n <= 0) break
                    drained += n
                }
                CoverHttpMeta(statusCode, true, false)
            }
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val sb = StringBuilder(96)
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            if (sb.length < 2048) {
                sb.append(b.toChar())
            }
        }
    }
}

/**
 * Background cover-browsing loop bound to a live [DirectAmirDialer] pool.
 * Periodically executes authentic Chrome HTTPS requests to the Worker host / Clean IP
 * at randomized human-like intervals so ISP flow analyzers observe ordinary web browsing.
 */
internal class WebCamouflageCoverScheduler(
    private val profile: VpnProfile,
    private val camouflage: WebCamouflageConfig,
    private val sslContext: SSLContext,
    private val tlsFragment: TlsFragmentConfig,
    private val upstreamProxy: UpstreamProxyConfig,
    private val socketProtector: ((Socket) -> Boolean)?
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun start() {
        if (!camouflage.isActive || !camouflage.sendCoverTraffic) return
        if (!running.compareAndSet(false, true)) return

        workerThread = Thread({
            var loggedInitial = false
            // Brief initial jitter so the cover request overlaps naturally with early tunnel setup
            try {
                Thread.sleep(ThreadLocalRandom.current().nextLong(250L, 750L))
            } catch (_: InterruptedException) {
                return@Thread
            }
            while (running.get()) {
                val res = WebCamouflageEngine.performBrowserCoverSession(
                    profile = profile,
                    camouflage = camouflage,
                    sslContext = sslContext,
                    tlsFragment = tlsFragment,
                    upstreamProxy = upstreamProxy,
                    socketProtector = socketProtector
                )
                if (!loggedInitial && res.isSuccess) {
                    loggedInitial = true
                    VpnStateStore.log(
                        LogLevel.INFO,
                        "WEBSIM",
                        "Web browsing cover active (HTTP ${res.getOrNull()} -> ${profile.workerHost})"
                    )
                }
                if (!running.get()) break
                val lo = camouflage.coverIntervalMinMs.coerceAtLeast(5_000L)
                val hi = camouflage.coverIntervalMaxMs.coerceAtLeast(lo + 1_000L)
                val waitMs = ThreadLocalRandom.current().nextLong(lo, hi + 1L)
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "palang-web-camo-cover").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        val t = workerThread
        workerThread = null
        t?.interrupt()
    }
}
