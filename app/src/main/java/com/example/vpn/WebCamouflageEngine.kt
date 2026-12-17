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
import kotlin.random.Random

/**
 * Zero-Lag Phantom Anti-DPI Engine:
 *
 * 1. Authentic Chrome-on-Android HTTP/1.1 WebSocket Upgrade headers & natural cache-buster query
 * 2. Zero-Sleep Adaptive Burst Framing (randomizes outgoing WebSocket frame sizes in 12-56 KB
 *    at full wire speed with ZERO artificial sleeps)
 * 3. Lightweight RFC 6455 control PING helper for idle/upload-only NAT keepalive
 * 4. Optional calm background HTTPS cover browsing (OFF by default to avoid CGNAT churn)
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
    private val DEFAULT_ASSET_PATHS = listOf("/favicon.ico", "/robots.txt", "/manifest.json")

    private const val COVER_CONNECT_TIMEOUT_MS = 4_500
    private const val COVER_READ_TIMEOUT_MS = 4_500
    private const val MAX_COVER_BODY_DRAIN_BYTES = 32 * 1024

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
     * When [camouflage] is active, emits authentic Chrome-on-Android headers in Chrome's native order
     * (deliberately omitting permessage-deflate so raw RFC 6455 binary framing is preserved).
     */
    fun buildWsUpgradeRequest(
        pathAndQuery: String,
        hostHeader: String,
        isTls: Boolean,
        wsKey: String,
        subprotocol: String,
        camouflage: WebCamouflageConfig,
        persona: BrowserPersona = pickPersona(),
        afterPrelude: Boolean = false
    ): String {
        if (!camouflage.isActive) {
            return buildString(320) {
                append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("User-Agent: ").append(BROWSER_PERSONAS[0].userAgent).append("\r\n")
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
        return buildString(560) {
            append("GET ").append(effectivePath).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("Connection: Upgrade\r\n")
            append("Pragma: no-cache\r\n")
            append("Cache-Control: no-cache\r\n")
            append("User-Agent: ").append(persona.userAgent).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Origin: ").append(scheme).append("://").append(hostHeader).append("\r\n")
            if (afterPrelude) {
                append("Referer: ").append(scheme).append("://").append(hostHeader).append("/\r\n")
            }
            append("Sec-WebSocket-Version: 13\r\n")
            append("Accept-Encoding: gzip, deflate, br, zstd\r\n")
            append("Accept-Language: ").append(persona.acceptLanguage).append("\r\n")
            append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
            append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n")
            append("\r\n")
        }
    }

    /**
     * Trojan-Web Same-Socket HTTP Prelude:
     * Sends a 100% genuine Chrome HTTPS navigation (`GET / HTTP/1.1` with `Connection: keep-alive`)
     * on the ALREADY-OPEN TLS socket and drains the Cloudflare/Worker HTTP response cleanly.
     *
     * Why this works against DPI:
     * Stateful ISP classifiers evaluate a TCP/TLS connection during its first 5-10 packets.
     * Seeing a real HTTPS document download (`GET /` -> HTML/HTTP response) classifies the TCP flow
     * as normal web browsing BEFORE the WebSocket Upgrade runs on the exact same persistent socket!
     *
     * Returns `true` ONLY if the server kept the HTTP/1.1 socket alive and the body drained cleanly
     * so the next request (`Upgrade: websocket`) can reuse this exact socket safely.
     */
    fun performSameSocketWebPrelude(
        input: BufferedInputStream,
        rawOutput: java.io.OutputStream,
        hostHeader: String,
        camouflage: WebCamouflageConfig,
        persona: BrowserPersona = pickPersona()
    ): Boolean {
        val customPath = camouflage.normalizedCoverPath()
        val docPath = customPath.ifEmpty {
            DEFAULT_DOC_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_DOC_PATHS.size)]
        }
        val req = buildBrowserCoverHttpRequest(
            hostHeader = hostHeader,
            path = docPath,
            isDocumentNavigation = true,
            persona = persona,
            keepAlive = true
        )
        rawOutput.write(req.toByteArray(Charsets.US_ASCII))
        rawOutput.flush()
        val resp = drainHttpResponse(input)
        // Only safe to reuse this socket for WS Upgrade when server sent an explicit HTTP status,
        // did NOT say `Connection: close`, and we drained the exact body boundary cleanly.
        return resp.statusCode in 200..499 && !resp.connectionClose && resp.drainedCleanly
    }

    /**
     * Ghost-Framing RFC 6455 Unsolicited PONG Chaff:
     * Per RFC 6455 §5.5.3, unsolicited masked PONG frames (`0x8A`, 0..125B random payload) are
     * completely legal and silently absorbed by Cloudflare's edge WebSocket terminator before
     * reaching Worker JS. Coalescing them into the SAME TLS `write()` buffer morphs the outer
     * TLS Application Data record length to obliterate TLS-in-TLS packet-size fingerprinting!
     */
    fun buildGhostPongChaff(
        frameCount: Int = 1,
        minPayloadLen: Int = 24,
        maxPayloadLen: Int = 116,
        rng: Random? = null
    ): ByteArray {
        val count = frameCount.coerceIn(1, 4)
        val lo = minPayloadLen.coerceIn(4, 125)
        val hi = maxPayloadLen.coerceIn(lo, 125)
        if (count == 1) {
            val len = if (lo == hi) lo else nextInt(rng, lo, hi + 1)
            return buildMaskedControlFrame(0xA, len, rng)
        }
        val frames = Array(count) {
            val len = if (lo == hi) lo else nextInt(rng, lo, hi + 1)
            buildMaskedControlFrame(0xA, len, rng)
        }
        val total = frames.sumOf { it.size }
        val out = ByteArray(total)
        var off = 0
        for (f in frames) {
            System.arraycopy(f, 0, out, off, f.size)
            off += f.size
        }
        return out
    }

    /**
     * Builds an authentic Chrome Android HTTPS GET request for optional cover traffic.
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
     * Builds a single RFC 6455 masked WebSocket control frame (`opcode = 0x9` PING or `0xA` PONG)
     * with randomized entropy payload (0..125 bytes per RFC 6455 §5.5).
     */
    fun buildMaskedControlFrame(
        opcode: Int,
        payloadLen: Int,
        rng: Random? = null
    ): ByteArray {
        val safeLen = payloadLen.coerceIn(0, 125)
        val out = ByteArray(2 + 4 + safeLen)
        out[0] = (0x80 or (opcode and 0x0F)).toByte()
        out[1] = (0x80 or safeLen).toByte()
        val maskInt = rng?.nextInt() ?: ThreadLocalRandom.current().nextInt()
        val m0 = (maskInt ushr 24) and 0xFF
        val m1 = (maskInt ushr 16) and 0xFF
        val m2 = (maskInt ushr 8) and 0xFF
        val m3 = maskInt and 0xFF
        out[2] = m0.toByte()
        out[3] = m1.toByte()
        out[4] = m2.toByte()
        out[5] = m3.toByte()
        if (safeLen > 0) {
            val raw = ByteArray(safeLen)
            if (rng != null) rng.nextBytes(raw) else ThreadLocalRandom.current().nextBytes(raw)
            for (i in 0 until safeLen) {
                val m = when (i and 3) {
                    0 -> m0; 1 -> m1; 2 -> m2; else -> m3
                }
                out[6 + i] = (raw[i].toInt() xor m).toByte()
            }
        }
        return out
    }

    /**
     * Zero-Sleep Adaptive Burst Framing:
     * Randomizes outgoing WebSocket binary frame sizes inside high-throughput `12 KB..56 KB` bounds
     * so periodic 64 KB VPN signatures are eliminated with ZERO throughput loss or sleeps.
     */
    fun pickFrameChunkSize(
        remainingBytes: Int,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): Int {
        if (remainingBytes <= 0) return 0
        if (!camouflage.isActive || (!camouflage.shapePackets && !camouflage.effectiveMssUploadShield)) {
            return minOf(AmirProtocol.CHUNK_SIZE, remainingBytes)
        }
        val floor = if (camouflage.effectiveMssUploadShield) 1_024 else 4_096
        val lo = camouflage.minFrameBytes.coerceAtLeast(floor)
        val hi = camouflage.maxFrameBytes.coerceAtLeast(lo)
        val chosen = if (lo == hi) lo else nextInt(rng, lo, hi + 1)
        return minOf(chosen, remainingBytes)
    }

    /**
     * Zero artificial sleeps in the active data path!
     */
    fun pickInterFramePacingMs(
        @Suppress("UNUSED_PARAMETER") chunkIndex: Int,
        @Suppress("UNUSED_PARAMETER") camouflage: WebCamouflageConfig,
        @Suppress("UNUSED_PARAMETER") rng: Random? = null
    ): Long = 0L

    /**
     * Gentle stagger when filling background pre-warmed pool threads so we don't burst-dial all
     * connections at the exact same millisecond.
     */
    fun poolStaggerDelayMs(
        workerIndex: Int,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): Long {
        if (!camouflage.isActive || workerIndex <= 1) return 0L
        val step = 180L
        val jitter = nextInt(rng, 25, 160).toLong()
        return ((workerIndex - 1) * step) + jitter
    }

    /**
     * Optional calm Chrome HTTPS cover session (disabled by default; runs only if user toggles it ON).
     */
    fun performBrowserCoverSession(
        profile: VpnProfile,
        camouflage: WebCamouflageConfig,
        sslContext: SSLContext,
        tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        socketProtector: ((Socket) -> Boolean)? = null
    ): Result<Int> = runCatching {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val urlHost = uri.host?.takeIf { it.isNotBlank() } ?: profile.workerHost.trim()
        val sniHost = profile.workerHost.trim().ifEmpty { urlHost }.trimEnd('.')
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) sniHost else "$sniHost:$port"

        val cleanIps = profile.cleanIpList
        val dialHost = if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            AntiDpiFlowGuard.orderEndpoints(
                cleanIps = cleanIps,
                adaptiveGuard = camouflage.effectiveAdaptiveQuarantine,
                spreadLoad = true
            ).first()
        } else {
            urlHost
        }

        val persona = pickPersona()
        val customPath = camouflage.normalizedCoverPath()
        val docPath = customPath.ifEmpty {
            DEFAULT_DOC_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_DOC_PATHS.size)]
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
                UpstreamProxyConnector.establishTunnel(
                    socket = raw,
                    upstream = upstreamProxy,
                    targetHost = dialHost,
                    targetPort = port
                )
            } else {
                val addr = InetAddress.getByName(dialHost)
                raw.connect(InetSocketAddress(addr, port), COVER_CONNECT_TIMEOUT_MS)
            }

            if (isTls) {
                val needSplit = tlsFragment.isUsable ||
                    camouflage.effectiveForceSniSplit ||
                    AntiDpiFlowGuard.isSniSplitRequired("$sniHost:$port")
                if (needSplit) {
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = raw,
                        sslContext = sslContext,
                        sniHost = sniHost,
                        port = port,
                        fragmentConfig = tlsFragment,
                        surgicalSniSplit = !tlsFragment.isUsable,
                        surgicalRecordCount = 2,
                        chromeTlsAlignment = false
                    )
                    activeSocket = fragTls
                    fragTls.soTimeout = COVER_READ_TIMEOUT_MS
                    fragTls.startHandshake()
                } else {
                    val sslSocket = sslContext.socketFactory.createSocket(raw, sniHost, port, true) as SSLSocket
                    activeSocket = sslSocket
                    sslSocket.tcpNoDelay = true
                    sslSocket.soTimeout = COVER_READ_TIMEOUT_MS
                    val params = sslSocket.sslParameters
                    if (sniHost.isNotEmpty() &&
                        AmirProtocol.parseIpv4Literal(sniHost) == null &&
                        AmirProtocol.parseIpv6Literal(sniHost) == null
                    ) {
                        runCatching { params.serverNames = listOf(SNIHostName(sniHost)) }
                    }
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        params.applicationProtocols = arrayOf("http/1.1")
                    }
                    sslSocket.sslParameters = params
                    sslSocket.startHandshake()
                }
            }

            val input = BufferedInputStream(activeSocket.getInputStream(), 16_384)
            val out = activeSocket.getOutputStream()

            val wantFollowUp = camouflage.level != WebCamouflageLevel.LIGHT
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

            if (wantFollowUp && !firstResp.connectionClose && firstResp.drainedCleanly) {
                val parsePauseMs = ThreadLocalRandom.current().nextLong(60L, 160L)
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

            VpnStateStore.recordCoverSession()
            firstResp.statusCode
        } finally {
            runCatching { activeSocket.close() }
            runCatching { raw.close() }
        }
    }

    private fun nextInt(rng: Random?, from: Int, until: Int): Int {
        if (until <= from) return from
        return rng?.nextInt(from, until) ?: ThreadLocalRandom.current().nextInt(from, until)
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
            try {
                Thread.sleep(ThreadLocalRandom.current().nextLong(2_000L, 4_500L))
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
                        "PHANTOM",
                        "HTTPS cover browsing active (HTTP ${res.getOrNull()} -> ${profile.workerHost})"
                    )
                }
                if (!running.get()) break
                val lo = camouflage.coverIntervalMinMs.coerceAtLeast(15_000L)
                val hi = camouflage.coverIntervalMaxMs.coerceAtLeast(lo + 5_000L)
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
