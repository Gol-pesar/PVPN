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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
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
 * Active Anti-DPI Warfare & Web Browsing Simulation Engine:
 *
 * 1. Authentic Chrome-on-Android HTTP/1.1 WebSocket Upgrade headers & natural cache-buster query
 * 2. Same-socket HTTP/1.1 Keep-Alive webpage warmup BEFORE WebSocket Upgrade ("Trojan Horse Flow")
 *    so stateful DPI classifies the TCP+TLS flow as a normal HTTPS website download
 * 3. RFC 6455 bidirectional stealth chaff (unsolicited PONG + echoed PING) coalesced with Init
 *    to shatter deterministic `(Client ~55B -> Server 38B ACK)` handshake fingerprints
 * 4. Inner TLS-in-TLS ClientHello splintering (splits inner `0x16 0x03` ClientHello into 2-3
 *    irregular frames + interleaved unsolicited PONG chaff)
 * 5. Multimodal empirical web-browsing packet-size shaping + asymmetric upload decoy PINGs
 * 6. Genuine Chrome HTTPS cover browsing sessions with Chrome TLS cipher alignment & SNI splitting
 */
object WebCamouflageEngine {

    data class BrowserPersona(
        val chromeMajor: Int,
        val userAgent: String,
        val secChUa: String,
        val acceptLanguage: String
    )

    data class SameSocketWarmupOutcome(
        val reusable: Boolean,
        val statusCode: Int
    )

    data class StealthInitBundle(
        val wireBytes: ByteArray,
        val decoyFrameCount: Int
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
     * Builds an authentic Chrome Android HTTPS GET request for normal web browsing cover traffic
     * or same-socket HTTP/1.1 Keep-Alive pre-upgrade warmup.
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
     * Same-Socket HTTP/1.1 Keep-Alive Pre-Upgrade Warmup ("Trojan Horse Flow"):
     * sends a real Chrome webpage GET on the freshly handshaked TLS socket and drains the
     * bounded HTTP response BEFORE upgrading that exact same socket to WebSocket.
     * Stateful DPI sees an ordinary HTTPS webpage load on the first RTTs of the TCP flow.
     */
    fun performSameSocketHttpWarmup(
        input: BufferedInputStream,
        output: OutputStream,
        hostHeader: String,
        camouflage: WebCamouflageConfig,
        persona: BrowserPersona = pickPersona(),
        pauseFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) }
    ): SameSocketWarmupOutcome {
        val customPath = camouflage.normalizedCoverPath()
        val docPath = customPath.ifEmpty {
            DEFAULT_DOC_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_DOC_PATHS.size)]
        }
        val docReq = buildBrowserCoverHttpRequest(
            hostHeader = hostHeader,
            path = docPath,
            isDocumentNavigation = true,
            persona = persona,
            keepAlive = true
        )
        output.write(docReq.toByteArray(Charsets.US_ASCII))
        output.flush()

        val resp = drainHttpResponse(input)
        val canReuse = resp.statusCode in 100..599 && !resp.connectionClose && resp.drainedCleanly
        if (canReuse) {
            VpnStateStore.recordSameSocketWarmup()
            val pauseMs = when (camouflage.level) {
                WebCamouflageLevel.WARFARE -> ThreadLocalRandom.current().nextLong(22L, 78L)
                WebCamouflageLevel.STRICT -> ThreadLocalRandom.current().nextLong(20L, 65L)
                else -> ThreadLocalRandom.current().nextLong(12L, 45L)
            }
            pauseFn(pauseMs)
        }
        return SameSocketWarmupOutcome(reusable = canReuse, statusCode = resp.statusCode)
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
     * Builds a single RFC 6455 masked Binary frame (`opcode = 0x2`, `FIN = 1`).
     */
    fun buildMaskedBinaryFrame(payload: ByteArray, rng: Random? = null): ByteArray {
        val length = payload.size
        val headerLen = when {
            length < 126 -> 2 + 4
            length <= 65_535 -> 4 + 4
            else -> 10 + 4
        }
        val out = ByteArray(headerLen + length)
        out[0] = 0x82.toByte()
        var p = 1
        when {
            length < 126 -> out[p++] = (0x80 or length).toByte()
            length <= 65_535 -> {
                out[p++] = (0x80 or 126).toByte()
                out[p++] = ((length ushr 8) and 0xFF).toByte()
                out[p++] = (length and 0xFF).toByte()
            }
            else -> {
                out[p++] = (0x80 or 127).toByte()
                val lenLong = length.toLong()
                for (shift in 56 downTo 0 step 8) {
                    out[p++] = ((lenLong ushr shift) and 0xFF).toByte()
                }
            }
        }
        val maskInt = rng?.nextInt() ?: ThreadLocalRandom.current().nextInt()
        val m0 = (maskInt ushr 24) and 0xFF
        val m1 = (maskInt ushr 16) and 0xFF
        val m2 = (maskInt ushr 8) and 0xFF
        val m3 = maskInt and 0xFF
        out[p++] = m0.toByte()
        out[p++] = m1.toByte()
        out[p++] = m2.toByte()
        out[p++] = m3.toByte()
        if (length > 0) {
            AmirProtocol.fusedXorAndMaskCopy(
                src = payload,
                srcOff = 0,
                dst = out,
                dstOff = p,
                length = length,
                amirKey = null,
                m0 = m0,
                m1 = m1,
                m2 = m2,
                m3 = m3
            )
        }
        return out
    }

    /**
     * Coalesces RFC 6455 stealth control frames (unsolicited PONG + optional echoed PING) around
     * the AMIR/AMIR2 Init binary frame so that:
     * 1. The client->server TLS record size is randomized (200–480B instead of a fixed ~55B init).
     * 2. In Strict/Warfare modes, Cloudflare Edge echoes our PING as a randomized PONG right
     *    next to the 16-byte AMIR ACK — destroying the deterministic downlink 38B ACK signature!
     * 3. Cloudflare Workers JS receives ONLY the exact AMIR Init binary frame untouched.
     */
    fun buildStealthInitBundle(
        initPayload: ByteArray,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): StealthInitBundle {
        val binaryFrame = buildMaskedBinaryFrame(initPayload, rng)
        if (!camouflage.effectiveAntiTlsInTls) {
            return StealthInitBundle(wireBytes = binaryFrame, decoyFrameCount = 0)
        }

        val out = ByteArrayOutputStream(binaryFrame.size + 320)
        var decoys = 0

        // 1. Prepend unsolicited PONG (RFC 6455 §5.5.3) with random entropy
        val prePongLen = nextInt(rng, 44, 125)
        out.write(buildMaskedControlFrame(0xA, prePongLen, rng))
        decoys++

        // 2. In Strict/Warfare, include a PING so Cloudflare Edge echoes a random-sized PONG
        // alongside the 16-byte AMIR ACK, randomizing server->client TLS record length too.
        if (camouflage.level == WebCamouflageLevel.STRICT || camouflage.level == WebCamouflageLevel.WARFARE) {
            val pingLen = nextInt(rng, 36, 118)
            out.write(buildMaskedControlFrame(0x9, pingLen, rng))
            decoys++
        }

        // 3. Exact AMIR/AMIR2 binary init frame
        out.write(binaryFrame)

        // 4. In Warfare, add a trailing unsolicited PONG for extra length jitter
        if (camouflage.level == WebCamouflageLevel.WARFARE) {
            val postPongLen = nextInt(rng, 20, 108)
            out.write(buildMaskedControlFrame(0xA, postPongLen, rng))
            decoys++
        }

        return StealthInitBundle(wireBytes = out.toByteArray(), decoyFrameCount = decoys)
    }

    /**
     * Detects whether the first inner application payload written to a tunnel is a nested
     * TLS ClientHello (`0x16 0x03 0x00..0x04 ...`).
     */
    fun isInnerTlsClientHello(data: ByteArray, offset: Int, length: Int): Boolean {
        if (length < 48 || offset + length > data.size) return false
        val b0 = data[offset].toInt() and 0xFF
        val b1 = data[offset + 1].toInt() and 0xFF
        val b2 = data[offset + 2].toInt() and 0xFF
        return b0 == 0x16 && b1 == 0x03 && b2 in 0..4
    }

    /**
     * Plans irregular 2- or 3-way splintering for an inner TLS ClientHello so ML TLS-in-TLS
     * classifiers never observe the telltale ~517-byte encrypted ClientHello record.
     */
    fun planInnerClientHelloSplits(
        length: Int,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): List<Int> {
        if (length < 96 || !camouflage.effectiveAntiTlsInTls) return listOf(length)
        val pieces = if (camouflage.level == WebCamouflageLevel.WARFARE || camouflage.level == WebCamouflageLevel.STRICT) {
            3
        } else {
            2
        }
        if (pieces == 2 || length < 180) {
            val p1 = nextInt(rng, (length * 22) / 100, (length * 48) / 100).coerceIn(32, length - 32)
            return listOf(p1, length - p1)
        }
        val p1 = nextInt(rng, (length * 16) / 100, (length * 32) / 100).coerceIn(28, length - 80)
        val remAfter1 = length - p1
        val p2 = nextInt(rng, (remAfter1 * 32) / 100, (remAfter1 * 58) / 100).coerceIn(32, remAfter1 - 28)
        val p3 = length - p1 - p2
        return listOf(p1, p2, p3)
    }

    /**
     * Picks the outgoing WebSocket binary frame chunk size.
     * In STRICT / WARFARE modes, samples from a multimodal empirical web-browsing distribution
     * (small API/ACK chunks + medium JS/CSS/JSON chunks + media burst chunks) rather than a flat
     * uniform box, defeating ML packet-size distribution classifiers while preserving speed.
     */
    fun pickFrameChunkSize(
        remainingBytes: Int,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): Int {
        if (remainingBytes <= 0) return 0
        if (!camouflage.isActive || !camouflage.shapePackets) {
            return minOf(AmirProtocol.CHUNK_SIZE, remainingBytes)
        }

        if (camouflage.level == WebCamouflageLevel.WARFARE || camouflage.level == WebCamouflageLevel.STRICT) {
            val roll = nextInt(rng, 0, 100)
            val chosen = when {
                roll < 22 -> nextInt(rng, 520, 1_420)      // interactive / AJAX / small TLS record
                roll < 66 -> nextInt(rng, 2_400, 7_900)    // JS / CSS / JSON asset chunk
                else -> nextInt(rng, 9_200, 15_400)        // WebP / video / high-throughput burst
            }
            return minOf(chosen, remainingBytes)
        }

        val lo = camouflage.minFrameBytes.coerceAtLeast(512)
        val hi = camouflage.maxFrameBytes.coerceAtLeast(lo)
        val chosen = if (lo == hi) lo else nextInt(rng, lo, hi + 1)
        return minOf(chosen, remainingBytes)
    }

    /**
     * Computes optional subtle micro-pacing (ms) between consecutive chunks of a large burst write.
     */
    fun pickInterFramePacingMs(
        chunkIndex: Int,
        camouflage: WebCamouflageConfig,
        rng: Random? = null
    ): Long {
        if (!camouflage.isActive || !camouflage.shapePackets || chunkIndex <= 0) return 0L
        return when (camouflage.level) {
            WebCamouflageLevel.LIGHT -> 0L
            WebCamouflageLevel.BALANCED -> {
                if (chunkIndex < 2) 0L else nextInt(rng, 0, 3).toLong()
            }
            WebCamouflageLevel.STRICT -> nextInt(rng, 1, 5).toLong()
            WebCamouflageLevel.WARFARE -> {
                // Realistic burst cadence: fast micro-burst of 2-3 records then subtle 1-4ms breathing room
                if (chunkIndex % 3 == 0) nextInt(rng, 1, 5).toLong() else nextInt(rng, 0, 2).toLong()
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
            WebCamouflageLevel.STRICT -> 135L
            WebCamouflageLevel.WARFARE -> 160L
        }
        val jitter = ThreadLocalRandom.current().nextLong(25L, 95L)
        return (workerIndex - 1) * base + jitter
    }

    /**
     * Executes a genuine Chrome-like HTTPS web browsing session against the profile's Cloudflare
     * Worker host (or Clean IP + Worker SNI): applies Chrome TLS cipher alignment + optional
     * surgical SNI split, fetches a document page, and fetches a follow-up subresource over
     * HTTP/1.1 keep-alive on the same TLS socket.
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
            val ordered = AntiDpiFlowGuard.orderEndpoints(
                cleanIps = cleanIps,
                adaptiveGuard = camouflage.effectiveAdaptiveQuarantine,
                spreadLoad = true
            )
            ordered.first()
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
                val useEngine = tlsFragment.isUsable || camouflage.effectiveSurgicalSni
                if (useEngine) {
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = raw,
                        sslContext = sslContext,
                        sniHost = cleanSni,
                        port = port,
                        fragmentConfig = tlsFragment,
                        surgicalSniSplit = camouflage.effectiveSurgicalSni && !tlsFragment.isUsable,
                        surgicalRecordCount = if (camouflage.level == WebCamouflageLevel.WARFARE) 3 else 2,
                        chromeTlsAlignment = true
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
                    ChromeTlsProfile.applyTo(sslSocket)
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

            if (wantFollowUp && !firstResp.connectionClose && firstResp.drainedCleanly) {
                val followUpCount = if (camouflage.level == WebCamouflageLevel.WARFARE) 2 else 1
                var keepOpen = true
                for (i in 0 until followUpCount) {
                    if (!keepOpen) break
                    val parsePauseMs = ThreadLocalRandom.current().nextLong(65L, 185L)
                    Thread.sleep(parsePauseMs)
                    val assetPath = DEFAULT_ASSET_PATHS[ThreadLocalRandom.current().nextInt(DEFAULT_ASSET_PATHS.size)]
                    val isLast = i == followUpCount - 1
                    val assetReq = buildBrowserCoverHttpRequest(
                        hostHeader = hostHeader,
                        path = assetPath,
                        isDocumentNavigation = false,
                        persona = persona,
                        keepAlive = !isLast
                    )
                    val subResp = runCatching {
                        out.write(assetReq.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        drainHttpResponse(input)
                    }.getOrNull()
                    keepOpen = subResp != null && !subResp.connectionClose && subResp.drainedCleanly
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
                        "ANTIDPI",
                        "HTTPS cover browsing active (HTTP ${res.getOrNull()} -> ${profile.workerHost})"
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
