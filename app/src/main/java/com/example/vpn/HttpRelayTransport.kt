package com.example.vpn

import android.annotation.SuppressLint
import android.os.Build
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AmirProtocolType
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Common bidirectional encrypted AMIR/AMIR2 tunnel session abstraction implemented by:
 * - [DirectAmirSession] (low-latency RFC 6455 WebSocket `wss://`)
 * - [HttpRelayAmirSession] (stateless HTTP POST packet-up relay compatible with
 *   MasterHttpRelayVPN / Google Apps Script `UrlFetchApp` + Cloudflare Durable Objects)
 */
interface AmirTunnelSession {
    val key: ByteArray
    val viaCleanIp: Boolean
    val routeLabel: String
    val isOpen: Boolean
    fun hasBufferedInput(): Boolean
    fun setReadTimeout(timeoutMs: Int)
    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean
    fun readPlaintext(): ByteArray?
    fun close()
}

/**
 * Provides either the strict system SSLSocketFactory or an explicitly user-enabled
 * MITM-tolerant SSLSocketFactory (for local TLS-intercepting proxies like MasterHttpRelayVPN).
 */
internal object UpstreamTlsHelper {
    val strictFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, null, null)
        }.socketFactory
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private val mitmTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    val mitmTolerantFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(mitmTrustManager), SecureRandom())
        }.socketFactory
    }

    fun factoryFor(allowInsecureTls: Boolean): SSLSocketFactory =
        if (allowInsecureTls) mitmTolerantFactory else strictFactory

    fun configureSslSocket(
        sslSocket: SSLSocket,
        sniHost: String,
        allowInsecureTls: Boolean
    ) {
        val cleanSni = sniHost.trim().trimEnd('.')
        val params = sslSocket.sslParameters
        if (cleanSni.isNotEmpty() &&
            AmirProtocol.parseIpv4Literal(cleanSni) == null &&
            AmirProtocol.parseIpv6Literal(cleanSni) == null
        ) {
            runCatching { params.serverNames = listOf(SNIHostName(cleanSni)) }
        }
        if (!allowInsecureTls) {
            params.endpointIdentificationAlgorithm = "HTTPS"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            params.applicationProtocols = arrayOf("http/1.1")
        }
        sslSocket.sslParameters = params
    }
}

internal data class HttpRelayEndpoint(
    val isTls: Boolean,
    val host: String,
    val port: Int,
    val relayPath: String
) {
    val authority: String
        get() = if ((isTls && port == 443) || (!isTls && port == 80)) host else "$host:$port"

    val absoluteUrl: String
        get() = "${if (isTls) "https" else "http"}://$authority$relayPath"
}

internal data class HttpRelayResponse(
    val statusCode: Int,
    val statusLine: String,
    val headers: Map<String, String>,
    val body: ByteArray
) {
    val isEof: Boolean
        get() = headers["x-amir-eof"]?.trim() == "1"
}

/**
 * Stateless HTTP POST client for AMIR HTTP-Relay transport.
 * Every operation (`open`, `sync`, `close`) is a standard short-lived HTTP/1.1 POST request
 * with explicit `Content-Length` so it passes cleanly through Google Apps Script `UrlFetchApp`
 * and MITM proxies such as MasterHttpRelayVPN.
 */
internal object HttpRelayClient {
    const val RELAY_PATH_SUFFIX = "/amir-relay"
    private const val OPEN_TIMEOUT_MS = 18_000
    private const val SYNC_TIMEOUT_MS = 22_000
    private const val CLOSE_TIMEOUT_MS = 4_000
    private const val MAX_RESPONSE_BODY_BYTES = 4 * 1024 * 1024
    private val rng = SecureRandom()

    fun resolveEndpoint(profile: VpnProfile): HttpRelayEndpoint {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val host = profile.workerHost.trim().ifEmpty { uri.host?.trim().orEmpty() }
        if (host.isEmpty()) {
            throw IOException("Missing Worker host for HTTP-Relay")
        }
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val basePath = (uri.rawPath ?: "").trimEnd('/')
        val relayPath = if (basePath.endsWith(RELAY_PATH_SUFFIX)) {
            basePath
        } else {
            "$basePath$RELAY_PATH_SUFFIX"
        }
        return HttpRelayEndpoint(
            isTls = isTls,
            host = host,
            port = port,
            relayPath = relayPath
        )
    }

    fun generateSessionId(): String {
        val bytes = ByteArray(16)
        rng.nextBytes(bytes)
        val hex = CharArray(32)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }

    fun openSession(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        upstreamProxy: UpstreamProxyConfig,
        socketProtector: ((Socket) -> Boolean)?,
        countAsActiveTunnel: Boolean = true,
        initialPayload: ByteArray = ByteArray(0)
    ): HttpRelayAmirSession {
        val endpoint = resolveEndpoint(profile)
        val sessionId = generateSessionId()
        val secret = profile.uuid.trim()
        val isAmir2 = profile.protocol == AmirProtocolType.AMIR2
        val initFrame = if (isAmir2) {
            AmirProtocol.buildInitV2Frame(
                secret = secret,
                host = targetHost,
                port = targetPort,
                proxyIp = profile.proxyIp.trim(),
                initialPayload = initialPayload
            )
        } else {
            AmirProtocol.buildInitFrame(secret, targetHost, targetPort)
        }

        val resp = postRelay(
            endpoint = endpoint,
            upstreamProxy = upstreamProxy,
            socketProtector = socketProtector,
            op = "open",
            sessionId = sessionId,
            seq = 0,
            proto = profile.protocol.id,
            body = initFrame.payload,
            timeoutMs = OPEN_TIMEOUT_MS
        )

        if (resp.statusCode == 404 || resp.statusCode == 405) {
            throw IOException(
                "Worker does not support /amir-relay (HTTP ${resp.statusCode}). Deploy the Hybrid HTTP-Relay Worker from Signup tab."
            )
        }
        if (resp.statusCode !in 200..299) {
            val detail = String(resp.body, Charsets.UTF_8).take(120).trim()
            throw IOException("HTTP-Relay open failed (HTTP ${resp.statusCode}${if (detail.isNotEmpty()) ": $detail" else ""})")
        }
        if (resp.body.size < 16 || !AmirProtocol.verifyAck(resp.body, initFrame.key)) {
            throw IOException("Invalid ${profile.protocol.displayName} HMAC ACK over HTTP-Relay")
        }

        val initialDownstream = if (resp.body.size > 16) {
            val extra = resp.body.copyOfRange(16, resp.body.size)
            AmirProtocol.xorInPlace(extra, 0, extra.size, initFrame.key)
            VpnStateStore.addRx(extra.size.toLong())
            extra
        } else {
            null
        }

        val routeLabel = buildString {
            append("HTTP-Relay (").append(endpoint.host).append(')')
            if (isAmir2 && profile.proxyIp.isNotBlank()) {
                append(" • Proxy ").append(profile.proxyIp.trim())
            }
            if (upstreamProxy.isUsable) {
                append(" • ").append(upstreamProxy.type.displayName).append(" Upstream")
            }
        }

        val session = HttpRelayAmirSession(
            endpoint = endpoint,
            sessionId = sessionId,
            protoId = profile.protocol.id,
            key = initFrame.key,
            routeLabel = routeLabel,
            upstreamProxy = upstreamProxy,
            socketProtector = socketProtector,
            initialDownstream = initialDownstream,
            initialEof = resp.isEof
        )
        if (countAsActiveTunnel) {
            session.markActiveTunnel()
        }
        if (!resp.isEof) {
            session.startSyncLoop()
        }
        return session
    }

    internal fun postRelay(
        endpoint: HttpRelayEndpoint,
        upstreamProxy: UpstreamProxyConfig,
        socketProtector: ((Socket) -> Boolean)?,
        op: String,
        sessionId: String,
        seq: Int,
        proto: String,
        body: ByteArray,
        timeoutMs: Int = SYNC_TIMEOUT_MS
    ): HttpRelayResponse {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        try {
            socketProtector?.invoke(rawSocket)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = false

            val useHttpPlainProxy = upstreamProxy.isUsable &&
                upstreamProxy.type == UpstreamProxyType.HTTP &&
                !endpoint.isTls

            if (upstreamProxy.isUsable) {
                val proxyAddr = InetAddress.getByName(upstreamProxy.host.trim())
                rawSocket.connect(InetSocketAddress(proxyAddr, upstreamProxy.port), timeoutMs)
                rawSocket.soTimeout = timeoutMs
                if (!useHttpPlainProxy) {
                    UpstreamProxyConnector.establishTunnel(
                        socket = rawSocket,
                        upstream = upstreamProxy,
                        targetHost = endpoint.host,
                        targetPort = endpoint.port
                    )
                }
            } else {
                val targetAddr = InetAddress.getByName(endpoint.host)
                rawSocket.connect(InetSocketAddress(targetAddr, endpoint.port), timeoutMs)
                rawSocket.soTimeout = timeoutMs
            }

            if (endpoint.isTls) {
                val allowMitm = upstreamProxy.isUsable && upstreamProxy.allowInsecureTls
                val factory = UpstreamTlsHelper.factoryFor(allowMitm)
                val sslSocket = factory.createSocket(rawSocket, endpoint.host, endpoint.port, true) as SSLSocket
                activeSocket = sslSocket
                sslSocket.tcpNoDelay = true
                sslSocket.soTimeout = timeoutMs
                UpstreamTlsHelper.configureSslSocket(
                    sslSocket = sslSocket,
                    sniHost = endpoint.host,
                    allowInsecureTls = allowMitm
                )
                sslSocket.startHandshake()
            }

            val requestTarget = if (useHttpPlainProxy) endpoint.absoluteUrl else endpoint.relayPath
            val reqHead = buildString(320) {
                append("POST ").append(requestTarget).append(" HTTP/1.1\r\n")
                append("Host: ").append(endpoint.authority).append("\r\n")
                append("Content-Type: application/octet-stream\r\n")
                append("Content-Length: ").append(body.size).append("\r\n")
                append("X-Amir-Op: ").append(op).append("\r\n")
                append("X-Amir-Sid: ").append(sessionId).append("\r\n")
                append("X-Amir-Seq: ").append(seq).append("\r\n")
                append("X-Amir-Proto: ").append(proto).append("\r\n")
                if (useHttpPlainProxy && (upstreamProxy.username.isNotEmpty() || upstreamProxy.password.isNotEmpty())) {
                    val rawCred = "${upstreamProxy.username}:${upstreamProxy.password}"
                    val b64 = UpstreamProxyConnector.encodeBase64(rawCred.toByteArray(Charsets.UTF_8))
                    append("Proxy-Authorization: Basic ").append(b64).append("\r\n")
                }
                append("Accept: application/octet-stream\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }

            val out = activeSocket.getOutputStream()
            out.write(reqHead.toByteArray(Charsets.US_ASCII))
            if (body.isNotEmpty()) {
                out.write(body)
            }
            out.flush()

            val input = BufferedInputStream(activeSocket.getInputStream(), 32_768)
            return readHttpResponse(input)
        } finally {
            runCatching { activeSocket.close() }
            runCatching { rawSocket.close() }
        }
    }

    internal fun readHttpResponse(input: InputStream): HttpRelayResponse {
        val statusLine = readAsciiLine(input)
            ?: throw EOFException("Empty HTTP-Relay response")
        val statusCode = TunnelDiagnostics.parseHttpStatusCode(statusLine)
            ?: throw IOException("Malformed HTTP-Relay status: $statusLine")

        val headers = LinkedHashMap<String, String>()
        var lineCount = 0
        while (lineCount < 128) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val k = line.substring(0, colon).trim().lowercase()
                val v = line.substring(colon + 1).trim()
                headers[k] = v
            }
            lineCount++
        }

        val transferEncoding = headers["transfer-encoding"].orEmpty().lowercase()
        val contentLength = headers["content-length"]?.toIntOrNull()

        val body = when {
            transferEncoding.contains("chunked") -> readChunkedBody(input)
            contentLength != null && contentLength >= 0 -> {
                if (contentLength > MAX_RESPONSE_BODY_BYTES) {
                    throw IOException("HTTP-Relay response too large: $contentLength")
                }
                val buf = ByteArray(contentLength)
                var off = 0
                while (off < contentLength) {
                    val n = input.read(buf, off, contentLength - off)
                    if (n <= 0) break
                    off += n
                }
                if (off == contentLength) buf else buf.copyOf(off)
            }
            else -> {
                val out = ByteArrayOutputStream(4096)
                val tmp = ByteArray(8192)
                var total = 0
                while (total < MAX_RESPONSE_BODY_BYTES) {
                    val n = input.read(tmp)
                    if (n <= 0) break
                    out.write(tmp, 0, n)
                    total += n
                }
                out.toByteArray()
            }
        }

        return HttpRelayResponse(
            statusCode = statusCode,
            statusLine = statusLine,
            headers = headers,
            body = body
        )
    }

    private fun readChunkedBody(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream(4096)
        var total = 0
        while (total < MAX_RESPONSE_BODY_BYTES) {
            val sizeLine = readAsciiLine(input) ?: break
            val semi = sizeLine.indexOf(';')
            val hex = (if (semi >= 0) sizeLine.substring(0, semi) else sizeLine).trim()
            val chunkSize = hex.toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                // Consume optional trailer lines until blank line
                while (true) {
                    val trailer = readAsciiLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (total + chunkSize > MAX_RESPONSE_BODY_BYTES) {
                throw IOException("Chunked HTTP-Relay body exceeds limit")
            }
            val chunk = ByteArray(chunkSize)
            var off = 0
            while (off < chunkSize) {
                val n = input.read(chunk, off, chunkSize - off)
                if (n <= 0) throw EOFException("Truncated HTTP-Relay chunk")
                off += n
            }
            out.write(chunk)
            total += chunkSize
            // Consume CRLF after chunk payload
            readAsciiLine(input)
        }
        return out.toByteArray()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            if (sb.length < 4096) {
                sb.append(b.toChar())
            }
        }
    }
}

/**
 * Bidirectional encrypted tunnel session over stateless HTTP POST chunks (`/amir-relay`).
 * Coalesces uploads up to 64 KB per POST and adapts idle polling to conserve Google Apps Script quotas.
 */
class HttpRelayAmirSession internal constructor(
    private val endpoint: HttpRelayEndpoint,
    private val sessionId: String,
    private val protoId: String,
    override val key: ByteArray,
    override val routeLabel: String,
    private val upstreamProxy: UpstreamProxyConfig,
    private val socketProtector: ((Socket) -> Boolean)?,
    initialDownstream: ByteArray?,
    initialEof: Boolean
) : AmirTunnelSession {

    companion object {
        private const val MAX_UPLOAD_COALESCE = 65_536
        private val EOF_SENTINEL = ByteArray(0)
    }

    override val viaCleanIp: Boolean = false

    private val closed = AtomicBoolean(false)
    private val remoteEof = AtomicBoolean(initialEof)
    private val countedAsTunnel = AtomicBoolean(false)
    private val seqCounter = AtomicInteger(1)
    @Volatile
    private var readTimeoutMs: Int = 0

    private val txLock = Object()
    private val txBuffer = ByteArrayOutputStream(8192)
    private val rxQueue = LinkedBlockingQueue<ByteArray>()
    @Volatile
    private var syncThread: Thread? = null

    init {
        if (initialDownstream != null && initialDownstream.isNotEmpty()) {
            rxQueue.offer(initialDownstream)
        }
        if (initialEof) {
            rxQueue.offer(EOF_SENTINEL)
        }
    }

    internal fun markActiveTunnel() {
        if (!closed.get() && countedAsTunnel.compareAndSet(false, true)) {
            VpnStateStore.onTunnelOpened(routeLabel)
        }
    }

    internal fun startSyncLoop() {
        val t = Thread({
            runSyncLoop()
        }, "palang-http-relay-${sessionId.take(6)}").apply {
            isDaemon = true
            start()
        }
        syncThread = t
    }

    override val isOpen: Boolean
        get() = !closed.get()

    override fun hasBufferedInput(): Boolean = rxQueue.peek()?.isNotEmpty() == true

    override fun setReadTimeout(timeoutMs: Int) {
        readTimeoutMs = timeoutMs.coerceAtLeast(0)
    }

    override fun sendPlaintext(data: ByteArray, offset: Int, length: Int): Boolean {
        if (closed.get() || length <= 0) return false
        synchronized(txLock) {
            if (closed.get()) return false
            txBuffer.write(data, offset, length)
            txLock.notifyAll()
        }
        return true
    }

    override fun readPlaintext(): ByteArray? {
        while (true) {
            val timeout = readTimeoutMs
            val item = try {
                if (timeout > 0) {
                    rxQueue.poll(timeout.toLong(), TimeUnit.MILLISECONDS)
                } else {
                    rxQueue.take()
                }
            } catch (_: InterruptedException) {
                return null
            } ?: return null

            if (item === EOF_SENTINEL || item.isEmpty()) {
                return null
            }
            return item
        }
    }

    private fun drainUploadChunk(): ByteArray {
        synchronized(txLock) {
            val size = txBuffer.size()
            if (size == 0) return ByteArray(0)
            val all = txBuffer.toByteArray()
            txBuffer.reset()
            if (all.size <= MAX_UPLOAD_COALESCE) {
                return all
            }
            txBuffer.write(all, MAX_UPLOAD_COALESCE, all.size - MAX_UPLOAD_COALESCE)
            return all.copyOf(MAX_UPLOAD_COALESCE)
        }
    }

    private fun waitForTxOrDelay(delayMs: Long) {
        if (delayMs <= 0L) return
        synchronized(txLock) {
            if (!closed.get() && txBuffer.size() == 0) {
                runCatching { txLock.wait(delayMs) }
            }
        }
    }

    private fun runSyncLoop() {
        var idlePolls = 0
        var consecutiveErrors = 0
        try {
            while (!closed.get() && !remoteEof.get()) {
                val plainUpload = drainUploadChunk()
                val wireUpload = if (plainUpload.isNotEmpty()) {
                    VpnStateStore.addTx(plainUpload.size.toLong())
                    AmirProtocol.xorCopy(plainUpload, 0, plainUpload.size, key)
                } else {
                    ByteArray(0)
                }

                val resp = try {
                    HttpRelayClient.postRelay(
                        endpoint = endpoint,
                        upstreamProxy = upstreamProxy,
                        socketProtector = socketProtector,
                        op = "sync",
                        sessionId = sessionId,
                        seq = seqCounter.getAndIncrement(),
                        proto = protoId,
                        body = wireUpload
                    )
                } catch (_: Exception) {
                    consecutiveErrors++
                    if (closed.get() || consecutiveErrors >= 3) break
                    // Re-queue failed upload bytes at front so stream stays intact
                    if (plainUpload.isNotEmpty()) {
                        synchronized(txLock) {
                            val rest = txBuffer.toByteArray()
                            txBuffer.reset()
                            txBuffer.write(plainUpload)
                            if (rest.isNotEmpty()) txBuffer.write(rest)
                        }
                    }
                    waitForTxOrDelay(250L * consecutiveErrors)
                    continue
                }

                if (resp.statusCode == 404 || resp.statusCode == 410) {
                    // Session closed or expired on Durable Object
                    break
                }
                if (resp.statusCode !in 200..299) {
                    consecutiveErrors++
                    if (consecutiveErrors >= 3) break
                    waitForTxOrDelay(300L * consecutiveErrors)
                    continue
                }

                consecutiveErrors = 0
                val gotDown = resp.body.isNotEmpty()
                if (gotDown) {
                    val decrypted = resp.body
                    AmirProtocol.xorInPlace(decrypted, 0, decrypted.size, key)
                    VpnStateStore.addRx(decrypted.size.toLong())
                    rxQueue.offer(decrypted)
                }

                if (resp.isEof) {
                    remoteEof.set(true)
                    break
                }

                if (plainUpload.isNotEmpty() || gotDown) {
                    idlePolls = 0
                } else {
                    idlePolls++
                    val backoffMs = when {
                        idlePolls <= 2 -> 120L
                        idlePolls <= 5 -> 350L
                        idlePolls <= 10 -> 800L
                        else -> 1_500L
                    }
                    waitForTxOrDelay(backoffMs)
                }
            }
        } finally {
            remoteEof.set(true)
            rxQueue.offer(EOF_SENTINEL)
            finishClose(sendRemoteClose = false)
        }
    }

    override fun close() {
        finishClose(sendRemoteClose = true)
    }

    private fun finishClose(sendRemoteClose: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        synchronized(txLock) {
            txBuffer.reset()
            txLock.notifyAll()
        }
        rxQueue.offer(EOF_SENTINEL)
        syncThread?.interrupt()
        if (countedAsTunnel.compareAndSet(true, false)) {
            VpnStateStore.onTunnelClosed()
        }
        if (sendRemoteClose && !remoteEof.get()) {
            Thread({
                runCatching {
                    HttpRelayClient.postRelay(
                        endpoint = endpoint,
                        upstreamProxy = upstreamProxy,
                        socketProtector = socketProtector,
                        op = "close",
                        sessionId = sessionId,
                        seq = seqCounter.getAndIncrement(),
                        proto = protoId,
                        body = ByteArray(0),
                        timeoutMs = 3_500
                    )
                }
            }, "palang-http-relay-close").apply {
                isDaemon = true
                start()
            }
        }
    }
}
